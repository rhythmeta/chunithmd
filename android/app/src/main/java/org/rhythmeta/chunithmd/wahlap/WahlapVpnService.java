package org.rhythmeta.chunithmd.wahlap;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Objects;


/**
 * Local VPN service copied from the author's wahlap_proxy plugin
 * (itself derived from MaiproberPlus), with chunithmd adaptations:
 *  - no R resources: the private-range bypass route table is inlined below;
 *  - this app stays inside the VPN like the original: the proxy
 *    server's replies must enter the TUN for NAT rewriting, and real
 *    outbound sockets escape via VpnService.protect();
 *  - lifecycle is reported to the WahlapCapture facade via CaptureEvents,
 *    tagged with a generation so a stale teardown cannot kill a new session.
 *
 * The TUN interface is 26.26.26.2/32; routes cover the public IPv4 space
 * (private ranges bypass), DNS is pointed at a fake address inside the
 * 26.25.0.0/16 fake network so queries enter the TUN and DnsProxy can
 * answer A queries with fake IPs. TCP packets are NAT-rewritten to the
 * local TcpProxyServer, which reverse-looks-up the real host per session.
 */
public class WahlapVpnService extends VpnService implements Runnable {
    public static final String ACTION_DISCONNECT = "org.rhythmeta.chunithmd.wahlap.DISCONNECT";
    public static final String EXTRA_GENERATION = "org.rhythmeta.chunithmd.wahlap.GENERATION";

    public static volatile WahlapVpnService Instance;
    public static volatile boolean IsRunning = false;

    /** Public IPv4 space with private/reserved ranges carved out (was R.array.bypass_private_route). */
    private static final String[] BYPASS_PRIVATE_ROUTE = {
            "1.0.0.0/8",
            "2.0.0.0/7",
            "4.0.0.0/6",
            "8.0.0.0/7",
            "11.0.0.0/8",
            "12.0.0.0/6",
            "16.0.0.0/4",
            "32.0.0.0/3",
            "64.0.0.0/3",
            "96.0.0.0/6",
            "100.0.0.0/10",
            "100.128.0.0/9",
            "101.0.0.0/8",
            "102.0.0.0/7",
            "104.0.0.0/5",
            "112.0.0.0/5",
            "120.0.0.0/6",
            "124.0.0.0/7",
            "126.0.0.0/8",
            "128.0.0.0/3",
            "160.0.0.0/5",
            "168.0.0.0/8",
            "169.0.0.0/9",
            "169.128.0.0/10",
            "169.192.0.0/11",
            "169.224.0.0/12",
            "169.240.0.0/13",
            "169.248.0.0/14",
            "169.252.0.0/15",
            "169.255.0.0/16",
            "170.0.0.0/7",
            "172.0.0.0/12",
            "172.32.0.0/11",
            "172.64.0.0/10",
            "172.128.0.0/9",
            "173.0.0.0/8",
            "174.0.0.0/7",
            "176.0.0.0/4",
            "192.0.0.8/29",
            "192.0.0.16/28",
            "192.0.0.32/27",
            "192.0.0.64/26",
            "192.0.0.128/25",
            "192.0.1.0/24",
            "192.0.3.0/24",
            "192.0.4.0/22",
            "192.0.8.0/21",
            "192.0.16.0/20",
            "192.0.32.0/19",
            "192.88.96.0/23",
            "192.88.98.0/24",
            "192.88.100.0/22",
            "192.88.104.0/21",
            "192.88.112.0/20",
            "192.88.128.0/17",
            "192.89.0.0/16",
            "192.90.0.0/15",
            "192.92.0.0/14",
            "192.96.0.0/11",
            "192.128.0.0/11",
            "192.160.0.0/13",
            "192.169.0.0/16",
            "192.170.0.0/15",
            "192.172.0.0/14",
            "192.176.0.0/12",
            "192.192.0.0/10",
            "193.0.0.0/8",
            "194.0.0.0/7",
            "196.0.0.0/7",
            "198.0.0.0/12",
            "198.16.0.0/15",
            "198.20.0.0/14",
            "198.24.0.0/13",
            "198.32.0.0/12",
            "198.48.0.0/15",
            "198.50.0.0/16",
            "198.51.0.0/18",
            "198.51.64.0/19",
            "198.51.96.0/22",
            "198.51.101.0/24",
            "198.51.102.0/23",
            "198.51.104.0/21",
            "198.51.112.0/20",
            "198.51.128.0/17",
            "198.52.0.0/14",
            "198.56.0.0/13",
            "198.64.0.0/10",
            "198.128.0.0/9",
            "199.0.0.0/8",
            "200.0.0.0/7",
            "202.0.0.0/8",
            "203.0.0.0/18",
            "203.0.64.0/19",
            "203.0.96.0/20",
            "203.0.112.0/24",
            "203.0.114.0/23",
            "203.0.116.0/22",
            "203.0.120.0/21",
            "203.0.128.0/17",
            "203.1.0.0/16",
            "203.2.0.0/15",
            "203.4.0.0/14",
            "203.8.0.0/13",
            "203.16.0.0/12",
            "203.32.0.0/11",
            "203.64.0.0/10",
            "203.128.0.0/9",
            "204.0.0.0/6",
            "208.0.0.0/4",
    };

