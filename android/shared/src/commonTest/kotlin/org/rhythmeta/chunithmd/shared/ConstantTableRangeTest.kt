package org.rhythmeta.chunithmd.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import org.rhythmeta.chunithmd.shared.backup.BackupCodec
import org.rhythmeta.chunithmd.shared.backup.BackupProfile
import org.rhythmeta.chunithmd.shared.backup.BackupSnapshot
import org.rhythmeta.chunithmd.shared.backup.SnapshotFile
import org.rhythmeta.chunithmd.shared.backup.SnapshotFiles

class ConstantTableRangeTest {
    @Test
    fun rangeLabelKeepsWholeRangesCompact() {
        assertEquals("15~16", constantTableRangeLabel(15.0, 16.0))
        assertEquals("1~2", constantTableRangeLabel(1.0, 2.0))
        assertEquals("15.5~16.0", constantTableRangeLabel(15.5, 16.0))
        assertEquals("14.5~15.5", constantTableRangeLabel(15.5, 14.5))
    }

    @Test
    fun rangeSectionsIncludeBothEndpoints() {
        val entries = listOf(
            entry("a", 15.0),
            entry("b", 15.4),
            entry("c", 15.5),
            entry("d", 15.9),
            entry("e", 16.0),
            entry("f", 16.1),
        )
        val sections = constantTableRangeSections(entries, 15.5, 16.0)
        assertEquals(listOf("16.0", "15.9", "15.5"), sections.map { it.constantLabel })
        assertEquals(listOf("e"), sections.first().entries.map { it.sheetKey })
    }

    @Test
    fun rangeAdjustMovesTheOppositeEndpoint() {
        assertEquals(
            ConstantTableRangeValue(14.9, 15.9),
            ChunithmConstantTableRange.adjust(ConstantTableRangeValue(15.0, 16.0), 14.9, 16.0),
        )
        assertEquals(
            ConstantTableRangeValue(14.8, 15.8),
            ChunithmConstantTableRange.adjust(ConstantTableRangeValue(15.0, 16.0), 14.8, 16.0),
        )
        assertEquals(
            ConstantTableRangeValue(15.0, 15.1),
            ChunithmConstantTableRange.adjust(ConstantTableRangeValue(15.0, 16.0), 15.0, 15.1),
        )
    }

    @Test
    fun normalizedClampsToMaximumGroupCount() {
        assertEquals(ConstantTableRangeValue(14.0, 15.0), ChunithmConstantTableRange.normalized(14.0, 16.0))
        assertEquals(ConstantTableRangeValue(15.0, 16.0), ChunithmConstantTableRange.normalized(16.0, 15.0))
    }

    @Test
    fun personalBridgePersistsPortableSettings() {
        val files = MemorySnapshotFiles()
        val bridge = PersonalDataBridge(files)
        bridge.setConstantTableSettings(minConstant = 14.5, maxConstant = 15.4, includeScores = true)
        assertEquals(ConstantTableSettings(14.5, 15.4, true), bridge.constantTableSettings())
        val snapshot = BackupCodec.decode(requireNotNull(files["personal.pb.gz"]))
        assertEquals(
            ConstantTableSettingsBackup.keys,
            snapshot.settings.map { it.key }.filter { it.startsWith("chunithmd.constant_table.") }.toSet(),
        )
    }

    @Test
    fun portableSnapshotRestoresSettingsIntoFreshStore() {
        val settings = ConstantTableSettings(14.5, 15.4, includeScores = true)
        val snapshot = BackupSnapshot(
            magic = "RHYTHMETA_BACKUP",
            formatVersion = 1,
            game = "chunithmd",
            profiles = listOf(BackupProfile(
                id = "00000000-0000-4000-8000-000000000001",
                name = "test",
                server = "jp",
                active = true,
            )),
            settings = ConstantTableSettingsBackup.settingsOf(settings),
        )
        val files = MemorySnapshotFiles()
        files.write("personal.pb.gz", BackupCodec.encode(snapshot))
        assertEquals(settings, PersonalDataBridge(files).constantTableSettings())
    }

    @Test
    fun missingBackupSettingsFallBackToDefaults() {
        assertEquals(ConstantTableSettings(), ConstantTableSettingsBackup.from(emptyList()))
    }

    @Test
    fun worldsEndSettingsRoundTripThroughPortableBackupKeys() {
        val settings = ConstantTableSettings(
            minConstant = 14.5,
            maxConstant = 15.4,
            includeScores = true,
            worldsEnd = true,
            filterCategories = listOf("ORIGINAL"),
            filterVersions = listOf("Mate"),
            filterPlayableOnly = true,
            filterHideDeleted = true,
            filterFavoritesOnly = true,
        )
        val rows = ConstantTableSettingsBackup.settingsOf(settings)
        assertEquals(ConstantTableSettingsBackup.keys, rows.map { it.key }.toSet())
        assertEquals(settings, ConstantTableSettingsBackup.from(rows))
        val snapshot = BackupSnapshot(
            magic = "RHYTHMETA_BACKUP",
            formatVersion = 1,
            game = "chunithmd",
            profiles = listOf(BackupProfile(
                id = "00000000-0000-4000-8000-000000000001",
                name = "test",
                server = "jp",
                active = true,
            )),
            settings = rows,
        )
        BackupCodec.validate(snapshot)
    }

    @Test
    fun settingsRoundTripThroughPortableBackupKeys() {
        val settings = ConstantTableSettings(minConstant = 14.5, maxConstant = 15.4, includeScores = true)
        val rows = ConstantTableSettingsBackup.settingsOf(settings)
        assertEquals(ConstantTableSettingsBackup.keys, rows.map { it.key }.toSet())
        assertEquals(settings, ConstantTableSettingsBackup.from(rows))
        val snapshot = BackupSnapshot(
            magic = "RHYTHMETA_BACKUP",
            formatVersion = 1,
            game = "chunithmd",
            profiles = listOf(BackupProfile(
                id = "00000000-0000-4000-8000-000000000001",
                name = "test",
                server = "jp",
                active = true,
            )),
            settings = rows,
        )
        BackupCodec.validate(snapshot)
    }

    private class MemorySnapshotFiles : SnapshotFiles {
        private val files = mutableMapOf<String, ByteArray>()
        operator fun get(name: String): ByteArray? = files[name]
        override fun read(name: String) = SnapshotFile(files[name])
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun delete(name: String) { files.remove(name) }
    }

    private fun entry(key: String, constant: Double) = ConstantTableEntry(
        sheetKey = key,
        songId = key,
        title = key,
        imageName = "$key.png",
        difficulty = "master",
        type = "std",
        constant = constant,
    )
}
