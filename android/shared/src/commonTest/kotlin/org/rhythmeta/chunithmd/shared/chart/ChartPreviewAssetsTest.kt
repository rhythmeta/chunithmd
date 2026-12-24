package org.rhythmeta.chunithmd.shared.chart

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import org.rhythmeta.chunithmd.shared.CatalogSheet
import org.rhythmeta.chunithmd.shared.CatalogSong
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val Mapping = """
{
  "schemaVersion": 1,
  "version": "2.50.14",
  "updateDate": "2026-12-24",
  "generatedAt": "2026-12-24T00:00:00Z",
  "options": {"A112": "2.50.14"},
  "songs": [
    {"title":"Song","id":3,"artist":"Artist","audio":"audio/3.ogg","jacket":"jacket/3.png",
     "bpm":180,"version":"CHUNITHM","releaseTag":"v1 1.00.00","category":"ORIGINAL",
     "releaseDate":"","sortName":"Song","stageName":"stage","netOpenName":"v1 0_0",
     "firstLock":false,"enableUltima":false,"source":"A300","charts":[
      {"type":0,"path":"charts/3/0003_00.c2s","charter":"A","internalLevel":2,"level":"2"},
      {"type":3,"path":"charts/3/0003_03.c2s","charter":"B","internalLevel":13,"level":"13+"}
    ]},
    {"title":"Song","id":8001,"audio":"audio/3.ogg","we_kanji":"止","jacket":"jacket/3.png","charts":[
      {"type":5,"path":"charts/8001/8001_04.c2s","charter":"W","internalLevel":0,"level":""}
    ]}
  ]
}
"""

private val ChartText = "BPM 0 0 120\nTAP 0 0 0 4\nTAP 0 192 6 4"

private class Fixture {
    val root = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "chart-preview-assets-test-${Random.nextLong()}"
    val requests = mutableListOf<String>()
    val audio = ByteArray(96 * 1024) { (it * 31 % 251).toByte() }
    var failingStatus: HttpStatusCode? = null
    var cancelAudio = false
    var offline = false

