package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.backup.BackupSetting

/** Persisted page settings for the constant table, shared by both clients and backups. */
data class ConstantTableSettings(
    val minConstant: Double = 15.0,
    val maxConstant: Double = 16.0,
    val includeScores: Boolean = false,
    /** The WORLD'S END mode of the same page; the constant sliders are disabled while on. */
    val worldsEnd: Boolean = false,
    val filterCategories: List<String> = emptyList(),
    val filterVersions: List<String> = emptyList(),
    val filterPlayableOnly: Boolean = false,
    val filterHideDeleted: Boolean = false,
    val filterFavoritesOnly: Boolean = false,
) {
    fun normalized(): ConstantTableSettings {
        val range = ChunithmConstantTableRange.normalized(minConstant, maxConstant)
        return copy(
            minConstant = range.minimum,
            maxConstant = range.maximum,
            filterCategories = filterCategories.distinct().sorted(),
            filterVersions = filterVersions.distinct().sorted(),
        )
    }

    /** The constant-table sheet deliberately exposes categories/versions/favorites/availability only. */
    fun toCatalogFilters(): CatalogFilters = CatalogFilters(
        categories = filterCategories.toSet(),
        versions = filterVersions.toSet(),
        playableOnly = filterPlayableOnly,
        hideDeleted = filterHideDeleted,
        favoritesOnly = filterFavoritesOnly,
    )

    fun withFilters(filters: CatalogFilters): ConstantTableSettings = copy(
        filterCategories = filters.categories.sorted(),
        filterVersions = filters.versions.sorted(),
        filterPlayableOnly = filters.playableOnly,
        filterHideDeleted = filters.hideDeleted,
        filterFavoritesOnly = filters.favoritesOnly,
    )
}

/**
 * Portable backup representation.
 *
 * The keys intentionally have no platform prefix: an Android backup restores on iOS and vice
 * versa, and both clients read the same allowlisted fields from `Snapshot.settings`.
 */
object ConstantTableSettingsBackup {
    const val MIN_KEY = "chunithmd.constant_table.min"
    const val MAX_KEY = "chunithmd.constant_table.max"
    const val INCLUDE_KEY = "chunithmd.constant_table.include_scores"
    const val WORLDS_END_KEY = "chunithmd.constant_table.worlds_end"
    const val FILTER_CATEGORIES_KEY = "chunithmd.constant_table.filter_categories"
    const val FILTER_VERSIONS_KEY = "chunithmd.constant_table.filter_versions"
    const val FILTER_PLAYABLE_KEY = "chunithmd.constant_table.filter_playable_only"
    const val FILTER_HIDE_DELETED_KEY = "chunithmd.constant_table.filter_hide_deleted"
    const val FILTER_FAVORITES_KEY = "chunithmd.constant_table.filter_favorites_only"
    val keys: Set<String> = setOf(
        MIN_KEY, MAX_KEY, INCLUDE_KEY, WORLDS_END_KEY,
        FILTER_CATEGORIES_KEY, FILTER_VERSIONS_KEY,
        FILTER_PLAYABLE_KEY, FILTER_HIDE_DELETED_KEY, FILTER_FAVORITES_KEY,
    )

    fun settingsOf(settings: ConstantTableSettings): List<BackupSetting> {
        val normalized = settings.normalized()
        return listOf(
            BackupSetting(key = MIN_KEY, kind = "float", doubleValue = normalized.minConstant),
            BackupSetting(key = MAX_KEY, kind = "float", doubleValue = normalized.maxConstant),
            BackupSetting(key = INCLUDE_KEY, kind = "bool", boolValue = normalized.includeScores),
            BackupSetting(key = WORLDS_END_KEY, kind = "bool", boolValue = normalized.worldsEnd),
            BackupSetting(key = FILTER_CATEGORIES_KEY, kind = "strings", stringValues = normalized.filterCategories),
            BackupSetting(key = FILTER_VERSIONS_KEY, kind = "strings", stringValues = normalized.filterVersions),
            BackupSetting(key = FILTER_PLAYABLE_KEY, kind = "bool", boolValue = normalized.filterPlayableOnly),
            BackupSetting(key = FILTER_HIDE_DELETED_KEY, kind = "bool", boolValue = normalized.filterHideDeleted),
            BackupSetting(key = FILTER_FAVORITES_KEY, kind = "bool", boolValue = normalized.filterFavoritesOnly),
        )
    }

    fun from(settings: List<BackupSetting>): ConstantTableSettings {
        fun doubleValue(key: String): Double? =
            settings.firstOrNull { it.key == key && it.kind == "float" }?.doubleValue
        fun boolValue(key: String): Boolean? =
            settings.firstOrNull { it.key == key && it.kind == "bool" }?.boolValue
        fun strings(key: String): List<String> =
            settings.firstOrNull { it.key == key && it.kind == "strings" }?.stringValues.orEmpty()
        return ConstantTableSettings(
            minConstant = doubleValue(MIN_KEY) ?: 15.0,
            maxConstant = doubleValue(MAX_KEY) ?: 16.0,
            includeScores = boolValue(INCLUDE_KEY) ?: false,
            worldsEnd = boolValue(WORLDS_END_KEY) ?: false,
            filterCategories = strings(FILTER_CATEGORIES_KEY),
            filterVersions = strings(FILTER_VERSIONS_KEY),
            filterPlayableOnly = boolValue(FILTER_PLAYABLE_KEY) ?: false,
            filterHideDeleted = boolValue(FILTER_HIDE_DELETED_KEY) ?: false,
            filterFavoritesOnly = boolValue(FILTER_FAVORITES_KEY) ?: false,
        ).normalized()
    }
}
