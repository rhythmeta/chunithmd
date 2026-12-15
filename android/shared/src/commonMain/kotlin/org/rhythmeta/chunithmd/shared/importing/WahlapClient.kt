package org.rhythmeta.chunithmd.shared.importing

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.*
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive


/**
 * In-app diagnostic trail for the Wahlap flow, shown on the import screen
 * when something fails (the exported logcat window is too short to be
 * useful). Never records token/code values, only shapes: host, path,
 * query parameter names with value lengths, cookie names, statuses.
 */
object WahlapDiagnostics {
    private val lines = mutableListOf<String>()
    fun clear() { lines.clear() }
    fun log(line: String) {
        lines += line
        if (lines.size > 200) lines.removeAt(0)
        println("WahlapDiag $line")
    }
    fun snapshot(): String = lines.joinToString("\n")
    /** host + path + query keys:lengths, safe to display. */
    fun shape(url: String): String {
        val noQuery = url.substringBefore('?')
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return noQuery
        val keys = query.split('&').filter { it.isNotEmpty() }.joinToString(",") { part ->
            "${part.substringBefore('=')}:${part.substringAfter('=', "").length}"
        }
        return "$noQuery?[$keys]"
    }
}

/**
 * Wahlap CN session client. The OAuth callback captured by the local hook/proxy
 * is exchanged for session cookies, then the six difficulty pages are fetched
 * as HTML. Redirects and cookies are handled manually: the authorization link
 * must downgrade its redirect_uri to plain HTTP so the callback can be
 * captured, and intermediate Set-Cookie headers build the session.
 * The callback URL and cookies stay in memory only.
 */
