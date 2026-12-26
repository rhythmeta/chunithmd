package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.shared.backup.*
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.collection.*
import org.rhythmeta.chunithmd.shared.importing.*
import org.rhythmeta.chunithmd.shared.community.mergeCommunityAliases

/** Native clients edit the same portable store used by backup/restore. Every edit rereads
 * the current snapshot so a completed cloud restore cannot be overwritten by stale UI. */
class PersonalDataBridge(private val files: SnapshotFiles) {
    private val codec = CatalogJson.codec

    @Throws(Exception::class)
    fun snapshotJson(): String = codec.encodeToString(read())

    private fun read(): BackupSnapshot {
        files.read("personal.pb.gz").bytes?.let { return BackupCodec.decode(it) }
        val now = Clock.System.now().toEpochMilliseconds()
        val initial = BackupSnapshot(magic = "RHYTHMETA_BACKUP", formatVersion = 1,
            game = "chunithmd", createdAt = now, clientVersion = "1",
            profiles = listOf(BackupProfile(id = uuid(), name = tr("我的档案"), server = "jp", active = true, createdAt = now)))
        write(initial)
        return initial
    }

    private fun write(snapshot: BackupSnapshot) {
        check(files.read("restore-pending.pb.gz").bytes == null) { tr("正在恢复备份，请稍后再试") }
        files.write("personal.pb.gz", BackupCodec.encode(snapshot))
    }

    @Throws(Exception::class)
    fun saveProfile(id: String?, name: String, server: String, title: String, gameVersion: String? = null): String {
        val draft = ProfileDraft(name, ProfileServer.fromWire(server), title, gameVersion).normalized()
        require(draft.isValid()) { tr("请输入档案名称") }
        val state = read()
        val existing = state.profiles.firstOrNull { it.id == id }
        val profile = (existing ?: BackupProfile(id = uuid(), createdAt = Clock.System.now().toEpochMilliseconds()))
            .copy(name = draft.name, server = draft.server.wireValue, title = draft.title, gameVersion = draft.gameVersion.orEmpty())
        write(state.copy(profiles = if (existing == null) state.profiles + profile else state.profiles.map { if (it.id == id) profile else it }))
        return profile.id
    }

    @Throws(Exception::class)
    fun setAvatar(profileId: String, base64: String) {
        val state = read()
        val bytes = kotlin.io.encoding.Base64.Default.decode(base64)
        require(bytes.size <= 16 * 1024 * 1024)
        require(state.profiles.any { it.id == profileId })
        write(state.copy(profiles = state.profiles.map { if (it.id == profileId) it.copy(avatar = bytes) else it }))
    }

    @Throws(Exception::class)
    fun activateProfile(id: String) {
        write(read().activatingProfile(id))
    }

    /** Prepares a replacement and its UI data from one version of the personal snapshot. */
    @Throws(Exception::class)
    fun prepareProfileSwitch(id: String, bundle: CatalogBundle?): PreparedProfileSwitch {
        val bytes = requireNotNull(files.read("personal.pb.gz").bytes)
        val state = BackupCodec.decode(bytes).activatingProfile(id)
        val activeRecords = records(state)
        val best = bundle?.let { buildBestTableEntries(it, activeRecords, server(state), profileVersion(it, state)) }.orEmpty()
        val rating = standardPlayerRating(best).displayedRating
        return PreparedProfileSwitch(
            encodedSnapshot = BackupCodec.encode(state),
            snapshotJson = codec.encodeToString(state),
            playRecords = playHistory(state),
            chartProgress = chartProgressForRecords(activeRecords),
            best = best,
            rating = rating,
        )
    }

    private fun BackupSnapshot.activatingProfile(id: String): BackupSnapshot {
        require(profiles.any { it.id == id })
        return copy(profiles = profiles.map { it.copy(active = it.id == id) })
    }

    @Throws(Exception::class)
    fun deleteProfile(id: String) {
        val state = read()
        require(state.profiles.none { it.id == id && it.active }) { tr("不能删除当前档案") }
        write(state.copy(profiles = state.profiles.filterNot { it.id == id },
            scores = state.scores.filterNot { it.profileId == id }, playRecords = state.playRecords.filterNot { it.result.profileId == id }))
    }

