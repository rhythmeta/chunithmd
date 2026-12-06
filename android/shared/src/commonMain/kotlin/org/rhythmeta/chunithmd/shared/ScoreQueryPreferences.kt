package org.rhythmeta.chunithmd.shared

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.rhythmeta.chunithmd.shared.backup.BackupSetting

data class ScoreQueryPreferences(
    val filters: ScoreQueryFilterSettings = ScoreQueryFilterSettings(),
    val dimension: ScoreQueryDimension = ScoreQueryDimension.Rank,
)

object ScoreQuerySettingsBackup {
    const val FILTERS = "chunithmd.score_query.filters"
    const val DIMENSION = "chunithmd.score_query.dimension"
    val keys = setOf(FILTERS, DIMENSION)

    private val json = Json { ignoreUnknownKeys = true }

    fun encodeFilters(filters: ScoreQueryFilterSettings): String = json.encodeToString(filters)

    fun decodeFilters(value: String?): ScoreQueryFilterSettings {
        if (value == null) return ScoreQueryFilterSettings()
        val decoded = try {
            json.decodeFromString<ScoreQueryFilterSettings>(value)
        } catch (_: SerializationException) {
            return ScoreQueryFilterSettings()
        }
        return decoded.takeIf { it.minLevel in 1.0..16.0 && it.maxLevel in it.minLevel..16.0 }
            ?: ScoreQueryFilterSettings()
    }

    fun dimension(value: String?): ScoreQueryDimension =
        ScoreQueryDimension.entries.firstOrNull { it.name == value } ?: ScoreQueryDimension.Rank

    fun from(settings: List<BackupSetting>): ScoreQueryPreferences = ScoreQueryPreferences(
        filters = decodeFilters(settings.firstOrNull { it.key == FILTERS }?.stringValue),
        dimension = dimension(settings.firstOrNull { it.key == DIMENSION }?.stringValue),
    )

    fun filterSetting(filters: ScoreQueryFilterSettings) =
        BackupSetting(key = FILTERS, kind = "string", stringValue = encodeFilters(filters))

    fun dimensionSetting(dimension: ScoreQueryDimension) =
        BackupSetting(key = DIMENSION, kind = "string", stringValue = dimension.name)

    fun settingsOf(preferences: ScoreQueryPreferences): List<BackupSetting> =
        listOf(filterSetting(preferences.filters), dimensionSetting(preferences.dimension))
}
