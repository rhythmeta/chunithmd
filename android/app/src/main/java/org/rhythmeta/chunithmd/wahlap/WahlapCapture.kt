package org.rhythmeta.chunithmd.wahlap

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import org.rhythmeta.chunithmd.shared.importing.WahlapImportState
import org.rhythmeta.chunithmd.shared.localization.tr
import kotlinx.coroutines.flow.asStateFlow

/** Owns one user-initiated NET session, including WebView result delivery. */
object WahlapCapture {

    internal const val TAG = "WahlapCapture"

    private const val HOOKING_TIMEOUT_MS = 10L * 60L * 1000L

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    enum class Phase { Off, Starting, VpnActive }
    private val current = MutableStateFlow(Phase.Off)
    val phase = current.asStateFlow()
    private var lifetime: Job? = null

    // Guarded by lock.
    private var desiredRunning = false
    private var hookServer: HookServer? = null
    private var receiptServer: HookRedirectServer? = null

    /** Incremented per start/stop so stale service teardowns are ignored. */
    @Volatile private var generation = 0L
    private var authUrlSupplier: (() -> String)? = null
    private var onAuthCaptured: ((String) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null

    /** Epoch millis when the current auth attempt was reserved; 0 = idle. */
    @Volatile
    private var hookingSinceMs: Long = 0L

    init {
        CaptureEvents.setListener(object : CaptureEvents.Listener {
            override fun isDesiredRunning(): Boolean = this@WahlapCapture.isDesiredRunning()
            override fun tryBeginHooking(): Boolean = this@WahlapCapture.tryBeginHooking()
            override fun clearHooking() = this@WahlapCapture.clearHooking()
            override fun supplyAuthUrl(): String =
                currentAuthUrlSupplier()?.invoke()
                    ?: throw IllegalStateException("WahlapCapture not started")
            override fun onError(message: String) = notifyError(message)
            override fun onVpnEstablished(generation: Long) =
                this@WahlapCapture.onVpnEstablished(generation)
            override fun onVpnStopped(generation: Long, errorMessage: String?) =
                this@WahlapCapture.onVpnStopped(generation, errorMessage)
        })
        InterceptHandler.setListener { url -> onAuthUrlCaptured(url) }
    }

    /**
     * Returns the system VPN-consent intent if permission has not been
     * granted yet, or null when [start] may be called directly.
     */
    fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

    /** Called on main. The URL supplier is the only callback that runs on a worker. */
    fun start(
        context: Context,
        state: StateFlow<WahlapImportState>,
        authUrlSupplier: () -> String,
        onAuthCaptured: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (desiredRunning) return
            generation++
            this.authUrlSupplier = authUrlSupplier
            this.onAuthCaptured = onAuthCaptured
            this.onError = onError
            val progress = NetProgressPage(state)
            current.value = Phase.Starting
            try {
                startServersLocked(progress)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start local servers", e)
                desiredRunning = false
                current.value = Phase.Off
                stopServersLocked()
                clearHooking()
                notifyErrorLocked(tr("无法启动本地服务，请重试。"))
                return
            }
            desiredRunning = true
            try {
                val intent = Intent(appContext, WahlapVpnService::class.java)
                    .putExtra(WahlapVpnService.EXTRA_GENERATION, generation)
                appContext.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start VPN service", e)
                desiredRunning = false
                current.value = Phase.Off
                stopServersLocked()
                clearHooking()
                notifyErrorLocked(tr("无法启动本地服务，请重试。"))
                return
            }
            val session = generation
            lifetime = CoroutineScope(Dispatchers.Main).launch {
                val finished = withTimeoutOrNull(HOOKING_TIMEOUT_MS) {
                    state.first { !it.busy && (it.result != null || it.error != null) }
                    progress.awaitDelivery()
                    // Allow the final chunk to reach the browser before releasing the network.
                    delay(500)
                    true
                }
                if (session != generation) return@launch
                if (finished == null) onError(tr("导入超时，请重新启动服务。"))
                else stop(appContext)
            }
        }
    }