    @Throws(Exception::class)
    fun saveScore(songId: String, type: String, difficulty: String, score: Int, clear: String, combo: String, chain: String) {
        require(clear.isEmpty() || ClearType.fromWire(clear) != null)
        require(combo.isEmpty() || FullComboType.fromWire(combo) != null)
        require(chain.isEmpty() || FullChainType.fromWire(chain) != null)
        require(ChunithmScoreRules.isValid(score)) { tr("分数需在 0–1,010,000 之间") }
        val state = read()
        val profile = state.profiles.first { it.active }
        val result = BackupScore(profileId = profile.id, chartKey = "$songId:$type:$difficulty", songId = songId,
            score = score, rank = ChunithmScoreRules.rank(score), achievedAt = Clock.System.now().toEpochMilliseconds(),
            clear = clear, fc = combo, fs = chain)
        write(state.copy(playRecords = state.playRecords + BackupPlayRecord(uuid(), result)))
    }

    @Throws(Exception::class)
    fun saveScannedScore(bundle: CatalogBundle, profileId: String, region: String, chartKey: String,
        scoreText: String, clear: String, combo: String, chain: String = "") {
        require(chain.isEmpty() || FullChainType.fromWire(chain) != null)
        val command = requireNotNull(org.rhythmeta.chunithmd.shared.scanner.ScoreScanner.prepareSave(
            bundle, chartKey, scoreText, clear, combo)) { tr("请确认谱面并输入有效分数。") }
        val state = read()
        val profile = state.profiles.first { it.active }
        require(profile.id == profileId && profile.server == region) { tr("玩家档案已变更，请重新识别。") }
        val result = BackupScore(profileId = profile.id, chartKey = command.sheetKey, songId = command.songId,
            score = command.score, rank = ChunithmScoreRules.rank(command.score),
            achievedAt = Clock.System.now().toEpochMilliseconds(), clear = command.clear, fc = command.combo, fs = chain)
        write(state.copy(playRecords = state.playRecords + BackupPlayRecord(uuid(), result)))
    }

    @Throws(Exception::class)
    fun deleteRecord(id: String) {
        val state = read()
        write(state.copy(playRecords = state.playRecords.filterNot { it.id == id }))
    }

    @Throws(Exception::class)
    fun toggleFavorite(songId: String) {
        val state = read()
        val favorites = state.favoriteSongIds.toMutableSet()
        if (!favorites.add(songId)) favorites.remove(songId)
        write(state.copy(favoriteSongIds = favorites.toList()))
    }

    @Throws(Exception::class)
    fun saveCollection(id: String?, name: String) {
        require(name.isNotBlank()) { tr("请输入收藏夹名称") }
        val state = read()
        val now = Clock.System.now().toEpochMilliseconds()
        val old = state.collections.firstOrNull { it.id == id }
        val item = (old ?: BackupCollection(id = uuid(), sortIndex = state.collections.size, createdAt = now))
            .copy(name = name.trim(), updatedAt = now)
        write(state.copy(collections = if (old == null) state.collections + item else state.collections.map { if (it.id == id) item else it }))
    }

    @Throws(Exception::class)
    fun deleteCollection(id: String) {
        val state = read()
        write(state.copy(collections = state.collections.filterNot { it.id == id }, collectionItems = state.collectionItems.filterNot { it.collectionId == id }))
    }

    @Throws(Exception::class)
    fun toggleCollectionSong(collectionId: String, songId: String, type: String, difficulty: String) {
        val state = read()
        require(state.collections.any { it.id == collectionId })
        val exists = state.collectionItems.any { it.collectionId == collectionId && it.songId == songId && it.chartType == type && it.difficulty == difficulty }
        val now = Clock.System.now().toEpochMilliseconds()
        val items = if (exists) state.collectionItems.filterNot { it.collectionId == collectionId && it.songId == songId && it.chartType == type && it.difficulty == difficulty }
            else state.collectionItems + BackupCollectionItem(id = uuid(), collectionId = collectionId, songId = songId, chartType = type, difficulty = difficulty,
                position = state.collectionItems.count { it.collectionId == collectionId }, createdAt = now, updatedAt = now)
        write(state.copy(collectionItems = items))
    }

    @Throws(Exception::class)
    fun collectionItemsJson(bundle: CatalogBundle, id: String, sort: String, ascending: Boolean): String {
        val state = read()
        val items = state.collectionItems.filter { it.collectionId == id }.sortedBy { it.position }
        val byKey = items.associateBy { CollectionEntry(it.songId, it.chartType, it.difficulty).key }
        val collection = SongCollection(id, "", items.map { CollectionEntry(it.songId, it.chartType, it.difficulty) })
        val ordered = collectionCards(collection, bundle, CatalogSort.entries.firstOrNull { it.wireValue == sort } ?: CatalogSort.Default,
            ascending, server(state)).mapNotNull { byKey[it.entry.key] }
        return codec.encodeToString(ordered)
    }