    private Thread m_VPNThread;
    private ParcelFileDescriptor m_VPNInterface;
    private TcpProxyServer m_TcpProxyServer;
    private DnsProxy m_DnsProxy;
    private FileOutputStream m_VPNOutputStream;

    private final byte[] m_Packet;
    private final IPHeader m_IPHeader;
    private final TCPHeader m_TCPHeader;
    private final UDPHeader m_UDPHeader;
    private final ByteBuffer m_DNSBuffer;
    private final Object m_OutputLock = new Object();
    private volatile long m_Generation;
    private volatile String m_PendingError;
    private volatile boolean m_Restarting;
    private long m_SentBytes;
    private long m_ReceivedBytes;
    private int LOCAL_IP;

    public WahlapVpnService() {
        m_Packet = new byte[20000];
        m_IPHeader = new IPHeader(m_Packet, 0);
        m_TCPHeader = new TCPHeader(m_Packet, 20);
        m_UDPHeader = new UDPHeader(m_Packet, 20);
        m_DNSBuffer = ((ByteBuffer) ByteBuffer.wrap(m_Packet).position(28)).slice();
        Instance = this;
    }

    public static boolean isAlive() {
        return Instance != null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && Objects.equals(intent.getAction(), ACTION_DISCONNECT)) {
            IsRunning = false;
            dispose();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!CaptureEvents.isDesiredRunning()) {
            // System restart (e.g. always-on VPN) without the facade asking
            // for capture: there is no auth supplier/callback, so do not
            // hijack traffic pointlessly.
            Log.w(ProxyConfig.TAG, "VPN service started without capture request; stopping");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            m_Generation = intent.getLongExtra(EXTRA_GENERATION, m_Generation);
        }
        m_PendingError = null;

        IsRunning = true;
        try {
            // 若已有旧 VPN 线程在跑（重复启动），先让它退出并等待其清理完旧接口
            if (m_VPNThread != null) {
                m_Restarting = true;
                IsRunning = false;
                try {
                    m_VPNThread.join(1500);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                IsRunning = true;
            }
            stopLocalServers();
            m_TcpProxyServer = new TcpProxyServer(0);
            m_TcpProxyServer.start();
            writeLog("LocalTcpServer started.");

            m_DnsProxy = new DnsProxy();
            m_DnsProxy.start();
        } catch (IOException e) {
            writeLog("Fatal error: %s", e.toString());
            m_PendingError = "本地代理启动失败: " + e.getMessage();
            m_Restarting = false;
            dispose();
            stopSelf();
            return START_NOT_STICKY;
        }
        m_VPNThread = new Thread(this, "VPNServiceThread");
        m_VPNThread.start();
        m_Restarting = false;
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        String action = intent.getAction();
        if (VpnService.SERVICE_INTERFACE.equals(action)) {
            return super.onBind(intent);
        }
        return null;
    }

    public void writeLog(final String format, Object... args) {
        Log.i(ProxyConfig.TAG, String.format(format, args));
    }

    public void sendUDPPacket(IPHeader ipHeader, UDPHeader udpHeader) {
        FileOutputStream out = this.m_VPNOutputStream;
        if (out == null) return;
        try {
            CommonMethods.ComputeUDPChecksum(ipHeader, udpHeader);
            synchronized (m_OutputLock) {
                out.write(ipHeader.m_Data, ipHeader.m_Offset, ipHeader.getTotalLength());
            }
        } catch (IOException ignored) {
        }
    }

    @Override
    public synchronized void run() {
        try {
            writeLog("Android version: %s", Build.VERSION.RELEASE);
            runVPN();
        } catch (InterruptedException e) {
            Log.e(ProxyConfig.TAG, "Exception", e);
        } catch (Exception e) {
            writeLog("Fatal error: %s", e.toString());
            if (IsRunning && m_PendingError == null) {
                m_PendingError = "VPN 运行失败: " + e.getMessage();
            }
        }

        writeLog("WahlapCapture VPN terminated.");
        // 只有当前活跃的 VPN 线程才有权清理，避免旧线程退出时误杀新会话
        if (Thread.currentThread() == m_VPNThread) {
            boolean fatal = m_PendingError != null;
            dispose();
            if (fatal) stopSelf();
        }
    }