    /** Stops the VPN, both local servers and clears the hooking state. */
    fun stop(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            desiredRunning = false
            generation++
            current.value = Phase.Off
            stopServersLocked()
            clearHooking()
            authUrlSupplier = null
            onAuthCaptured = null
            onError = null
        }
        if (WahlapVpnService.isAlive()) {
            val disconnect = Intent(appContext, WahlapVpnService::class.java)
                .setAction(WahlapVpnService.ACTION_DISCONNECT)
            try {
                appContext.startService(disconnect)
            } catch (e: Exception) {
                // Background-start restrictions: fall back to stopService,
                // which destroys the service and closes the TUN interface.
                Log.w(TAG, "Disconnect intent rejected, using stopService", e)
                appContext.stopService(Intent(appContext, WahlapVpnService::class.java))
            }
        }
    }

    /**
     * Clears the "auth attempt in progress" state so the hook link can be
     * opened again. Cleared automatically when an auth URL is captured, on
     * [stop], and after a 10-minute timeout; call this manually when the
     * user wants to retry an abandoned attempt.
     */
    fun clearHooking() {
        hookingSinceMs = 0L
    }

    // ---- internal coordination with the VPN service / servers ----

    internal fun isDesiredRunning(): Boolean = synchronized(lock) { desiredRunning }

    internal fun onVpnEstablished(gen: Long) {
        synchronized(lock) {
            if (desiredRunning && gen == generation) current.value = Phase.VpnActive
        }
    }

    /**
     * The VPN went away without [stop] being called first (revoked by the
     * system, establish failure, fatal loop error). Stops the local
     * servers and reports [errorMessage] if capture was still wanted.
     */
    internal fun onVpnStopped(gen: Long, errorMessage: String?) {
        synchronized(lock) {
            if (gen != generation) return
            val wasDesired = desiredRunning
            desiredRunning = false
            current.value = Phase.Off
            stopServersLocked()
            clearHooking()
            if (wasDesired) {
                notifyErrorLocked(errorMessage ?: tr("无法启动本地服务，请重试。"))
            }
            authUrlSupplier = null
            onAuthCaptured = null
            onError = null
        }
    }

    /** Atomically reserves the single in-flight auth attempt. */
    internal fun tryBeginHooking(): Boolean {
        synchronized(lock) {
            if (current.value != Phase.VpnActive) return false
            val since = hookingSinceMs
            val now = System.currentTimeMillis()
            if (since != 0L && now - since <= HOOKING_TIMEOUT_MS) return false
            hookingSinceMs = now
            return true
        }
    }

    internal fun currentAuthUrlSupplier(): (() -> String)? =
        synchronized(lock) { authUrlSupplier }

    /** Called from the TCP proxy thread; never log the URL (it has a token). */
    internal fun onAuthUrlCaptured(url: String) {
        clearHooking()
        val callback = synchronized(lock) { onAuthCaptured }
        if (callback != null) {
            mainHandler.post {
                try {
                    if (synchronized(lock) { desiredRunning && callback === onAuthCaptured }) callback(url)
                } catch (e: Exception) {
                    notifyError(tr("NET 导入失败，请检查网络后重试。"))
                }
            }
        }
    }

    internal fun notifyError(message: String) {
        synchronized(lock) { notifyErrorLocked(message) }
    }

    private fun notifyErrorLocked(message: String) {
        val callback = onError ?: return
        val session = generation
        mainHandler.post {
            if (generation != session) return@post
            try {
                callback(message)
            } catch (e: Exception) {
                Log.e(TAG, "onError callback threw", e)
            }
        }
    }

    private fun startServersLocked(progress: NetProgressPage) {
        if (hookServer == null) {
            hookServer = HookServer()
            hookServer?.start()
        }
        if (receiptServer == null) {
            receiptServer = HookRedirectServer(progress)
            receiptServer?.start()
        }
    }

    private fun stopServersLocked() {
        lifetime?.cancel()
        lifetime = null
        try {
            hookServer?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Hook server stop failed", e)
        }
        hookServer = null
        try {
            receiptServer?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Receipt server stop failed", e)
        }
        receiptServer = null
    }
}
