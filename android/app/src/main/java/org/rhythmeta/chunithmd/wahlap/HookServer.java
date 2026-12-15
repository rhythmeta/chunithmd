package org.rhythmeta.chunithmd.wahlap;

import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;


/**
 * Ported from MaiproberPlus HttpServer (NanoHTTPD, port 8284), re-implemented
 * on a raw ServerSocket to avoid extra dependencies.
 *
 * Routes (chunithm only in chunithmd):
 *   /auth/chunithm -> 302 to the auth URL from WahlapCapture's supplier
 *   /1             -> 302 to /auth/chunithm?random=... (busts WeChat webview cache)
 *
 * Traffic for the hijacked hook domain (chunithm.hook) reaches this server
 * through the VPN TCP proxy (see TunnelFactory), which connects via
 * 127.0.0.1; binding matches the original wahlap_proxy.
 */
public class HookServer {
    public static final int Port = 8284;

    private ServerSocket m_ServerSocket;
    private final AtomicBoolean m_Running = new AtomicBoolean(false);
    private final ExecutorService m_Executor;

    public HookServer() {
        m_Executor = Executors.newCachedThreadPool();
    }

    public void start() throws IOException {
        if (m_Running.getAndSet(true)) return;
        m_ServerSocket = new ServerSocket(Port);
        Thread t = new Thread(() -> {
            while (m_Running.get()) {
                try {
                    Socket client = m_ServerSocket.accept();
                    m_Executor.execute(() -> handle(client));
                } catch (IOException e) {
                    if (m_Running.get()) {
                        // server socket closed unexpectedly
                    }
                }
            }
        }, "HookServerThread");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        m_Running.set(false);
        try {
            if (m_ServerSocket != null) m_ServerSocket.close();
        } catch (IOException ignored) {
        }
        m_Executor.shutdownNow();
    }

    private void handle(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(15000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(c.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            String requestLine = reader.readLine();
            if (requestLine == null) return;

            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String uri = parts[1];

            // 读取 Host 头：重定向保持同一主机（127.0.0.1 或 hook 域名均可）
            String host = "127.0.0.1:" + Port;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("host:")) {
                    host = line.substring(5).trim();
                }
            }

            respond(c.getOutputStream(), method, uri, host);
        } catch (Exception ignored) {
        }
    }

    private void respond(OutputStream out, String method, String uri, String host) throws IOException {
        String path = uri.split("\\?")[0];

        if (path.equals("/auth/chunithm")) {
            // Reserve the single in-flight attempt up front: a second open of
            // the hook link while one is pending gets the 202 page instead of
            // a competing auth URL. The reservation is released when the auth
            // callback is captured, on stop(), after a 10-minute timeout, or
            // via WahlapCapture.clearHooking().
            if (!CaptureEvents.tryBeginHooking()) {
                sendHtml(out, 202, "<html><body><h1>查分进程已开始，请耐心等待</h1></body></html>");
                return;
            }
            String authUrl;
            try {
                authUrl = CaptureEvents.supplyAuthUrl();
            } catch (Exception e) {
                CaptureEvents.clearHooking();
                Log.e(Constant.TAG, "Auth URL supplier failed", e);
                CaptureEvents.onError("获取授权链接失败: " + e.getMessage());
                sendHtml(out, 502, "<html><body><h1>获取授权链接失败，请切回 chunithmd 重试</h1></body></html>");
                return;
            }
            if (authUrl == null || authUrl.isEmpty()
                    || authUrl.contains("\r") || authUrl.contains("\n")) {
                CaptureEvents.clearHooking();
                CaptureEvents.onError("获取授权链接失败: 授权链接为空");
                sendHtml(out, 502, "<html><body><h1>获取授权链接失败，请切回 chunithmd 重试</h1></body></html>");
                return;
            }
            sendRedirect(out, authUrl);
        } else if (path.equals("/1")) {
            String safeHost = isSafeHost(host) ? host : "127.0.0.1:" + Port;
            String location = "http://" + safeHost + "/auth/chunithm?random=" + System.currentTimeMillis();
            sendRedirect(out, location);
        } else {
            sendHtml(out, 404, "");
        }
    }

    private static boolean isSafeHost(String host) {
        if (host == null || host.isEmpty() || host.length() > 255) return false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == ':'
                    || c == '[' || c == ']';
            if (!ok) return false;
        }
        return true;
    }

    private void sendRedirect(OutputStream out, String location) throws IOException {
        String resp = "HTTP/1.1 302 Found\r\n" +
                "Location: " + location + "\r\n" +
                "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                "Pragma: no-cache\r\n" +
                "Expires: 0\r\n" +
                "Content-Length: 0\r\n" +
                "Connection: close\r\n\r\n";
        out.write(resp.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.flush();
    }

    private void sendHtml(OutputStream out, int status, String body) throws IOException {
        byte[] payload = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String resp = "HTTP/1.1 " + status + " " + (status == 202 ? "Accepted" : status == 404 ? "Not Found" : status == 502 ? "Bad Gateway" : "OK") + "\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: " + payload.length + "\r\n" +
                "Connection: close\r\n\r\n";
        out.write(resp.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.write(payload);
        out.flush();
    }
}