    fun assets(): ChartPreviewAssets {
        val client = HttpClient(MockEngine { request ->
            check(!offline) { "Offline" }
            val path = request.url.encodedPath
            requests += path
            when {
                path == "/mapping.json" -> respond(Mapping, HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"))
                path == "/charts/3/0003_03.c2s" || path == "/charts/8001/8001_04.c2s" ->
                    respond(ChartText, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/plain"))
                path == "/audio/3.ogg" -> {
                    if (cancelAudio) throw CancellationException("Cancelled transfer")
                    failingStatus?.let { return@MockEngine respond("failed", it) }
                    respond(audio, HttpStatusCode.OK, headersOf(
                        HttpHeaders.ContentType to listOf("audio/ogg"),
                        HttpHeaders.ContentLength to listOf(audio.size.toString()),
                    ))
                }
                else -> respond("missing", HttpStatusCode.NotFound)
            }
        })
        return ChartPreviewAssets(client, FileSystem.SYSTEM, "https://assets.test")
    }

    fun clean() = FileSystem.SYSTEM.deleteRecursively(root, mustExist = false)
}

class ChartPreviewAssetsTest {
    private val song = CatalogSong("3", "Song", sheets = listOf(
        CatalogSheet("std", "basic"),
        CatalogSheet("std", "master"),
        CatalogSheet("we", "【止】", "☆☆"),
    ))

    @Test fun parsesWrappedChusandumpMapping() {
        val song = CatalogSong("3", "Song", sheets = listOf(CatalogSheet("std", "master"), CatalogSheet("we", "【止】")))
        val index = PreviewIndex.parse(Mapping)
        val std = index.options(song, "std").single()
        assertEquals("master", std.label)
        assertEquals("13+", std.rating)
        val we = index.options(song, "we").single()
        assertEquals("charts/8001/8001_04.c2s", we.chartPath)
        assertEquals("止", we.rating)
    }

    @Test fun mappingAndChartsLoadFromAssetHost() = runTest {
        val f = Fixture()
        try {
            val assets = f.assets()
            val options = assets.options(song, "std")
            assertEquals(listOf("basic", "master"), options.map { it.label })
            val master = options.last()
            assertEquals("charts/3/0003_03.c2s", master.chartPath)
            assertEquals("audio/3.ogg", master.audioPath)
            val loaded = assets.load(master)
            assertEquals(3, loaded.chart.difficulty)
            assertEquals("audio/3.ogg", loaded.audioPath)
            assertEquals(2, loaded.chart.notes.size)
            val we = assets.options(song, "we").single()
            assertEquals("charts/8001/8001_04.c2s", we.chartPath)
            assertEquals("audio/3.ogg", we.audioPath)
            assertEquals(5, we.level)
            assertEquals("止", we.rating)
            // Mapping is cached for the process, including across difficulty tabs.
            assets.options(song, "std")
            assertEquals(1, f.requests.count { it == "/mapping.json" })
            assertTrue(f.requests.contains("/charts/3/0003_03.c2s"))
        } finally { f.clean() }
    }

    @Test fun audioIsDownloadedOnceAndReusedOffline() = runTest {
        val f = Fixture()
        try {
            val first = f.assets()
            val path = first.audioFile("audio/3.ogg", f.root.toString())
            assertEquals((f.root / "audio/3.ogg").toString(), path)
            val file = path.toPath()
            assertTrue(FileSystem.SYSTEM.exists(file))
            assertContentEquals(f.audio, FileSystem.SYSTEM.read(file) { readByteArray() })
            assertEquals(listOf("/audio/3.ogg"), f.requests)

            // Same process and a fresh process both hit the completed cache entry.
            assertEquals(path, first.audioFile("audio/3.ogg", f.root.toString()))
            f.offline = true
            assertEquals(path, f.assets().audioFile("audio/3.ogg", f.root.toString()))
            assertEquals(listOf("/audio/3.ogg"), f.requests)
            assertEquals(listOf("3.ogg"), FileSystem.SYSTEM.list(f.root / "audio").map { it.name })
        } finally { f.clean() }
    }


    @Test fun streamingAudioForwardsChunksAndContentLength() = runTest {
        val f = Fixture()
        try {
            val assets = f.assets()
            var total = -1L
            var received = 0
            var chunks = 0
            val path = assets.streamAudio("audio/3.ogg", f.root.toString(), onTotalBytes = { total = it }) { bytes, offset, length ->
                chunks++
                received += length
                assertTrue(length > 0 && offset >= 0 && offset + length <= bytes.size)
            }
            assertEquals(f.audio.size.toLong(), total)
            assertEquals(f.audio.size, received)
            assertTrue(chunks > 1, "chunks=$chunks")
            assertContentEquals(f.audio, FileSystem.SYSTEM.read(path.toPath()) { readByteArray() })
            assertEquals(path, assets.cachedAudioFile("audio/3.ogg", f.root.toString()))
            assertNull(assets.cachedAudioFile("audio/4.ogg", f.root.toString()))
        } finally { f.clean() }
    }


    @Test fun flatCacheFileNameSupportsMaimaidStyleLayout() = runTest {
        val f = Fixture()
        try {
            val assets = f.assets()
            val path = assets.streamAudio("audio/3.ogg", f.root.toString(), cacheFileName = "2999.ogg")
            assertEquals((f.root / "2999.ogg").toString(), path)
            assertTrue(FileSystem.SYSTEM.exists(f.root / "2999.ogg"))
            assertEquals(path, assets.cachedAudioFile("audio/3.ogg", f.root.toString(), cacheFileName = "2999.ogg"))
            assertNull(assets.cachedAudioFile("audio/3.ogg", f.root.toString()))
            assertFailsWith<IllegalArgumentException> {
                assets.streamAudio("audio/3.ogg", f.root.toString(), cacheFileName = "../2999.ogg")
            }
        } finally { f.clean() }
    }

    @Test fun failedOrCancelledAudioLeavesNoPartialFile() = runTest {
        val f = Fixture()
        try {
            val assets = f.assets()
            f.failingStatus = HttpStatusCode.NotFound
            assertFailsWith<ChartUnavailable> { assets.audioFile("audio/3.ogg", f.root.toString()) }
            f.failingStatus = HttpStatusCode.InternalServerError
            assertFailsWith<IllegalStateException> { assets.audioFile("audio/3.ogg", f.root.toString()) }
            f.failingStatus = null
            f.cancelAudio = true
            assertFailsWith<CancellationException> { assets.audioFile("audio/3.ogg", f.root.toString()) }
            assertFalse(FileSystem.SYSTEM.exists(f.root / "audio/3.ogg"))
            assertTrue(FileSystem.SYSTEM.listOrNull(f.root / "audio").orEmpty().isEmpty())

            // A later successful request can still populate the cache.
            f.cancelAudio = false
            val path = assets.audioFile("audio/3.ogg", f.root.toString())
            assertContentEquals(f.audio, FileSystem.SYSTEM.read(path.toPath()) { readByteArray() })
        } finally { f.clean() }
    }

    @Test fun unsafeAudioPathsAreRejectedBeforeNetworking() = runTest {
        val f = Fixture()
        try {
            val assets = f.assets()
            for (path in listOf("../secret.ogg", "audio/../3.ogg", "audio/3.mp3", "/audio/3.ogg")) {
                assertFailsWith<IllegalArgumentException>(path) { assets.audioFile(path, f.root.toString()) }
            }
            assertTrue(f.requests.isEmpty())
            assertFalse(FileSystem.SYSTEM.exists(f.root))
        } finally { f.clean() }
    }
}
