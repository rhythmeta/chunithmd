package org.rhythmeta.chunithmd.wahlap

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Entry point for capturing the Wahlap OAuth callback through a local VPN.
 *
 * The flow is:
 * 1. [prepareIntent] — if it returns an intent, launch it so the user can
 *    grant the VPN permission, then call [start] once granted.
 * 2. [start] — starts the hook server (8284), the receipt server (9457)
 *    and [WahlapVpnService].
 * 3. Send the user [hookUrl] to open in WeChat. The hook server redirects
 *    to the URL produced by the auth-url supplier; after OAuth completes,
 *    the plain-HTTP callback to tgk-wcaime.wahlap.com is intercepted by
 *    the VPN and delivered to the capture callback on the main thread.
 * 4. [stop] — tears everything down.
 *
 * The VPN data plane is the author's wahlap_proxy Java stack (itself
 * derived from MaiproberPlus), copied into this package and adapted:
 * chunithm-only hook routes, the auth URL comes from the supplier passed
 * to [start] instead of a built-in client, and no Flutter/R dependencies.
 * Like the original, this app stays inside the VPN (the proxy replies
 * need the TUN for NAT rewriting); real outbound sockets use protect().
 */
object WahlapCapture {

    internal const val TAG = "WahlapCapture"

    internal const val HOOK_PORT = 8284
    internal const val RECEIPT_PORT = 9457
    internal const val HOOK_HOST = "chunithm.hook"

    private const val HOOKING_TIMEOUT_MS = 10L * 60L * 1000L

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isRunning = MutableStateFlow(false)

    /**
     * True while capture is active. Set as soon as [start] has dispatched
     * the VPN service (so [hookUrl] is immediately usable) and cleared on
     * [stop], on VPN revoke, or when the VPN fails to establish — in the
     * failure cases [start]'s error callback also fires.
     */
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    // Guarded by lock.
    private var desiredRunning = false
    private var hookServer: HookServer? = null
    private var receiptServer: HookRedirectServer? = null

    /** Incremented per start/stop so stale service teardowns are ignored. */
    private var generation = 0L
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

    /**
     * Starts the hook server, receipt server and the VPN service.
     * Idempotent: calling it again while running only replaces the
     * callbacks. [authUrlSupplier] is invoked on a server thread and may
     * block on network I/O; the other callbacks run on the main thread.
     */
    fun start(
        context: Context,
        authUrlSupplier: () -> String,
        onAuthCaptured: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val appContext = context.applicationContext
        synchronized(lock) {
            this.authUrlSupplier = authUrlSupplier
            this.onAuthCaptured = onAuthCaptured
            this.onError = onError
            if (desiredRunning && hookServer != null && receiptServer != null) {
                Log.i(TAG, "start() called while already running; callbacks replaced")
                return
            }
            try {
                startServersLocked()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start local servers", e)
                desiredRunning = false
                _isRunning.value = false
                stopServersLocked()
                clearHooking()
                notifyErrorLocked("本地服务器启动失败（端口 $HOOK_PORT/$RECEIPT_PORT 可能被占用）: ${e.message}")
                return
            }
            desiredRunning = true
            generation++
            try {
                val intent = Intent(appContext, WahlapVpnService::class.java)
                    .putExtra(WahlapVpnService.EXTRA_GENERATION, generation)
                appContext.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start VPN service", e)
                desiredRunning = false
                _isRunning.value = false
                stopServersLocked()
                clearHooking()
                notifyErrorLocked("VPN 服务启动失败: ${e.message}")
                return
            }
            // Optimistic: the service clears this again if establish() fails.
            _isRunning.value = true
            Log.i(TAG, "Capture starting")
        }
    }

    /** Stops the VPN, both local servers and clears the hooking state. */
    fun stop(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            desiredRunning = false
            generation++
            _isRunning.value = false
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
        Log.i(TAG, "Capture stopped")
    }

    /**
     * Link to hand to the user. While the VPN is up this uses the hijacked
     * [HOOK_HOST] domain because WeChat refuses 127.0.0.1 links; otherwise
     * it points straight at the local hook server.
     */
    fun hookUrl(): String =
        if (_isRunning.value) "http://$HOOK_HOST/1" else "http://127.0.0.1:$HOOK_PORT/1"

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
            if (desiredRunning && gen == generation) _isRunning.value = true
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
            _isRunning.value = false
            stopServersLocked()
            clearHooking()
            if (errorMessage != null && wasDesired) {
                notifyErrorLocked(errorMessage)
            }
            authUrlSupplier = null
            onAuthCaptured = null
            onError = null
        }
    }

    /** Atomically reserves the single in-flight auth attempt. */
    internal fun tryBeginHooking(): Boolean {
        synchronized(lock) {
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
        // Shape only, never the token values.
        val queryShape = url.substringAfter('?', "")
            .split('&').filter { it.isNotEmpty() }
            .joinToString(",") { part ->
                val key = part.substringBefore('=')
                "$key:${part.substringAfter('=', "").length}"
            }
        Log.i(TAG, "Auth callback captured path=${url.substringBefore('?').substringAfter("://", "")} query=[$queryShape]")
        if (callback != null) {
            mainHandler.post {
                try {
                    callback(url)
                } catch (e: Exception) {
                    Log.e(TAG, "onAuthCaptured callback threw", e)
                }
            }
        }
    }

    internal fun notifyError(message: String) {
        synchronized(lock) { notifyErrorLocked(message) }
    }

    private fun notifyErrorLocked(message: String) {
        val callback = onError ?: return
        mainHandler.post {
            try {
                callback(message)
            } catch (e: Exception) {
                Log.e(TAG, "onError callback threw", e)
            }
        }
    }

    private fun startServersLocked() {
        if (hookServer == null) {
            hookServer = HookServer()
            hookServer?.start()
        }
        if (receiptServer == null) {
            receiptServer = HookRedirectServer()
            receiptServer?.start()
        }
    }

    private fun stopServersLocked() {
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
