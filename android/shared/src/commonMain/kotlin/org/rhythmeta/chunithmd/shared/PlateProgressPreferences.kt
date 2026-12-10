package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.backup.BackupSetting

data class PlateProgressPreferences(
    val selectedVersion: String? = null,
    val plateType: PlateType = PlateType.Spirit,
    val difficulty: String? = null,
    val remainingOnly: Boolean = false,
)

object PlateProgressSettingsBackup {
    // Android v1 backups already use these keys. Both clients now read and write them.
    private const val PREFIX = "android.chunithmd.plate."
    internal const val IOS_DEFAULT_DIFFICULTY = "master"
    private const val VERSION = PREFIX + "selected_version"
    private const val TYPE = PREFIX + "plate_type"
    private const val DIFFICULTY = PREFIX + "difficulty"
    private const val REMAINING_ONLY = PREFIX + "remaining_only"

    fun from(settings: List<BackupSetting>, defaultDifficulty: String? = null): PlateProgressPreferences {
        val values = settings.filter { it.key.startsWith(PREFIX) }.associateBy(BackupSetting::key)
        return PlateProgressPreferences(
            selectedVersion = values[VERSION]?.stringValue?.takeIf(String::isNotBlank),
            plateType = PlateType.entries.firstOrNull { it.name == values[TYPE]?.stringValue } ?: PlateType.Spirit,
            difficulty = if (values.isEmpty()) defaultDifficulty else {
                values[DIFFICULTY]?.stringValue?.takeIf { it in PlateProgressCalculator.difficulties }
            },
            remainingOnly = values[REMAINING_ONLY]?.boolValue ?: false,
        )
    }

    fun settingsOf(preferences: PlateProgressPreferences): List<BackupSetting> = listOf(
        BackupSetting(key = VERSION, kind = "string", stringValue = preferences.selectedVersion.orEmpty()),
        BackupSetting(key = TYPE, kind = "string", stringValue = preferences.plateType.name),
        // Explicitly encode all difficulties so it remains distinct from an old snapshot with no settings.
        BackupSetting(key = DIFFICULTY, kind = "string", stringValue = preferences.difficulty.orEmpty()),
        BackupSetting(key = REMAINING_ONLY, kind = "bool", boolValue = preferences.remainingOnly),
    )

    fun isPlateSetting(setting: BackupSetting): Boolean = setting.key.startsWith(PREFIX)
}