class WahlapClient(private val client: HttpClient = HttpClient {
    followRedirects = false
    install(HttpTimeout) { requestTimeoutMillis = 30_000 }
}) {
    // domain -> (name -> value); a leading dot marks a parent-domain cookie.
    private val cookies = mutableMapOf<String, MutableMap<String, String>>()

    /** Final WeChat authorization URL, with the callback downgraded to HTTP for capture. */
    suspend fun authUrl(): String {
        WahlapDiagnostics.clear()
        WahlapDiagnostics.log("authUrl: fetching authorize")
        cookies.clear()
        val (url, _) = getFollowing(AUTHORIZE_URL)
        WahlapDiagnostics.log("authUrl: final ${WahlapDiagnostics.shape(url)} cookies=${cookieNames()}")
        return url.replaceFirst("redirect_uri=https", "redirect_uri=http")
            .replaceFirst("redirect_uri=https%3A", "redirect_uri=http%3A")
    }

    suspend fun scores(authUrl: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): WahlapPayload {
        WahlapDiagnostics.log("scores: start ${WahlapDiagnostics.shape(authUrl)} cookies=${cookieNames()}")
        if (!isAuthUrl(authUrl)) {
            WahlapDiagnostics.log("scores: invalid auth url")
            throw WahlapException("invalid_auth_url")
        }
        // Do NOT clear cookies here: the tgk session cookies collected
        // during authUrl() must accompany the callback exchange, or the
        // server answers 404 (the original client never clears them).
        // The captured callback is plain HTTP by design; the session exchange
        // itself must go over HTTPS or the hook would capture it again.
        // Retry the exchange a few times: right after the capture VPN stops,
        // the system resolver may still cache the fake DNS answers (TTL 10s)
        // and the first connects can fail until they expire.
        var landing: String? = null
        var lastError: WahlapException? = null
        for (attempt in 0..2) {
            try {
                landing = getFollowing(authUrl.replaceFirst("http://", "https://")).second
                break
            } catch (error: WahlapException) {
                lastError = error
                WahlapDiagnostics.log("scores: exchange attempt ${attempt + 1} failed code=${error.code}")
                if (error.code != "http_error" || attempt == 2) throw error
                kotlinx.coroutines.delay(4_000)
            }
        }
        val landingBody = landing ?: throw (lastError ?: WahlapException("http_error"))
        WahlapDiagnostics.log("scores: landing bodyLen=${landingBody.length} cookies=${cookieNames()}")
        assertNotErrorPage(landingBody)
        val token = cookieValue("_t")?.takeIf(String::isNotBlank)
        WahlapDiagnostics.log("scores: _t present=${token != null}")
        if (token == null) throw WahlapException("unauthorized")
        val pages = mutableMapOf<String, String>()
        for ((index, page) in PAGES.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (page.sendPath != null) {
                postForm(BASE_URL + page.sendPath, mapOf("genre" to "99", "token" to token))
            }
            val (_, body) = getFollowing(BASE_URL + page.path)
            assertNotErrorPage(body)
            pages[page.name] = body
            onProgress(index + 1, PAGES.size)
        }
        return WahlapImportPolicy.decode(pages)
    }

    private data class Page(val name: String, val sendPath: String?, val path: String)
    private data class Response(val status: Int, val body: String, val location: String?)

    /** Follows redirects manually, collecting cookies on every hop. Returns final URL and body. */
    private suspend fun getFollowing(start: String): Pair<String, String> {
        var url = start
        repeat(MAX_REDIRECTS + 1) { hop ->
            currentCoroutineContext().ensureActive()
            val response = request(HttpMethod.Get, url)
            val location = response.location
            if (response.status in REDIRECT_STATUSES && location != null) {
                if (hop == MAX_REDIRECTS) {
                    WahlapDiagnostics.log("redirect: too many hops")
                    throw WahlapException("http_error")
                }
                url = resolve(url, location)
                WahlapDiagnostics.log("redirect -> ${WahlapDiagnostics.shape(url)}")
                if (!isAllowedHost(url)) {
                    WahlapDiagnostics.log("redirect: host not allowed")
                    throw WahlapException("http_error")
                }
                return@repeat
            }
            when (response.status) {
                in 200..299 -> return url to response.body
                401, 403 -> {
                    WahlapDiagnostics.log("get: unauthorized status=${response.status} bodyLen=${response.body.length}")
                    throw WahlapException("unauthorized")
                }
                else -> {
                    WahlapDiagnostics.log("get: http_error status=${response.status} bodyLen=${response.body.length} bodyHead=${response.body.take(120).replace(Regex("\\s+"), " ")}")
                    throw WahlapException("http_error")
                }
            }
        }
        throw WahlapException("http_error")
    }

    private suspend fun postForm(url: String, form: Map<String, String>) {
        currentCoroutineContext().ensureActive()
        val response = request(HttpMethod.Post, url, form)
        when (response.status) {
            // The genre selection answers with a redirect to the list page,
            // which is fetched explicitly afterwards.
            in 200..399 -> Unit
            401, 403 -> throw WahlapException("unauthorized")
            else -> throw WahlapException("http_error")
        }
    }

    private suspend fun request(method: HttpMethod, url: String, form: Map<String, String>? = null): Response {
        val response = try {
            client.request(url) {
                this.method = method
                expectSuccess = false
                header(HttpHeaders.UserAgent, USER_AGENT)
                header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
                if (form == null) {
                    header(HttpHeaders.Accept,
                        "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                    header("Upgrade-Insecure-Requests", "1")
                    header("Sec-Fetch-Site", "none")
                    header("Sec-Fetch-Mode", "navigate")
                    header("Sec-Fetch-User", "?1")
                    header("Sec-Fetch-Dest", "document")
                }
                cookieHeader(url)?.let { header(HttpHeaders.Cookie, it) }
                if (form != null) {
                    setBody(FormDataContent(Parameters.build {
                        form.forEach { (key, value) -> append(key, value) }
                    }))
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            var cause: Throwable? = error
            val chain = mutableListOf<String>()
            while (cause != null && chain.size < 4) {
                // Exception messages can embed the full URL with the code.
                val message = cause.message
                    ?.replace(Regex("https?://\\S+"), "<url>")
                    ?.replace(Regex("\\[url=[^]]*]"), "")
                chain += "${cause::class.simpleName}: $message"
                cause = cause.cause
            }
            WahlapDiagnostics.log("${method.value} ${WahlapDiagnostics.shape(url)} FAILED ${chain.joinToString(" <- ")}")
            throw WahlapException("http_error")
        }
        WahlapDiagnostics.log("${method.value} ${WahlapDiagnostics.shape(url)} -> ${response.status.value} setCookie=${response.headers.getAll(HttpHeaders.SetCookie).orEmpty().map { it.substringBefore('=') }}")
        storeCookies(url, response.headers.getAll(HttpHeaders.SetCookie).orEmpty())
        val body = try {
            response.bodyAsText()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw WahlapException("http_error")
        }
        return Response(response.status.value, body, response.headers[HttpHeaders.Location])
    }

    private fun cookieHeader(url: String): String? {
        val host = hostOf(url) ?: return null
        val jar = mutableMapOf<String, String>()
        if (host == "wahlap.com" || host.endsWith(".wahlap.com")) {
            jar += cookies[".wahlap.com"].orEmpty()
            jar += cookies["wahlap.com"].orEmpty()
        }
        jar += cookies[host].orEmpty()
        if (jar.isEmpty()) return null
        return jar.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    }

    private fun storeCookies(url: String, headers: List<String>) {
        val host = hostOf(url) ?: return
        for (header in headers) {
            val parts = header.split(';')
            val pair = parts.firstOrNull()?.trim().orEmpty()
            val separator = pair.indexOf('=')
            if (separator <= 0) continue
            val name = pair.substring(0, separator).trim()
            val value = pair.substring(separator + 1).trim()
            if (name.isEmpty()) continue
            val domain = parts.drop(1).firstNotNullOfOrNull { attribute ->
                val trimmed = attribute.trim()
                if (trimmed.startsWith("domain=", true)) trimmed.substring(7).trim().lowercase() else null
            }?.takeIf(String::isNotEmpty) ?: host
            // A response may only set cookies for its own host or a parent domain.
            val bare = domain.removePrefix(".")
            if (host != bare && !host.endsWith(".$bare")) continue
            val jar = cookies.getOrPut(domain) { mutableMapOf() }
            if (value.isEmpty()) jar.remove(name) else jar[name] = value
        }
    }

    private fun cookieNames(): String =
        cookies.entries.joinToString(",") { (domain, jar) -> "$domain=${jar.keys}" }

    private fun cookieValue(name: String): String? {
        for (domain in listOf("chunithm.wahlap.com", ".wahlap.com", "wahlap.com")) {
            cookies[domain]?.get(name)?.let { return it }
        }
        return cookies.entries
            .filter { (domain, _) -> domain.endsWith(".wahlap.com") }
            .firstNotNullOfOrNull { (_, jar) -> jar[name] }
    }

    private fun assertNotErrorPage(body: String) {
        // Expired or mismatched sessions answer 200 with an error-code page.
        if (errorPage.containsMatchIn(body)) throw WahlapException("unauthorized")
    }

    private fun resolve(base: String, location: String): String = when {
        location.startsWith("http://", true) || location.startsWith("https://", true) -> location
        location.startsWith("//") -> base.substringBefore(':') + ":" + location
        location.startsWith("/") -> originOf(base) + location
        location.startsWith("?") -> base.substringBefore('?') + location
        else -> {
            val path = runCatching { Url(base).encodedPath }.getOrDefault("/")
            originOf(base) + path.substringBeforeLast('/', "") + "/" + location
        }
    }

    private fun originOf(url: String): String {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return url
        val port = parsed.specifiedPort.takeIf { it > 0 }?.let { ":$it" }.orEmpty()
        return "${parsed.protocol.name}://${parsed.host}$port"
    }

    private fun isAllowedHost(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host == "wahlap.com" || host.endsWith(".wahlap.com") || host == "open.weixin.qq.com"
    }

    private fun hostOf(url: String): String? =
        runCatching { Url(url).host.lowercase() }.getOrNull()?.takeIf(String::isNotEmpty)

    companion object {
        const val AUTHORIZE_URL = "https://tgk-wcaime.wahlap.com/wc_auth/oauth/authorize/chunithm"
        const val BASE_URL = "https://chunithm.wahlap.com/mobile/"
        /** Local hook short link for CHUNITHM authorization (hook server port 8284). */
        const val HOOK_URL = "http://127.0.0.1:8284/1"

        private const val MAX_REDIRECTS = 10
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        private val errorPage = Regex("""错误码[:：]\s*[0-9]+""")
        // WeChat for Windows in-app browser; the Wahlap pages expect this client.
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 6.1; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/81.0.4044.138 Safari/537.36 NetType/WIFI MicroMessenger/7.0.20.1781" +
                "(0x6700143B) WindowsWechat(0x6307001e)"
        private val PAGES = listOf(
            Page("basic", "record/musicGenre/sendBasic", "record/musicGenre/basic"),
            Page("advanced", "record/musicGenre/sendAdvanced", "record/musicGenre/advanced"),
            Page("expert", "record/musicGenre/sendExpert", "record/musicGenre/expert"),
            Page("master", "record/musicGenre/sendMaster", "record/musicGenre/master"),
            Page("ultima", "record/musicGenre/sendUltima", "record/musicGenre/ultima"),
            Page("worldsEnd", null, "record/worldsEndList/"),
        )

        /** A captured CHUNITHM OAuth callback on the Wahlap auth host. */
        fun isAuthUrl(value: String): Boolean {
            val trimmed = value.trim()
            if (trimmed.isEmpty() || trimmed.length > 16_384 || trimmed.any(Char::isWhitespace)) return false
            val url = runCatching { Url(trimmed) }.getOrNull() ?: return false
            if (url.protocol != URLProtocol.HTTP && url.protocol != URLProtocol.HTTPS) return false
            if (!url.host.equals("tgk-wcaime.wahlap.com", true)) return false
            val path = url.encodedPath
            return path == "/wc_auth/oauth/callback/chunithm" ||
                path.startsWith("/wc_auth/oauth/callback/chunithm/")
        }
    }
}