    private void runVPN() throws Exception {
        // 在 VPN 建立前记录物理网络的原始 DNS：隧道后续解析域名时需绕过自己的劫持
        RealDnsResolver.captureOriginalDns(this);
        this.m_VPNInterface = establishVPN();
        if (m_VPNInterface == null) {
            throw new IOException("VPN 建立失败（未授权或被其他 VPN 占用）");
        }
        this.m_VPNOutputStream = new FileOutputStream(m_VPNInterface.getFileDescriptor());
        CaptureEvents.onVpnEstablished(m_Generation);
        try (FileInputStream in = new FileInputStream(m_VPNInterface.getFileDescriptor())) {
            while (IsRunning) {
                boolean idle = true;
                int size;
                try {
                    size = in.read(m_Packet);
                } catch (IOException ex) {
                    // tun 接口被新的 establish() 撤销或服务停止时，read 会抛异常；静默退出
                    break;
                }
                if (size > 0) {
                    if (m_DnsProxy == null || m_TcpProxyServer == null || m_DnsProxy.Stopped || m_TcpProxyServer.Stopped) {
                        in.close();
                        throw new Exception("LocalServer stopped.");
                    }
                    try {
                        onIPPacketReceived(m_IPHeader, size);
                        idle = false;
                    } catch (IOException ex) {
                        Log.e(ProxyConfig.TAG, "IOException when processing IP packet", ex);
                    }
                }
                if (idle) {
                    Thread.sleep(100);
                    NatSessionManager.clearExpiredSessions();
                }
            }
        }
    }

    void onIPPacketReceived(IPHeader ipHeader, int size) throws IOException {
        switch (ipHeader.getProtocol()) {
            case IPHeader.TCP: {
                TCPHeader tcpHeader = m_TCPHeader;
                tcpHeader.m_Offset = ipHeader.getHeaderLength();
                if (ipHeader.getSourceIP() == LOCAL_IP) {
                    if (tcpHeader.getSourcePort() == m_TcpProxyServer.Port) {
                        NatSession session = NatSessionManager.getSession(tcpHeader.getDestinationPort());
                        if (session != null) {
                            ipHeader.setSourceIP(ipHeader.getDestinationIP());
                            tcpHeader.setSourcePort(session.RemotePort);
                            ipHeader.setDestinationIP(LOCAL_IP);

                            CommonMethods.ComputeTCPChecksum(ipHeader, tcpHeader);
                            synchronized (m_OutputLock) {
                                m_VPNOutputStream.write(ipHeader.m_Data, ipHeader.m_Offset, size);
                            }
                            m_ReceivedBytes += size;
                        }
                    } else {
                        int portKey = tcpHeader.getSourcePort();
                        NatSession session = NatSessionManager.getSession(portKey);
                        if (session == null || session.RemoteIP != ipHeader.getDestinationIP() || session.RemotePort != tcpHeader.getDestinationPort()) {
                            session = NatSessionManager.createSession(portKey, ipHeader.getDestinationIP(), tcpHeader.getDestinationPort());
                        }

                        session.LastNanoTime = System.nanoTime();
                        session.PacketSent++;

                        int tcpDataSize = ipHeader.getDataLength() - tcpHeader.getHeaderLength();

                        if (session.PacketSent == 2 && tcpDataSize == 0) {
                            return;
                        }

                        if (session.BytesSent == 0 && tcpDataSize > 10) {
                            int dataOffset = tcpHeader.m_Offset + tcpHeader.getHeaderLength();
                            String host = HttpHostHeaderParser.parseHost(tcpHeader.m_Data, dataOffset, tcpDataSize);
                            if (host != null) {
                                session.RemoteHost = host;
                            }
                        }

                        ipHeader.setSourceIP(ipHeader.getDestinationIP());
                        ipHeader.setDestinationIP(LOCAL_IP);
                        tcpHeader.setDestinationPort((short) m_TcpProxyServer.Port);

                        CommonMethods.ComputeTCPChecksum(ipHeader, tcpHeader);
                        synchronized (m_OutputLock) {
                            m_VPNOutputStream.write(ipHeader.m_Data, ipHeader.m_Offset, size);
                        }
                        session.BytesSent += tcpDataSize;
                        m_SentBytes += size;
                    }
                }
                break;
            }
            case IPHeader.UDP: {
                UDPHeader udpHeader = m_UDPHeader;
                udpHeader.m_Offset = ipHeader.getHeaderLength();
                if (ipHeader.getSourceIP() == LOCAL_IP && udpHeader.getDestinationPort() == 53) {
                    m_DNSBuffer.clear();
                    m_DNSBuffer.limit(ipHeader.getDataLength() - 8);
                    DnsPacket dnsPacket = DnsPacket.FromBytes(m_DNSBuffer);
                    if (dnsPacket != null && dnsPacket.Header.QuestionCount > 0) {
                        m_DnsProxy.onDnsRequestReceived(ipHeader, udpHeader, dnsPacket);
                    }
                }
                break;
            }
        }
    }

