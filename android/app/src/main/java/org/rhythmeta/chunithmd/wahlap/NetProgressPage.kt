package org.rhythmeta.chunithmd.wahlap

import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.rhythmeta.chunithmd.shared.importing.WahlapImportState
import org.rhythmeta.chunithmd.shared.localization.tr

/** One streaming response per import. No status endpoint, credentials or profile identifiers. */
internal class NetProgressPage(private val state: StateFlow<WahlapImportState>) {
    private val sent = CompletableDeferred<Unit>()

    suspend fun awaitDelivery() {
        // A closed WebView must never keep the service running.
        withTimeoutOrNull(2500) { sent.await() }
    }

    // Called only from a receipt server worker. Closing the socket interrupts the stream.
    fun writeTo(output: OutputStream) {
        fun send(html: String) {
            output.write(html.toByteArray())
            output.flush()
        }
        send("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors 'none'\r\n" +
            "Connection: close\r\n\r\n")
        send("""
            <!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>${tr("从 NET 导入")}</title>
            <style>
            :root{color-scheme:light dark;font:16px system-ui,sans-serif;--accent:light-dark(#175cc2,#92bcff)}
            body{margin:0 auto;padding:18vh 8vw 2rem;text-align:center;max-width:26rem}
            b{color:var(--accent);letter-spacing:.04em}h1{font-size:1.5rem;margin:2rem 0 1rem}
            progress{accent-color:var(--accent);width:100%}p{line-height:1.6;opacity:.75}
            a{display:block;background:#175cc2;color:white;text-decoration:none;border-radius:1rem;padding:1rem;margin-top:2rem}
            </style>
            <b>chunithmd</b><main><h1>${tr("正在导入成绩…")}</h1>
            <progress id="bar"></progress><p id="count" aria-live="polite"></p></main>
        """.trimIndent())
        val done = runBlocking {
            state.first { current ->
                if (current.busy) {
                    send("""<script>document.getElementById("bar").max=${current.totalPages};
                        document.getElementById("bar").value=${current.page};
                        document.getElementById("count").textContent="${current.page} / ${current.totalPages}";</script>""")
                }
                !current.busy && (current.result != null || current.error != null)
            }
        }
        val result = done.result
        val title = if (result == null) tr("导入失败") else tr("成绩导入完成")
        val detail = if (result == null) tr("请返回 chunithmd 查看详情。")
            else tr("读取 {0} 条，新增 {1} 条，跳过 {2} 条", result.fetched, result.updated, result.skipped)
        send("""
            <style>main{display:none}</style><h1>$title</h1><p>$detail</p>
            <a href="${NetLinks.RETURN_URI}">${tr("返回 chunithmd")}</a>
            <p>${tr("如未自动返回，请手动切回应用。")}</p>
            <script>setTimeout(function(){location.replace('${NetLinks.RETURN_URI}')},800)</script>
        """.trimIndent())
        sent.complete(Unit)
    }
}
