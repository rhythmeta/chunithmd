package org.rhythmeta.chunithmd.shared.chart

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toPath
import org.rhythmeta.chunithmd.shared.CatalogSheet
import org.rhythmeta.chunithmd.shared.CatalogSong
import org.rhythmeta.chunithmd.shared.worldsEndStars

private const val CHART_ASSETS = "https://chusandump.rhythmeta.org"

private val ChartPath = Regex("""charts/\d+/\d+_\d+\.c2s""")
private val AudioPath = Regex("""audio/\d+\.ogg""")
private val CacheFileName = Regex("""[A-Za-z0-9_-][A-Za-z0-9._-]*""")

private fun chartHttpClient() = HttpClient {
    install(HttpTimeout) {
        requestTimeoutMillis = 60_000
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 30_000
    }
}

data class PreviewOption(
    val id: Int, val level: Int, val label: String, val chartPath: String, val audioPath: String,
    val title: String, val artist: String, val rating: String,
)

private fun CatalogSheet.previewDifficulty(): Int? = when (type.lowercase()) {
    "we" -> 5
    "std", "standard" -> listOf("basic", "advanced", "expert", "master", "ultima")
        .indexOf(difficulty.lowercase()).takeIf { it >= 0 }
    else -> null
}

internal class PreviewIndex(songs: List<Track>) {
    @Serializable
    data class Track(
        val id: Int,
        val title: String,
        val charts: List<Level>,
        val audio: String,
        @kotlinx.serialization.SerialName("we_kanji") val kanji: String? = null,
    )

    @Serializable
    data class Level(val type: Int, val path: String, val charter: String = "", val level: String = "")

    private val whitespace = Regex("""\s+""")
    private fun String.normalized() = trim().lowercase().replace(whitespace, " ")
    val byId = songs.associateBy { it.id }
    private val byTitle = songs.groupBy { it.title.normalized() }

    fun options(song: CatalogSong, type: String): List<PreviewOption> {
        val tracks = byTitle[song.title.normalized()] ?: return emptyList()
        return song.sheets.filter { it.type.trim().equals(type, true) }
            .sortedWith(compareBy<CatalogSheet> { it.previewDifficulty() }.thenBy { it.worldsEndStars() })
            .mapNotNull { sheet ->
                val level = sheet.previewDifficulty() ?: return@mapNotNull null
                val tag = sheet.difficulty.trim().removeSurrounding("【", "】").removeSurrounding("[", "]").trim()
                // Some older WORLD'S END files use slot 04. The mapping's tag
                // distinguishes these from ULTIMA, irrespective of the filename.
                val matches = tracks.mapNotNull track@{ track ->
                    if (level == 5 && track.kanji != tag || level != 5 && !track.kanji.isNullOrBlank()) return@track null
                    val chart = track.charts.singleOrNull { it.type == level || level == 5 && it.type == 4 }
                        ?: return@track null
                    if (!ChartPath.matches(chart.path) || !AudioPath.matches(track.audio)) return@track null
                    track to chart
                }
                val (track, chart) = matches.singleOrNull()
                    ?: matches.singleOrNull { it.second.charter == sheet.noteDesigner }
                    ?: matches.maxByOrNull { it.first.id }
                    ?: return@mapNotNull null
                // Standard charts carry their displayed level in the mapping chart entry;
                // WORLD'S END entries leave `level` empty, so their level is the song's we_kanji.
                val rating = if (level == 5) track.kanji.orEmpty() else chart.level.ifEmpty { sheet.level }
                PreviewOption(track.id, level, sheet.difficulty, chart.path, track.audio, song.title, song.artist, rating)
            }.distinctBy { it.chartPath }
    }

    companion object {
        @Serializable
        private data class Index(val songs: List<Track>)

        private val json = Json { ignoreUnknownKeys = true }

        /** Parses the chusandump mapping object: `{ schemaVersion, version, options, songs, ... }`. */
        fun parse(text: String): PreviewIndex =
            PreviewIndex(json.decodeFromString(Index.serializer(), text).songs)
    }
}

class ChartUnavailable : Exception()

data class ChartPreview(val chart: PreviewChart, val audioPath: String)

/**
 * Network and disk backing for chart preview. The index, charts and music all
 * come from [CHART_ASSETS]; audio is cached under the directory the platform
 * supplies so repeated previews and difficulty switches reuse the same file.
 */