    private ParcelFileDescriptor establishVPN() {
        NatSessionManager.clearAllSessions();

        Builder builder = new Builder();
        builder.setMtu(ProxyConfig.Instance.getMTU());

        ProxyConfig.IPAddress ipAddress = ProxyConfig.Instance.getDefaultLocalIP();
        LOCAL_IP = CommonMethods.ipStringToInt(ipAddress.Address);
        builder.addAddress(ipAddress.Address, ipAddress.PrefixLength);

        for (String routeAddress : BYPASS_PRIVATE_ROUTE) {
            String[] addr = routeAddress.split("/");
            builder.addRoute(addr[0], Integer.parseInt(addr[1]));
        }

        builder.addRoute(CommonMethods.ipIntToString(ProxyConfig.FAKE_NETWORK_IP), 16);

        // 强制把所有应用的 DNS 指到 VPN 内的假 DNS（26.25.0.53）。
        // 手机 Wi-Fi 的 DNS 常是私网路由器（192.168.x.x），这类查询会绕过 VPN 路由表，
        // DnsProxy 收不到 → 假域名（chunithm.hook 等）无法劫持。把 DNS 服务器设到
        // 已 addRoute 的假网段内，DNS 查询必然进 tun，由 UDP:53 分支统一劫持应答。
        builder.addDnsServer(CommonMethods.ipIntToString(ProxyConfig.FAKE_NETWORK_IP | 0x00000053));

        Intent intent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (intent != null) {
            PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
            builder.setConfigureIntent(pendingIntent);
        }

        builder.setSession(ProxyConfig.Instance.getSessionName());

        // NOTE: do NOT addDisallowedApplication for this app. The data
        // plane depends on TcpProxyServer's own socket traffic entering
        // the TUN (source LOCAL_IP / proxy port) so onIPPacketReceived can
        // NAT-rewrite replies back to clients; excluding this app makes
        // replies bypass the TUN and every hijacked connection hangs.
        // Outbound real connections are kept out of the tunnel via
        // VpnService.protect() in Tunnel/DnsProxy/RealDnsResolver, exactly
        // as in the original wahlap_proxy.
        return builder.establish();
    }

    private void stopLocalServers() {
        try {
            if (m_TcpProxyServer != null) {
                m_TcpProxyServer.stop();
                m_TcpProxyServer = null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (m_DnsProxy != null) {
                m_DnsProxy.stop();
                m_DnsProxy = null;
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void dispose() {
        IsRunning = false;

        try {
            if (m_VPNInterface != null) {
                m_VPNInterface.close();
                m_VPNInterface = null;
            }
        } catch (Exception e) {
            // ignore
        }

        try {
            if (m_VPNOutputStream != null) {
                m_VPNOutputStream.close();
                m_VPNOutputStream = null;
            }
        } catch (Exception ignored) {
        }

        if (m_VPNThread != null && m_VPNThread != Thread.currentThread()) {
            m_VPNThread.interrupt();
        }
        if (m_VPNThread == Thread.currentThread() || m_VPNThread == null
                || !m_VPNThread.isAlive()) {
            m_VPNThread = null;
        }

        stopLocalServers();

        if (!m_Restarting) {
            String error = m_PendingError;
            m_PendingError = null;
            CaptureEvents.onVpnStopped(m_Generation, error);
        }
    }

    @Override
    public void onRevoke() {
        Log.w(ProxyConfig.TAG, "VPN revoked by system");
        if (m_PendingError == null) {
            m_PendingError = "VPN 已被系统撤销（可能启动了其他 VPN）";
        }
        IsRunning = false;
        dispose();
        stopSelf();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        dispose();
        if (Instance == this) {
            Instance = null;
        }
        super.onDestroy();
    }
}