    /** Apply the picker's selection in one write, preserving unrelated charts and collections. */
    @Throws(Exception::class)
    fun setChartCollections(songId: String, type: String, difficulty: String, selectedIds: List<String>) {
        val state = read()
        val selected = selectedIds.toSet()
        val now = Clock.System.now().toEpochMilliseconds()
        fun matches(item: BackupCollectionItem) = item.songId == songId &&
            item.chartType.equals(type, true) && item.difficulty.equals(difficulty, true)
        val items = state.collectionItems.filterNot { matches(it) && it.collectionId !in selected }.toMutableList()
        state.collections.filter { it.id in selected }.forEach { collection ->
            if (items.none { it.collectionId == collection.id && matches(it) }) {
                items += BackupCollectionItem(uuid(), collection.id, songId, type.lowercase(), difficulty.lowercase(),
                    items.count { it.collectionId == collection.id }, now, now)
            }
        }
        write(state.copy(collectionItems = items))
    }

    @Throws(Exception::class)
    fun collectionLink(id: String): String {
        val state = read()
        val collection = state.collections.first { it.id == id }
        return PortableCollectionCodec.encode(CollectionExport(collection.name, state.collectionItems.filter { it.collectionId == id }
            .map { CollectionEntry(it.songId, it.chartType, it.difficulty) }))
    }

    @Throws(Exception::class)
    fun importCollection(text: String): String {
        val value = PortableCollectionCodec.decode(text)
        val state = read()
        val now = Clock.System.now().toEpochMilliseconds()
        val id = uuid()
        write(state.copy(collections = state.collections + BackupCollection(id, value.name, state.collections.size, now, now),
            collectionItems = state.collectionItems + value.entries.mapIndexed { index, entry ->
                BackupCollectionItem(uuid(), id, entry.songId, entry.chartType, entry.difficulty, index, now, now)
            }))
        return value.name
    }

    /** The native client commits this snapshot only if personal data has not changed during preparation. */
    @Throws(Exception::class)
    suspend fun prepareArchiveImport(bundle: CatalogBundle, profileId: String, text: String): PreparedArchiveImport? =
        withContext(Dispatchers.Default) {
            val payload = try {
                ArchiveImportPolicy.decode(text)
            } catch (_: InvalidArchive) {
                return@withContext null
            }
            val state = readForImport(profileId)
            val plan = ArchiveImportPolicy.plan(payload, bundle, profileId, records(state), Clock.System.now().toEpochMilliseconds())
            val snapshot = if (plan.records.isEmpty()) null else BackupCodec.encode(
                state.copy(playRecords = state.playRecords + plan.records.map { it.toBackup() })
            )
            PreparedArchiveImport(snapshot, plan.result)
        }

    fun importDivingFish(bundle: CatalogBundle, profileId: String, payload: DivingFishPayload): ScoreImportResult {
        val state = readForImport(profileId)
        val plan = DivingFishImportPolicy.plan(payload, bundle, profileId, records(state), Clock.System.now().toEpochMilliseconds())
        write(state.copy(playRecords = state.playRecords + plan.records.map { it.toBackup() }))
        return plan.result
    }
    fun importLxns(bundle: CatalogBundle, profileId: String, payload: LxnsPayload): ScoreImportResult {
        val state = readForImport(profileId)
        val plan = LxnsImportPolicy.plan(payload, bundle, profileId, records(state), Clock.System.now().toEpochMilliseconds())
        write(state.copy(playRecords = state.playRecords + plan.records.map { it.toBackup() }))
        return plan.result
    }
    fun importOtogame(bundle: CatalogBundle, profileId: String, payload: OtogamePayload): ScoreImportResult {
        val state = readForImport(profileId)
        require(server(state) == ProfileServer.Jp) { tr("需要启用一个日服档案") }
        val plan = OtogameImportPolicy.plan(payload, bundle, profileId, records(state))
        write(state.copy(playRecords = state.playRecords + plan.records.map { it.toBackup() }))
        return plan.result
    }
    private fun readForImport(profileId: String): BackupSnapshot = read().also {
        if (it.profiles.firstOrNull { profile -> profile.active }?.id != profileId) throw DivingFishException("profile_changed")
    }

    private fun records(state: BackupSnapshot): List<ScoreRecord> {
        val profile = state.profiles.firstOrNull { it.active }?.id
        val history = state.playRecords.map { it.toRecord() }
        val best = state.scores.mapIndexed { index, score -> BackupPlayRecord("best:$index", score).toRecord() }
        return (history + best).filter { it.profileId == profile }
    }
    private fun profileVersion(bundle: CatalogBundle, state: BackupSnapshot) =
        bundle.profileVersion(state.profiles.firstOrNull { it.active }?.gameVersion)

