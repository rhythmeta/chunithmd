package org.rhythmeta.chunithmd.shared

import kotlinx.serialization.Serializable

@Serializable
data class DanCatalog(val versions: List<DanVersion>, val pools: Map<String, DanPool> = emptyMap())

@Serializable
data class DanVersion(val name: String, val classes: List<DanClass>)

@Serializable
data class DanClass(val name: String, val courses: List<DanCourse>)

@Serializable
data class DanCourse(
    val name: String,
    val life: Int,
    val damage: String,
    val loss: Int? = null,
    val recovery: DanRecovery? = null,
    val note: String = "",
    val tracks: List<DanTrack>,
)

@Serializable
data class DanRecovery(val trigger: String, val amount: Int)

@Serializable
data class DanPool(
    val label: String,
    val status: String? = null,
    val rule: DanPoolRule? = null,
    // Legacy bundles contain snapshots. New bundles only carry rules.
    val charts: List<DanTrack> = emptyList(),
)

@Serializable
data class DanPoolRule(
    val levels: Set<String> = emptySet(),
    val difficulty: String? = null,
    val songIds: List<String> = emptyList(),
    val constants: Map<String, Double> = emptyMap(),
    val levelOverrides: Map<String, String> = emptyMap(),
)

@Serializable
data class ArchivedDanChart(
    val title: String,
    val difficulty: String,
    val danLevels: Map<String, String>,
)

@Serializable
data class DanTrack(
    val title: String = "",
    val difficulty: String = "",
    val level: String = "",
    val constant: Double? = null,
    val displayTitle: String? = null,
    val poolId: String? = null,
    val songId: String? = null,
) {
    val isWorldsEnd: Boolean get() = difficulty == "WE"
}
