package org.rhythmeta.chunithmd.shared.backup

import org.rhythmeta.chunithmd.shared.ConstantTableSettingsBackup
import org.rhythmeta.chunithmd.shared.ScoreQuerySettingsBackup
import org.rhythmeta.chunithmd.shared.localization.tr

/** The native preference adapter must never receive a key with the wrong value type. */
object BackupSettings {
    private val kinds = mapOf(
        "theme.color_mode" to "int", "theme.key_color" to "int", "theme.page_scale" to "int",
        "theme.palette_style" to "string", "theme.color_spec" to "string",
        "theme.enable_blur" to "bool", "theme.enable_floating_bottom_bar" to "bool",
        "theme.enable_floating_bottom_bar_blur" to "bool", "theme.enable_predictive_back" to "bool",
        "theme.show_scanner_bounding_boxes" to "bool",
        "theme.enable_top_bar_progressive_blur" to "bool",
        "theme.western_font" to "string", "theme.cjk_font" to "string",
        "catalog.sort" to "string", "catalog.ascending" to "bool",
        "catalog.categories" to "strings", "catalog.versions" to "strings",
        "catalog.difficulties" to "strings", "catalog.types" to "strings",
        "catalog.min_level" to "float", "catalog.max_level" to "float",
        "catalog.playable_only" to "bool", "catalog.hide_deleted" to "bool", "catalog.favorites_only" to "bool",
        "catalog.catalog_grid_columns" to "int", "catalog.score_query_grid_columns" to "int",
        "catalog.collections_grid_columns" to "int",
        "best.best_count" to "int", "best.new_count" to "int", "best.selected_version" to "string",
        "plate.selected_version" to "string", "plate.plate_type" to "string", "plate.difficulty" to "string",
        "plate.remaining_only" to "bool",
    )
    private val portableKinds = mapOf(
        ScoreQuerySettingsBackup.FILTERS to "string",
        ScoreQuerySettingsBackup.DIMENSION to "string",
        ConstantTableSettingsBackup.MIN_KEY to "float",
        ConstantTableSettingsBackup.MAX_KEY to "float",
        ConstantTableSettingsBackup.INCLUDE_KEY to "bool",
        ConstantTableSettingsBackup.WORLDS_END_KEY to "bool",
        ConstantTableSettingsBackup.FILTER_CATEGORIES_KEY to "strings",
        ConstantTableSettingsBackup.FILTER_VERSIONS_KEY to "strings",
        ConstantTableSettingsBackup.FILTER_PLAYABLE_KEY to "bool",
        ConstantTableSettingsBackup.FILTER_HIDE_DELETED_KEY to "bool",
        ConstantTableSettingsBackup.FILTER_FAVORITES_KEY to "bool",
    )

    fun validate(setting: BackupSetting) {
        if (setting.key.startsWith("android.chunithmd.")) {
            val kind = kinds[setting.key.removePrefix("android.chunithmd.")]
            require(kind != null && setting.kind == kind) { tr("Unsupported personal setting: {0}", setting.key) }
            when (kind) {
                "int" -> require(setting.integerValue in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
                "float" -> require(setting.doubleValue.isFinite() && setting.doubleValue.toFloat().isFinite())
            }
            return
        }
        val portableKind = portableKinds[setting.key] ?: return
        require(setting.kind == portableKind) { tr("Unsupported personal setting: {0}", setting.key) }
        if (portableKind == "float") {
            require(setting.doubleValue.isFinite() && setting.doubleValue.toFloat().isFinite()) {
                tr("Unsupported personal setting: {0}", setting.key)
            }
        }
    }
}