    private fun server(state: BackupSnapshot) = ProfileServer.fromWire(state.profiles.firstOrNull { it.active }?.server)

    @Throws(Exception::class)
    fun bestEntries(bundle: CatalogBundle): List<BestTableEntry> = read().let { buildBestTableEntries(bundle, records(it), server(it), profileVersion(bundle, it)) }

    @Throws(Exception::class)
    suspend fun overPower(bundle: CatalogBundle): OverPowerReport? = withContext(Dispatchers.Default) {
        val state = read()
        val profile = state.profiles.firstOrNull { it.active } ?: return@withContext null
        OverPowerCalculator.calculate(bundle, records(state), profile.id, server(state))
    }

    /** Returns every candidate chart so native clients can apply filters before selecting slots. */
    @Throws(Exception::class)
    fun allBestTableEntries(bundle: CatalogBundle, version: String?, theoretical: Boolean): List<BestTableEntry> =
        read().let { buildBestTableEntries(bundle, records(it), server(it), version ?: profileVersion(bundle, it), theoretical) }

    @Throws(Exception::class)
    fun rating(bundle: CatalogBundle): PlayerRatingSummary = standardPlayerRating(bestEntries(bundle))

    @Throws(Exception::class)
    fun bestTable(bundle: CatalogBundle, version: String?): BestTableResponse = read().let { state ->
        buildBestTableResponse(bundle, records(state), server(state), bestTablePreferences(state).copy(selectedVersion = version), profileVersion(bundle, state))
    }

    @Throws(Exception::class)
    fun setBestTableCapacity(bestCount: Int, newCount: Int) {
        val state = read()
        val preferences = BestTablePreferences(bestCount, newCount).normalized()
        val values = listOf(
            BackupSetting(key = "android.chunithmd.best.best_count", kind = "int", integerValue = preferences.bestCount.toLong()),
            BackupSetting(key = "android.chunithmd.best.new_count", kind = "int", integerValue = preferences.newCount.toLong()),
        )
        val keys = values.map { it.key }.toSet()
        write(state.copy(settings = state.settings.filterNot { it.key in keys } + values))
    }

    @Throws(Exception::class)
    fun scoreQueryPreferences(): ScoreQueryPreferences = ScoreQuerySettingsBackup.from(read().settings)

    @Throws(Exception::class)
    fun setScoreQueryFilters(filters: ScoreQueryFilterSettings) =
        writeScoreQuerySetting(ScoreQuerySettingsBackup.filterSetting(filters))

    @Throws(Exception::class)
    fun setScoreQueryDimension(dimension: ScoreQueryDimension) =
        writeScoreQuerySetting(ScoreQuerySettingsBackup.dimensionSetting(dimension))

    private fun writeScoreQuerySetting(setting: BackupSetting) {
        val state = read()
        write(state.copy(settings = state.settings.filterNot { it.key == setting.key } + setting))
    }

    @Throws(Exception::class)
    fun constantTableSettings(): ConstantTableSettings = ConstantTableSettingsBackup.from(read().settings)

    @Throws(Exception::class)
    fun setConstantTableSettings(minConstant: Double, maxConstant: Double, includeScores: Boolean) {
        val current = constantTableSettings()
        writeConstantTableSettings(current.copy(
            minConstant = minConstant,
            maxConstant = maxConstant,
            includeScores = includeScores,
        ))
    }

    @Throws(Exception::class)
    fun setConstantTableWorldsEnd(worldsEnd: Boolean) {
        val current = constantTableSettings()
        writeConstantTableSettings(current.copy(worldsEnd = worldsEnd))
    }

    @Throws(Exception::class)
    fun setConstantTableFilters(
        categories: List<String>,
        versions: List<String>,
        playableOnly: Boolean,
        hideDeleted: Boolean,
        favoritesOnly: Boolean,
    ) {
        val current = constantTableSettings()
        writeConstantTableSettings(current.copy(
            filterCategories = categories,
            filterVersions = versions,
            filterPlayableOnly = playableOnly,
            filterHideDeleted = hideDeleted,
            filterFavoritesOnly = favoritesOnly,
        ))
    }

    private fun writeConstantTableSettings(settings: ConstantTableSettings) {
        val values = ConstantTableSettingsBackup.settingsOf(settings)
        val keys = values.map { it.key }.toSet()
        val state = read()
        write(state.copy(settings = state.settings.filterNot { it.key in keys } + values))
    }