internal class ChartPreviewAssets(
    private val client: HttpClient = chartHttpClient(),
    private val fileSystem: FileSystem = FileSystem.SYSTEM,
    private val assets: String = CHART_ASSETS,
) {
    private val textMutex = Mutex()
    private val audioMutex = Mutex()
    private var index: PreviewIndex? = null
    private val files = linkedMapOf<String, String>()

    private suspend fun download(url: String): String {
        val response = client.get(url)
        if (response.status.value == 404) throw ChartUnavailable()
        check(response.status.value == 200)
        return response.bodyAsText()
    }

    suspend fun songIndex(): PreviewIndex = textMutex.withLock {
        index ?: PreviewIndex.parse(download("$assets/mapping.json")).also { index = it }
    }

    suspend fun options(song: CatalogSong, type: String): List<PreviewOption> =
        withContext(Dispatchers.Default) {
            val catalog = songIndex()
            catalog.options(song, type).ifEmpty { throw ChartUnavailable() }
        }

    suspend fun load(option: PreviewOption): ChartPreview =
        withContext(Dispatchers.Default) {
            val path = option.chartPath
            val source = textMutex.withLock {
                files[path] ?: download("$assets/$path").also {
                    if (files.size >= 6) files.remove(files.keys.first())
                    files[path] = it
                }
            }
            val chart = C2s.parse(source, option.level, option.id, option.title, option.artist, option.rating)
            ChartPreview(chart, option.audioPath)
        }

    /**
     * Downloads the mapped audio file into [cacheDirectory] and returns the
     * local path. A previously completed cache entry is reused without a
     * request. Downloads go through a sibling `.part` file and are only moved
     * into place once complete, so a cancelled or failed request never leaves
     * a truncated file that looks like a cache hit.
     */
    suspend fun audioFile(audioPath: String, cacheDirectory: String): String =
        streamAudio(audioPath, cacheDirectory)

    /** Returns the completed cached path for [audioPath], without touching the network. */
    fun cachedAudioFile(
        audioPath: String,
        cacheDirectory: String,
        cacheFileName: String? = null,
    ): String? {
        require(AudioPath.matches(audioPath)) { "Unsupported audio path: $audioPath" }
        val destination = audioDestination(cacheDirectory, audioPath, cacheFileName)
        val cached = fileSystem.metadataOrNull(destination) ?: return null
        return if (cached.isRegularFile && (cached.size ?: 0L) > 0L) destination.toString() else null
    }

    private fun audioDestination(cacheDirectory: String, audioPath: String, cacheFileName: String?): okio.Path {
        val relative = if (cacheFileName == null) {
            audioPath
        } else {
            require(CacheFileName.matches(cacheFileName)) { "Unsupported audio cache file name: $cacheFileName" }
            cacheFileName
        }
        return cacheDirectory.toPath() / relative
    }

    /**
     * Streams the mapped audio file, forwarding every received chunk so a
     * platform decoder can start before the download finishes. The bytes are
     * still written to the cache and atomically moved into place on success.
     */
    suspend fun streamAudio(
        audioPath: String,
        cacheDirectory: String,
        cacheFileName: String? = null,
        onTotalBytes: (Long) -> Unit = {},
        onChunk: (ByteArray, Int, Int) -> Unit = { _, _, _ -> },
    ): String =
        withContext(Dispatchers.Default) {
            require(AudioPath.matches(audioPath)) { "Unsupported audio path: $audioPath" }
            val destination = audioDestination(cacheDirectory, audioPath, cacheFileName)
            audioMutex.withLock {
                val cached = fileSystem.metadataOrNull(destination)
                if (cached != null && cached.isRegularFile && (cached.size ?: 0L) > 0L) return@withLock destination.toString()
                val parent = destination.parent ?: error("Audio cache path has no parent: $destination")
                fileSystem.createDirectories(parent)
                val temporary = (destination.toString() + ".part").toPath()
                try {
                    val response = client.get("$assets/$audioPath")
                    if (response.status.value == 404) throw ChartUnavailable()
                    check(response.status.value == 200) { "Audio request failed: HTTP ${response.status.value}" }
                    onTotalBytes(response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: -1L)
                    fileSystem.write(temporary) {
                        val channel = response.bodyAsChannel()
                        val chunk = ByteArray(64 * 1024)
                        while (true) {
                            val count = channel.readAvailable(chunk, 0, chunk.size)
                            if (count == -1) break
                            if (count > 0) {
                                write(chunk, 0, count)
                                onChunk(chunk, 0, count)
                            }
                        }
                    }
                    check((fileSystem.metadataOrNull(temporary)?.size ?: 0L) > 0L) { "Audio response was empty" }
                    fileSystem.atomicMove(temporary, destination)
                    destination.toString()
                } catch (cancelled: CancellationException) {
                    fileSystem.delete(temporary, mustExist = false)
                    throw cancelled
                } catch (error: Exception) {
                    fileSystem.delete(temporary, mustExist = false)
                    throw error
                }
            }
        }
}

object ChartPreviewRepository {
    private val assets = ChartPreviewAssets()

    internal suspend fun songIndex(): PreviewIndex = assets.songIndex()

    // Explicit @Throws is required for the Swift bridge: without it Kotlin/Native only converts
    // CancellationException and treats a missing chart (ChartUnavailable) as a fatal error.
    @Throws(Exception::class)
    suspend fun options(song: CatalogSong, type: String): List<PreviewOption> = assets.options(song, type)

    /** Swift-friendly variant: `null` means the song has no chart of this type. */
    @Throws(Exception::class)
    suspend fun optionsOrNull(song: CatalogSong, type: String): List<PreviewOption>? =
        try {
            options(song, type)
        } catch (_: ChartUnavailable) {
            null
        }

    @Throws(Exception::class)
    suspend fun load(option: PreviewOption): ChartPreview = assets.load(option)

    @Throws(Exception::class)
    suspend fun audioFile(audioPath: String, cacheDirectory: String): String =
        assets.audioFile(audioPath, cacheDirectory)

    @Throws(Exception::class)
    fun cachedAudioFile(
        audioPath: String,
        cacheDirectory: String,
        cacheFileName: String? = null,
    ): String? = assets.cachedAudioFile(audioPath, cacheDirectory, cacheFileName)

    @Throws(Exception::class)
    suspend fun streamAudio(
        audioPath: String,
        cacheDirectory: String,
        cacheFileName: String? = null,
        onTotalBytes: (Long) -> Unit = {},
        onChunk: (ByteArray, Int, Int) -> Unit = { _, _, _ -> },
    ): String = assets.streamAudio(audioPath, cacheDirectory, cacheFileName, onTotalBytes, onChunk)
}
