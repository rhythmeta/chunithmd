package org.rhythmeta.chunithmd.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

@Serializable
data class StaticManifest(
    val schemaVersion: Int,
    val product: String,
    val version: String,
    val sha256: String,
    val bundle: String,
    val createdAt: String,
    val assets: StaticAssets,
    /** Absent on manifests produced before the build started measuring download sizes. */
    val sizes: StaticManifestSizes? = null,
)

/**
 * Byte sizes published by the static-asset build.
 *
 * The numbers are measured from the bytes stored in the published tree, so they describe a whole
 * first-run download: the catalog bundle plus every jacket image.
 */
@Serializable
data class StaticManifestSizes(
    val bundleBytes: Long = 0,
    val imageBytes: Long = 0,
    val totalBytes: Long = 0,
)

@Serializable
data class StaticAssets(
    val jacketBaseUrl: String,
)

@Serializable
data class CatalogBundle(
    val schemaVersion: Int,
    val catalog: Catalog,
    val aliases: Map<String, List<String>> = emptyMap(),
    val dan: DanCatalog? = null,
) {
    // Derived from this snapshot only. A copy with new aliases gets a fresh index.
    internal val queryIndex by lazy { CatalogIndex(this) }
}

@Serializable
data class Catalog(
    val regions: List<String> = emptyList(),
    val categories: List<JsonElement> = emptyList(),
    val difficulties: List<JsonElement> = emptyList(),
    val types: List<JsonElement> = emptyList(),
    val versions: List<CatalogVersion> = emptyList(),
    val songs: List<CatalogSong>,
    val danVersions: List<String> = emptyList(),
    val danArchive: List<ArchivedDanChart> = emptyList(),
)

@Serializable
data class CatalogVersion(
    val version: String,
    val abbr: String = version,
    val releaseDate: String? = null,
)

@Serializable
data class CatalogSong(
    val songId: String,
    val title: String,
    val artist: String = "",
    val category: String = "",
    val bpm: Double? = null,
    val imageName: String = "",
    val version: String? = null,
    val releaseDate: String? = null,
    val sheets: List<CatalogSheet> = emptyList(),
    val regionOverrides: Map<String, RegionOverride> = emptyMap(),
)

@Serializable
data class CatalogSheet(
    val type: String,
    val difficulty: String,
    val level: String = "",
    val levelValue: Double? = null,
    val regions: Map<String, Boolean> = emptyMap(),
    val noteDesigner: String? = null,
    val noteCounts: CatalogNoteCounts? = null,
    val internalLevelValue: Double? = null,
    val danLevels: Map<String, String> = emptyMap(),
)

@Serializable
data class CatalogNoteCounts(
    val tap: Int? = null,
    val hold: Int? = null,
    val slide: Int? = null,
    val air: Int? = null,
    val flick: Int? = null,
    val total: Int? = null,
)

@Serializable
data class RegionOverride(
    val available: Boolean,
    val charts: Map<String, RegionChartOverride> = emptyMap(),
)

@Serializable
data class RegionChartOverride(
    val available: Boolean,
    val level: String? = null,
    val levelValue: Double? = null,
)

@Serializable
data class CachedSnapshot(
    val manifest: StaticManifest,
    val bundleJson: String,
)

object CatalogJson {
    val codec = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun decodeManifest(source: String): StaticManifest = codec.decodeFromString(source)
    fun decodeBundle(source: String): CatalogBundle = codec.decodeFromString(source)
    fun decodeSnapshot(source: String): CachedSnapshot = codec.decodeFromString(source)
    fun encodeSnapshot(snapshot: CachedSnapshot): String = codec.encodeToString(snapshot)
    fun encodeBundle(bundle: CatalogBundle): String = codec.encodeToString(bundle)
}

fun CatalogSong.isPlayableInJp(): Boolean = sheets.any { it.regions["jp"] == true }

/** Resolve regional levels without changing chart identity, availability, or note data. */
fun CatalogSong.sheetForServer(sheet: CatalogSheet, server: ProfileServer): CatalogSheet {
    if (server != ProfileServer.Cn) return sheet
    val override = regionOverrides["cn"]?.charts?.get("${sheet.type}:${sheet.difficulty}") ?: return sheet
    return sheet.copy(
        level = override.level ?: sheet.level,
        levelValue = override.levelValue ?: sheet.levelValue,
        internalLevelValue = override.levelValue ?: sheet.internalLevelValue,
    )
}

fun CatalogSong.isPlayableIn(region: String): Boolean = when {
    region.equals("cn", ignoreCase = true) -> {
        val override = regionOverrides["cn"]
        if (override?.charts?.isNotEmpty() == true) {
            override.charts.values.any { it.available }
        } else {
            override?.available == true
        }
    }
    else -> sheets.any { isSheetPlayableIn(it, region) }
}

fun CatalogSong.isSheetPlayableIn(sheet: CatalogSheet, region: String): Boolean = when {
    region.equals("cn", ignoreCase = true) -> {
        val override = regionOverrides["cn"]
        if (override?.charts?.isNotEmpty() == true) {
            override.charts["${sheet.type}:${sheet.difficulty}"]?.available == true
        } else {
            override?.available == true
        }
    }
    else -> sheet.regions[region.lowercase()] == true
}

fun CatalogSong.isPlayableInAnyServer(): Boolean =
    isPlayableIn("jp") || isPlayableIn("intl") || isPlayableIn("cn")

fun CatalogBundle.latestPlayableVersion(server: ProfileServer): String? {
    val region = server.wireValue
    return catalog.versions.asReversed().firstOrNull { version ->
        catalog.songs.any { song ->
            song.version.equals(version.version, ignoreCase = true) && song.isPlayableIn(region)
        }
    }?.version
}

fun CatalogSong.isDeletedInJp(): Boolean = !isPlayableInJp()

fun CatalogSong.isWorldsEnd(): Boolean = sheets.any { it.type.equals("we", ignoreCase = true) }

fun CatalogSong.highestJpStandardLevel(): Double? = sheets
    .asSequence()
    .filter { it.regions["jp"] == true && !it.type.equals("we", ignoreCase = true) }
    .mapNotNull(CatalogSheet::levelValue)
    .maxOrNull()

fun CatalogSong.highestJpWorldsEndStars(): Int? = sheets
    .asSequence()
    .filter { it.regions["jp"] == true && it.type.equals("we", ignoreCase = true) }
    .mapNotNull(CatalogSheet::worldsEndStars)
    .maxOrNull()

fun CatalogSheet.worldsEndStars(): Int? = worldsEndStarCount(level)

internal fun worldsEndStarCount(level: String): Int? {
    val stars = level.count { it == '☆' }
    return stars.takeIf { it > 0 }
}

fun CatalogSheet.normalizedDifficulty(): String = difficulty.lowercase()

fun CatalogSheet.normalizedType(): String = type.lowercase()
