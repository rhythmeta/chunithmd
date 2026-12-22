package org.rhythmeta.chunithmd.wahlap;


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
        m_ServerSocket = new ServerSocket(Port, 8, java.net.InetAddress.getByName("127.0.0.1"));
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

            while (true) {
                String line = reader.readLine();
                if (line == null || line.isEmpty()) break;
            }
            if ("GET".equals(method)) respond(c.getOutputStream(), uri);
        } catch (Exception ignored) {
        }
    }

    private void respond(OutputStream out, String uri) throws IOException {
        String path = uri.split("\\?")[0];

        if (path.equals("/auth/chunithm")) {
            // Reserve the single in-flight attempt up front: a second open of
            // the hook link while one is pending gets the 202 page instead of
            // a competing auth URL. The reservation is released when the auth
            // callback is captured, on stop(), after a 10-minute timeout, or
            // via WahlapCapture.clearHooking().
            if (!CaptureEvents.tryBeginHooking()) {
                sendHtml(out, 202, "<html><body><h1>正在从 NET 导入，请稍候</h1></body></html>");
                return;
            }
            String authUrl;
            try {
                authUrl = CaptureEvents.supplyAuthUrl();
            } catch (Exception e) {
                CaptureEvents.clearHooking();
                CaptureEvents.onError("获取授权链接失败");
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
        } else if (path.equals("/")) {
            sendRedirect(out, NetLinks.ENTRY + "auth/chunithm?random=" + System.currentTimeMillis());
        } else {
            sendHtml(out, 404, "");
        }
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
