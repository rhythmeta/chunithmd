package org.rhythmeta.chunithmd.wahlap

import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.rhythmeta.chunithmd.shared.importing.ScoreImportResult
import org.rhythmeta.chunithmd.shared.importing.WahlapImportState

class NetImportTest {
    @Test fun localEntryAndReturnAreDistinctAndCarryNoData() {
        assertEquals("http://chuni.thmd/", NetLinks.ENTRY)
        val debug = org.rhythmeta.chunithmd.BuildConfig.DEBUG
        assertEquals(if (debug) "chunithmd-debug://import/net" else "chunithmd://import/net", NetLinks.RETURN_URI)
        assertEquals("com.tencent.mm", NetLinks.WECHAT)
    }

    @Test(timeout = 5000) fun showProgressThenReturnOnlyAfterCommit() {
        val state = MutableStateFlow(WahlapImportState(profileId = "private-profile", busy = true, page = 4))
        val progress = CountDownLatch(1)
        val output = object : ByteArrayOutputStream() {
            override fun flush() {
                if ("4 / 6" in toString("UTF-8")) progress.countDown()
            }
        }
        val page = NetProgressPage(state)
        val worker = thread(isDaemon = true) { page.writeTo(output) }
        try {
            assertTrue(progress.await(2, TimeUnit.SECONDS))
            assertFalse(output.toString("UTF-8").contains(NetLinks.RETURN_URI))
            val result = ScoreImportResult(103, 17, 1, listOf("private-title"))
            state.value = state.value.copy(busy = false, result = result)
            worker.join(2000)
            assertFalse(worker.isAlive)
            val html = output.toString("UTF-8")
            assertTrue("103" in html && "17" in html)
            assertTrue("href=\"${NetLinks.RETURN_URI}\"" in html)
            assertTrue("location.replace('${NetLinks.RETURN_URI}')" in html)
            assertTrue("Cache-Control: no-store" in html)
            assertFalse("private-" in html)
        } finally {
            worker.interrupt()
        }
    }

    @Test(timeout = 5000) fun failureOffersManualReturnAndDoesNotReflectServerMessages() {
        val output = ByteArrayOutputStream()
        NetProgressPage(MutableStateFlow(WahlapImportState(error = "private-detail"))).writeTo(output)
        val html = output.toString("UTF-8")
        assertTrue(NetLinks.RETURN_URI in html)
        assertFalse("private-detail" in html)
    }
}
