package org.rhythmeta.chunithmd.shared.importing

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.rhythmeta.chunithmd.shared.ProfileServer
import org.rhythmeta.chunithmd.shared.localization.tr

data class WahlapImportState(
    val profileId: String? = null,
    val eligible: Boolean = false,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val page: Int = 0,
    val totalPages: Int = WahlapImportPolicy.PAGE_NAMES.size,
    val result: ScoreImportResult? = null,
    val error: String? = null,
)

/** The captured authorization URL stays in memory and is cleared when the active profile changes. */
class WahlapImportController(
    private val client: WahlapClient,
    private val scope: CoroutineScope,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val apply: suspend (String, WahlapPayload) -> ScoreImportResult,
) {
    private val mutableState = MutableStateFlow(WahlapImportState())
    val state = mutableState.asStateFlow()
    private var authUrl: String? = null
    private var operation: Job? = null
    @kotlin.concurrent.Volatile private var generation = 0

    fun selectProfile(id: String?, server: ProfileServer?) {
        val eligible = id != null && WahlapImportPolicy.isEligible(server)
        if (id == state.value.profileId && eligible == state.value.eligible) return
        cancel()
        mutableState.value = WahlapImportState(profileId = id, eligible = eligible)
    }

    fun captureAuthUrl(profileId: String, url: String) {
        val captured = url.trim()
        if (profileId != state.value.profileId || !state.value.eligible || state.value.busy ||
            !WahlapClient.isAuthUrl(captured)) return
        authUrl = captured
        mutableState.update { it.copy(connected = true, error = null) }
    }

    fun disconnect() {
        cancel()
        mutableState.update { it.copy(page = 0, error = null, result = null) }
    }

    fun cancel() {
        generation++
        operation?.cancel()
        operation = null
        authUrl = null
        mutableState.update { it.copy(busy = false, connected = false) }
    }

    /** Authorization link for the local hook server; errors propagate to the caller. */
    suspend fun authorizationUrl(): String = client.authUrl()

    fun importScores() {
        val snapshot = state.value
        val id = snapshot.profileId ?: return
        val captured = authUrl ?: return
        if (snapshot.busy || !snapshot.eligible) return
        val current = ++generation
        mutableState.update { it.copy(busy = true, page = 0, result = null, error = null) }
        operation = scope.launch {
            try {
                // HTML decoding and import planning are CPU-heavy; keep
                // them off the caller's (main) dispatcher or the UI
                // freezes on the last pages.
                val result = withContext(worker) {
                    val payload = client.scores(captured) { page, total ->
                        if (current == generation) mutableState.update { it.copy(page = page, totalPages = total) }
                    }
                    currentCoroutineContext().ensureActive()
                    apply(id, payload)
                }
                currentCoroutineContext().ensureActive()
                if (current == generation) mutableState.update { it.copy(result = result) }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (current == generation) {
                    val code = (error as? WahlapException)?.code ?: (error as? DivingFishException)?.code
                    mutableState.update { it.copy(error = wahlapErrorMessage(code)) }
                }
            } finally {
                if (current == generation) {
                    authUrl = null
                    operation = null
                    mutableState.update { it.copy(busy = false, connected = false) }
                }
            }
        }
    }
}

private fun wahlapErrorMessage(code: String?) = when (code) {
    "unauthorized" -> tr("NET 登录已失效，请重新授权。")
    "invalid_auth_url" -> tr("授权链接不正确，请重新获取授权链接。")
    "invalid_response" -> tr("NET 返回的数据格式不正确，请稍后重试。")
    "catalog_empty" -> tr("请先下载静态歌曲数据。")
    "profile_changed" -> tr("当前档案已更改，请重新导入。")
    "profile_ineligible" -> tr("需要启用一个国服档案。")
    "http_error" -> tr("连接 NET 服务器失败，请检查网络后重试。")
    else -> tr("NET 导入失败，请检查网络后重试。")
}