    private fun bestTablePreferences(state: BackupSnapshot): BestTablePreferences {
        fun count(key: String, fallback: Int): Int = state.settings
            .firstOrNull { it.key == "android.chunithmd.best.$key" && it.kind == "int" }
            ?.integerValue?.toInt() ?: fallback
        return BestTablePreferences(
            count("best_count", BestTablePreferences.DEFAULT_BEST_COUNT),
            count("new_count", BestTablePreferences.DEFAULT_NEW_COUNT),
        ).normalized()
    }

    @Throws(Exception::class)
    fun constants(bundle: CatalogBundle): ConstantTableResponse = read().let { buildConstantTableResponse(bundle, records(it), server(it), it.favoriteSongIds.toSet()) }

    @Throws(Exception::class)
    fun weConstants(bundle: CatalogBundle): ConstantTableResponse = read().let { buildWeTableResponse(bundle, records(it), server(it), it.favoriteSongIds.toSet()) }

    @Throws(Exception::class)
    fun recommendations(bundle: CatalogBundle): RecommendationResponse = read().let { state ->
        val slots = bestTablePreferences(state)
        RecommendationCalculator.calculate(bundle, records(state), server(state), slots.bestCount, slots.newCount)
    }

    @Throws(Exception::class)
    fun scoreQuery(bundle: CatalogBundle, aliases: Map<String, List<String>>): ScoreQueryResponse = read().let {
        buildScoreQueryResponse(bundle.copy(aliases = mergeCommunityAliases(bundle.aliases, aliases)), records(it), server(it))
    }

    @Throws(Exception::class)
    fun plate(bundle: CatalogBundle, version: String?, kind: String): PlateProgressResponse = read().let {
        PlateProgressCalculator.calculate(bundle, records(it), server(it), version, PlateType.entries.firstOrNull { it -> it.name == kind } ?: PlateType.Spirit)
    }

    @Throws(Exception::class)
    fun plateProgressPreferences(): PlateProgressPreferences =
        PlateProgressSettingsBackup.from(read().settings, PlateProgressSettingsBackup.IOS_DEFAULT_DIFFICULTY)

    @Throws(Exception::class)
    fun setPlateProgressPreferences(preferences: PlateProgressPreferences) {
        val state = read()
        val settings = state.settings.filterNot(PlateProgressSettingsBackup::isPlateSetting)
        write(state.copy(settings = settings + PlateProgressSettingsBackup.settingsOf(preferences)))
    }

    @Throws(Exception::class)
    fun playHistory(): List<ScoreRecord> = playHistory(read())

    private fun playHistory(state: BackupSnapshot): List<ScoreRecord> {
        val profileId = state.profiles.firstOrNull { it.active }?.id
        return state.playRecords.filter { it.result.profileId == profileId }.map { it.toRecord() }
    }

    fun chartHistory(records: List<ScoreRecord>, songId: String, sheetId: String, sort: ScoreHistorySort): List<ScoreRecord> =
        records.filter { it.songId == songId && it.sheetKey == "$songId:$sheetId" }.sortForHistory(sort)

    fun bestHistorySummary(records: List<ScoreRecord>): BestScoreSummary? = records.bestScoreSummary()

    fun bestHistoryRecordId(records: List<ScoreRecord>): String? = records.bestScore()?.id

    fun ratingTable(constant: Double): List<RatingTableRow> = buildRatingTable(constant)
    fun randomSongs(songs: List<CatalogSong>, count: Int): List<CatalogSong> = RandomSongQuery.draw(songs, count)

    @Throws(Exception::class)
    fun danBestScores(): Map<String, ScoreRecord> = records(read()).bestRecordsBySheet()

    @Throws(Exception::class)
    fun chartProgress(): Map<String, ChartProgress> = chartProgressForRecords(records(read()))

    private fun chartProgressForRecords(records: List<ScoreRecord>): Map<String, ChartProgress> =
        records.groupBy { it.sheetKey }.mapValues { (_, sheetRecords) -> chartProgress(sheetRecords.bestScore()?.score) }

    private fun uuid(): String {
        val bytes = secureRandomBytes(16)
        bytes[6] = ((bytes[6].toInt() and 15) or 64).toByte()
        bytes[8] = ((bytes[8].toInt() and 63) or 128).toByte()
        val hex = bytes.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        return "${hex.take(8)}-${hex.substring(8,12)}-${hex.substring(12,16)}-${hex.substring(16,20)}-${hex.substring(20)}"
    }
}

data class PreparedArchiveImport(val encodedSnapshot: ByteArray?, val result: ScoreImportResult)
