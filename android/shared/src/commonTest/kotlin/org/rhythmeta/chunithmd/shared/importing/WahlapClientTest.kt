package org.rhythmeta.chunithmd.shared.importing

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.rhythmeta.chunithmd.shared.ProfileServer
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class WahlapClientTest {
    private val authUrl = "http://tgk-wcaime.wahlap.com/wc_auth/oauth/callback/chunithm?code=test-code"

    private fun TestScope.http(handler: MockRequestHandler) = HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler(handler)
    })) { followRedirects = false }

    private class Recorder {
        val calls = mutableListOf<String>()
        val cookies = mutableMapOf<String, String?>()
        val bodies = mutableListOf<String>()
        val protocols = mutableListOf<String>()
    }

    /** Callback -> home (sets _t) -> genre selection POSTs -> difficulty pages. */
    private fun scoresHandler(
        recorder: Recorder,
        overrides: Map<String, Pair<Int, String>> = emptyMap(),
    ): MockRequestHandler = { request ->
        val path = request.url.encodedPath
        val call = "${request.method.value} ${request.url.host}$path"
        recorder.calls += call
        recorder.cookies[call] = request.headers[HttpHeaders.Cookie]
        recorder.protocols += request.url.protocol.name
        (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
            ?.let { recorder.bodies += it }
        var status = HttpStatusCode.OK
        var body = "<html>ok</html>"
        var headers = headersOf()
        when {
            path == "/wc_auth/oauth/callback/chunithm" -> {
                status = HttpStatusCode.Found
                headers = headersOf(
                    HttpHeaders.Location to listOf("https://chunithm.wahlap.com/mobile/home/"),
                    HttpHeaders.SetCookie to listOf("session=abc; Domain=.wahlap.com; Path=/"))
            }
            path == "/mobile/home/" ->
                headers = headersOf(HttpHeaders.SetCookie, "_t=token123; Domain=.wahlap.com; Path=/")
            request.method == HttpMethod.Post -> {
                status = HttpStatusCode.Found
                headers = headersOf(HttpHeaders.Location, "/mobile/record/musicGenre/basic")
            }
            path == "/mobile/record/worldsEndList/" ->
                body = wahlapBox("Song", "900,000", "clear", worldsEnd = true)
            path.startsWith("/mobile/record/musicGenre/") ->
                body = wahlapBox("Song", "1,000,000", "clear", "alljustice")
            else -> status = HttpStatusCode.NotFound
        }
        overrides[path]?.let { (code, text) ->
            status = HttpStatusCode.fromValue(code)
            body = text
        }
        respond(body, status, headers)
    }

    @Test fun authUrlFollowsRedirectsAndDowngradesCallbackToHttp() = runTest {
        for (redirectUri in listOf(
            "https://tgk-wcaime.wahlap.com/wc_auth/oauth/callback/chunithm",
            "https%3A%2F%2Ftgk-wcaime.wahlap.com%2Fwc_auth%2Foauth%2Fcallback%2Fchunithm",
        )) {
            var weixinCookie: String? = "unset"
            http { request ->
                when (request.url.host) {
                    "tgk-wcaime.wahlap.com" -> {
                        assertEquals("/wc_auth/oauth/authorize/chunithm", request.url.encodedPath)
                        respond("", HttpStatusCode.Found, headersOf(
                            HttpHeaders.Location to listOf(
                                "https://open.weixin.qq.com/connect/oauth2/authorize?appid=test" +
                                    "&redirect_uri=$redirectUri&response_type=code"),
                            HttpHeaders.SetCookie to listOf("auth=1; Domain=.wahlap.com; Path=/")))
                    }
                    "open.weixin.qq.com" -> {
                        weixinCookie = request.headers[HttpHeaders.Cookie]
                        respond("<html>wechat</html>")
                    }
                    else -> error("Unexpected host ${request.url.host}")
                }
            }.use { http ->
                val url = WahlapClient(http).authUrl()
                assertTrue(url.startsWith("https://open.weixin.qq.com/connect/oauth2/authorize?"), url)
                assertTrue("redirect_uri=http" in url, url)
                assertFalse("redirect_uri=https" in url, url)
                // Wahlap cookies never leak to the WeChat host.
                assertNull(weixinCookie)
            }
        }
    }

    @Test fun scoresExchangeCallbackAndFetchSixPagesWithTokenAndCookies() = runTest {
        val recorder = Recorder()
        val progress = mutableListOf<Pair<Int, Int>>()
        http(scoresHandler(recorder)).use { http ->
            val payload = WahlapClient(http).scores(authUrl) { page, total -> progress += page to total }
            assertEquals(6, payload.fetched)
            assertEquals(listOf(0, 1, 2, 3, 4, 5), payload.scores.map { it.difficulty })
            assertEquals((1..6).map { it to 6 }, progress)
        }
        assertEquals(listOf(
            "GET tgk-wcaime.wahlap.com/wc_auth/oauth/callback/chunithm",
            "GET chunithm.wahlap.com/mobile/home/",
            "POST chunithm.wahlap.com/mobile/record/musicGenre/sendBasic",
            "GET chunithm.wahlap.com/mobile/record/musicGenre/basic",
            "POST chunithm.wahlap.com/mobile/record/musicGenre/sendAdvanced",
            "GET chunithm.wahlap.com/mobile/record/musicGenre/advanced",
            "POST chunithm.wahlap.com/mobile/record/musicGenre/sendExpert",
            "GET chunithm.wahlap.com/mobile/record/musicGenre/expert",
            "POST chunithm.wahlap.com/mobile/record/musicGenre/sendMaster",
            "GET chunithm.wahlap.com/mobile/record/musicGenre/master",
            "POST chunithm.wahlap.com/mobile/record/musicGenre/sendUltima",
            "GET chunithm.wahlap.com/mobile/record/musicGenre/ultima",
            "GET chunithm.wahlap.com/mobile/record/worldsEndList/",
        ), recorder.calls)
        // The captured plain-HTTP callback is exchanged over HTTPS.
        assertTrue(recorder.protocols.all { it == "https" })
        assertEquals(List(5) { "genre=99&token=token123" }, recorder.bodies)
        val postCookie = recorder.cookies["POST chunithm.wahlap.com/mobile/record/musicGenre/sendBasic"]
        assertNotNull(postCookie)
        assertTrue("session=abc" in postCookie, postCookie)
        assertTrue("_t=token123" in postCookie, postCookie)
    }

    @Test fun invalidAuthUrlsNeverReachTheNetwork() = runTest {
        assertTrue(WahlapClient.isAuthUrl(authUrl))
        http { error("No request for invalid auth url") }.use { http ->
            for (value in listOf(
                "",
                "not a url",
                "http://tgk-wcaime.wahlap.com/wc_auth/oauth/callback/maimai-dx?code=test",
                "http://chunithm.wahlap.com/wc_auth/oauth/callback/chunithm?code=test",
                "http://tgk-wcaime.wahlap.com/wc_auth/oauth/callback/chunithmXYZ?code=test",
                "ftp://tgk-wcaime.wahlap.com/wc_auth/oauth/callback/chunithm?code=test",
            )) {
                assertFalse(WahlapClient.isAuthUrl(value), value)
                assertEquals("invalid_auth_url",
                    assertFailsWith<WahlapException> { WahlapClient(http).scores(value) }.code)
            }
        }
    }

    @Test fun errorPagesAndHttpStatusesMapToImportErrors() = runTest {
        val errorPage = "<html><body>错误码：200002 连接时间已过期</body></html>"
        val cases = listOf(
            mapOf("/mobile/home/" to (200 to errorPage)) to "unauthorized",
            mapOf("/mobile/record/musicGenre/master" to (200 to errorPage)) to "unauthorized",
            mapOf("/wc_auth/oauth/callback/chunithm" to (401 to "")) to "unauthorized",
            mapOf("/mobile/record/musicGenre/basic" to (403 to "")) to "unauthorized",
            mapOf("/mobile/record/musicGenre/basic" to (500 to "")) to "http_error",
            mapOf("/mobile/record/musicGenre/basic" to (200 to "<html>maintenance</html>")) to "invalid_response",
        )
        for ((overrides, code) in cases) {
            val recorder = Recorder()
            http(scoresHandler(recorder, overrides)).use { http ->
                assertEquals(code,
                    assertFailsWith<WahlapException> { WahlapClient(http).scores(authUrl) }.code,
                    overrides.toString())
            }
        }
    }

    @Test fun controllerImportsForChineseProfileAndRejectsOthers() = runTest {
        val recorder = Recorder()
        var imports = 0
        http(scoresHandler(recorder)).use { http ->
            val controller = WahlapImportController(WahlapClient(http), this, StandardTestDispatcher(testScheduler)) { id, payload ->
                assertEquals("p", id)
                imports++
                ScoreImportResult(payload.fetched, payload.scores.size, 0)
            }
            controller.selectProfile("p", ProfileServer.Jp)
            controller.captureAuthUrl("p", authUrl)
            controller.importScores()
            advanceUntilIdle()
            assertFalse(controller.state.value.eligible)
            assertFalse(controller.state.value.connected)
            assertEquals(0, imports)
            assertTrue(recorder.calls.isEmpty())

            controller.selectProfile("p", ProfileServer.Cn)
            controller.captureAuthUrl("other", authUrl)
            assertFalse(controller.state.value.connected)
            controller.captureAuthUrl("p", authUrl)
            assertTrue(controller.state.value.connected)
            controller.importScores()
            controller.importScores()
            advanceUntilIdle()
            assertEquals(1, imports)
            assertEquals(ScoreImportResult(6, 6, 0), controller.state.value.result)
            assertEquals(6, controller.state.value.page)
            assertEquals(6, controller.state.value.totalPages)
            assertFalse(controller.state.value.busy)
            assertFalse(controller.state.value.connected)
            controller.importScores()
            advanceUntilIdle()
            assertEquals(1, imports)
            controller.disconnect()
            assertFalse(controller.state.value.connected)
        }
    }

    @Test fun cancellingOrSwitchingProfileDiscardsPendingWork() = runTest {
        val recorder = Recorder()
        http(scoresHandler(recorder)).use { http ->
            val controller = WahlapImportController(WahlapClient(http), this, StandardTestDispatcher(testScheduler)) { _, _ ->
                error("Cancelled requests must never be saved")
            }
            controller.selectProfile("p", ProfileServer.Cn)
            controller.captureAuthUrl("p", authUrl)
            controller.importScores()
            controller.cancel()
            controller.importScores()
            advanceUntilIdle()
            assertFalse(controller.state.value.connected)
            assertFalse(controller.state.value.busy)
            assertTrue(recorder.calls.isEmpty())

            controller.captureAuthUrl("p", authUrl)
            controller.importScores()
            controller.selectProfile("other", ProfileServer.Cn)
            advanceUntilIdle()
            assertEquals(WahlapImportState(profileId = "other", eligible = true), controller.state.value)
            assertTrue(recorder.calls.isEmpty())
        }
    }

    @Test fun controllerClearsCapturedUrlWhenSessionExpires() = runTest {
        val recorder = Recorder()
        val overrides = mapOf("/mobile/home/" to (200 to "<html>错误码: 200002</html>"))
        http(scoresHandler(recorder, overrides)).use { http ->
            val controller = WahlapImportController(WahlapClient(http), this, StandardTestDispatcher(testScheduler)) { _, _ -> error("No imports") }
            controller.selectProfile("p", ProfileServer.Cn)
            controller.captureAuthUrl("p", authUrl)
            controller.importScores()
            advanceUntilIdle()
            assertFalse(controller.state.value.connected)
            assertNotNull(controller.state.value.error)
            assertNull(controller.state.value.result)
        }
    }
}
