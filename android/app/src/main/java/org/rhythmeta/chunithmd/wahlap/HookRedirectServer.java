package org.rhythmeta.chunithmd.wahlap;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Loopback-only receipt page. The only data sent back is import progress. */
public class HookRedirectServer {
    public static final int Port = 9457;

    private ServerSocket m_ServerSocket;
    private final AtomicBoolean m_Running = new AtomicBoolean(false);
    private final ExecutorService m_Executor;

    private final NetProgressPage progress;

    public HookRedirectServer(NetProgressPage progress) {
        this.progress = progress;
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
                } catch (IOException ignored) {
                }
            }
        }, "HookRedirectServerThread");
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
            InputStreamReader reader = new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8);
            // drain request head
            int ch;
            int end = 0;
            for (int i = 0; i < 32768; i++) {
                ch = reader.read();
                if (ch == -1) return;
                end = (end << 8) | ch;
                if (end == 0x0d0a0d0a) {
                    progress.writeTo(c.getOutputStream());
                    return;
                }
            }
        } catch (Exception ignored) {
            // Closing the web page must not cancel the user's import.
        }
    }
}
