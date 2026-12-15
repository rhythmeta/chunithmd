import Foundation
import Observation
@preconcurrency import Network

/// iOS 本地捕获华立（Wahlap）OAuth 授权回跳。
///
/// iOS 不能像 Android 那样用本地 VPN 劫持流量（需要 NetworkExtension 特殊
/// entitlement），这里采用本地 hook 服务器 + 用户手动把 Wi-Fi HTTP 代理指向
/// 本机的方案：授权链接的 `redirect_uri` 已降级为明文 http，OAuth 完成后的
/// 回跳请求经本地代理时被捕获。
///
/// - hook 服务器（8284）：用户在微信打开 `http://127.0.0.1:8284/1`，
///   服务器向调用方索取授权链接并 302 跳转过去；
/// - 捕获代理（8285，固定端口）：用户在 Wi-Fi 设置里把 HTTP 代理手动设为
///   127.0.0.1:8285。命中 `tgk-wcaime.wahlap.com` 的 OAuth 回调路径时捕获
///   完整 URL 并回调；其余明文 HTTP 转发到真实服务器，CONNECT 做盲隧道。
///
/// 两个 listener 都只绑定 127.0.0.1，不对外开放。捕获到的授权 URL 含
/// token，只保存在内存里，绝不写入日志。
@MainActor @Observable
final class WahlapCaptureStore {
    nonisolated static let hookPort: UInt16 = 8284
    nonisolated static let proxyPort: UInt16 = 8285
    nonisolated static let proxyAddress = "127.0.0.1"
    /// 发给用户在微信打开的短链入口。
    nonisolated static let hookUrl = "http://127.0.0.1:8284/1"

    private(set) var isRunning = false
    /// 两个 listener 尚未全部 ready 时为 true，用于禁用重复启动。
    private(set) var isStarting = false
    private(set) var capturedAuthUrl: String?
    private(set) var lastError: String?

    private var engine: WahlapCaptureEngine?
    private var generation = UUID()
    private var authUrlProvider: (() async -> String?)?
    private var onCapturedHandler: ((String) -> Void)?

    /// 启动 hook 服务器与捕获代理。重复调用幂等：已在运行（或启动中）时
    /// 只更新回调，不会重复绑定端口。
    ///
    /// - Parameter authUrlProvider: 用户打开 hook 链接时调用，返回华立授权
    ///   链接；返回 nil 表示获取失败，hook 页会提示重试且不进入 hooking 状态。
    /// - Parameter onCaptured: 捕获到 OAuth 回跳完整 URL 时在 MainActor 回调。
    func start(authUrlProvider: @escaping () async -> String?,
               onCaptured: @escaping (String) -> Void) {
        self.authUrlProvider = authUrlProvider
        onCapturedHandler = onCaptured
        guard engine == nil else { return }

        lastError = nil
        capturedAuthUrl = nil
        isStarting = true
        let generation = UUID()
        self.generation = generation

        let engine = WahlapCaptureEngine(
            requestAuthUrl: { [weak self] in
                await withCheckedContinuation { (continuation: CheckedContinuation<String?, Never>) in
                    Task { @MainActor in
                        guard let self, self.generation == generation,
                              let provider = self.authUrlProvider else {
                            continuation.resume(returning: nil)
                            return
                        }
                        continuation.resume(returning: await provider())
                    }
                }
            },
            onCaptured: { [weak self] url in
                Task { @MainActor in
                    guard let self, self.generation == generation else { return }
                    self.capturedAuthUrl = url
                    self.onCapturedHandler?(url)
                }
            },
            onProblem: { [weak self] message in
                Task { @MainActor in
                    guard let self, self.generation == generation else { return }
                    self.lastError = message
                }
            },
            onStopped: { [weak self] message in
                Task { @MainActor in
                    guard let self, self.generation == generation else { return }
                    self.isRunning = false
                    self.isStarting = false
                    self.engine = nil
                    self.lastError = message
                }
            }
        )
        self.engine = engine
        engine.start { [weak self] errorMessage in
            Task { @MainActor in
                guard let self, self.generation == generation else { return }
                self.isStarting = false
                if let errorMessage {
                    self.lastError = errorMessage
                    self.isRunning = false
                    self.engine = nil
                } else {
                    self.isRunning = true
                }
            }
        }
    }

    /// 停止两个 listener 并清除 hooking 状态。幂等。
    /// `capturedAuthUrl` 保留，方便停服务后仍能同步成绩；下次 start 时清除。
    func stop() {
        guard let engine else {
            isRunning = false
            isStarting = false
            return
        }
        generation = UUID()
        self.engine = nil
        isRunning = false
        isStarting = false
        authUrlProvider = nil
        onCapturedHandler = nil
        engine.stop()
    }

    /// 手动清除 hooking 状态（例如成绩抓取完成后），让用户可立即重新授权，
    /// 而不是在 hook 页看到「查分进程已开始」。同时重新武装捕获。
    func clearHooking() {
        engine?.clearHooking()
    }
}

// MARK: - Engine

/// 底层网络引擎。所有可变状态只在 `queue` 上访问（NWListener / NWConnection
/// 的回调也都投递到同一队列），因此用 `@unchecked Sendable` 表达队列 confinement。
nonisolated final class WahlapCaptureEngine: @unchecked Sendable {
    private enum ListenerKind {
        case hook
        case proxy
        var port: UInt16 {
            switch self {
            case .hook: WahlapCaptureStore.hookPort
            case .proxy: WahlapCaptureStore.proxyPort
            }
        }
    }

    private let requestAuthUrl: @Sendable () async -> String?
    private let onCaptured: @Sendable (String) -> Void
    private let onProblem: @Sendable (String) -> Void
    /// 启动成功后 listener 致命失败时回调（启动阶段失败走 start 的 completion）。
    private let onStopped: @Sendable (String) -> Void

    private let queue = DispatchQueue(label: String(describing: WahlapCaptureEngine.self), qos: .userInitiated)

    // 以下状态只在 queue 上访问。
    private var hookListener: NWListener?
    private var proxyListener: NWListener?
    private var sessions: [UUID: Session] = [:]
    private var startCompletion: (@Sendable (String?) -> Void)?
    private var readyCount = 0
    private var running = false
    private var stopped = false
    private var hookingSince: Date?
    private var hookingTimeout: DispatchWorkItem?
    private var authRequestInFlight = false
    /// 捕获只触发一次；下一次授权开始（或 clearHooking）时重新武装，
    /// 避免同一回跳被重复回调、也避免把已消费的回调转发给真实服务器。
    private var captureArmed = true

    private static let hookTimeout: TimeInterval = 10 * 60
    private static let headerTimeout: TimeInterval = 30
    private static let connectTimeout: TimeInterval = 20
    private static let maxHeaderBytes = 64 * 1024
    private static let captureHost = "tgk-wcaime.wahlap.com"
    private static let capturePathMarker = "/wc_auth/oauth/callback/"

    init(requestAuthUrl: @escaping @Sendable () async -> String?,
         onCaptured: @escaping @Sendable (String) -> Void,
         onProblem: @escaping @Sendable (String) -> Void,
         onStopped: @escaping @Sendable (String) -> Void) {
        self.requestAuthUrl = requestAuthUrl
        self.onCaptured = onCaptured
        self.onProblem = onProblem
        self.onStopped = onStopped
    }

    /// completion 在两个 listener 都 ready 时以 nil 调用，失败时带错误信息，只调用一次。
    func start(completion: @escaping @Sendable (String?) -> Void) {
        queue.async { [self] in
            guard !stopped, startCompletion == nil, hookListener == nil else {
                completion(tr("本地捕获服务已停止。"))
                return
            }
            startCompletion = completion
            do {
                let hook = try makeListener(kind: .hook)
                let proxy = try makeListener(kind: .proxy)
                hookListener = hook
                proxyListener = proxy
                hook.start(queue: queue)
                proxy.start(queue: queue)
            } catch {
                fail(message: tr("本地捕获服务启动失败：{0}", error.localizedDescription))
            }
        }
    }

    func stop() {
        queue.async { [self] in teardown() }
    }

    func clearHooking() {
        queue.async { [self] in
            clearHookingLocked()
            captureArmed = true
        }
    }

    // MARK: Listener lifecycle (queue)

    private func makeListener(kind: ListenerKind) throws -> NWListener {
        guard let port = NWEndpoint.Port(rawValue: kind.port) else {
            throw NWError.posix(.EINVAL)
        }
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        // 只绑回环地址：代理若监听局域网会变成开放代理。
        parameters.requiredLocalEndpoint = .hostPort(
            host: NWEndpoint.Host(WahlapCaptureStore.proxyAddress),
            port: port
        )
        let listener = try NWListener(using: parameters)
        listener.stateUpdateHandler = { [weak self] state in
            self?.handleListenerState(kind: kind, state: state)
        }
        listener.newConnectionHandler = { [weak self] connection in
            self?.accept(kind: kind, connection: connection)
        }
        return listener
    }

    private func handleListenerState(kind: ListenerKind, state: NWListener.State) {
        guard !stopped else { return }
        switch state {
        case .ready:
            readyCount += 1
            if readyCount >= 2, let completion = startCompletion {
                startCompletion = nil
                running = true
                completion(nil)
            }
        case .waiting(let error):
            // 回环 listener 不应进入 waiting；启动阶段出现多半是端口被占用，
            // 直接报错而不是让启动状态一直挂着。
            if !running {
                fail(message: listenerErrorMessage(kind: kind, error: error))
            }
        case .failed(let error):
            fail(message: listenerErrorMessage(kind: kind, error: error))
        case .setup, .cancelled:
            break
        @unknown default:
            break
        }
    }

    private func listenerErrorMessage(kind: ListenerKind, error: NWError) -> String {
        if case .posix(let code) = error, code == .EADDRINUSE {
            return tr("端口 {0} 已被占用，请关闭占用该端口的应用后重试。", String(kind.port))
        }
        return tr("本地捕获服务启动失败：{0}", error.localizedDescription)
    }

    private func fail(message: String) {
        guard !stopped else { return }
        if let completion = startCompletion {
            startCompletion = nil
            teardown()
            completion(message)
        } else {
            let wasRunning = running
            teardown()
            if wasRunning { onStopped(message) }
        }
    }

    private func teardown() {
        guard !stopped else { return }
        stopped = true
        running = false
        startCompletion = nil
        clearHookingLocked()
        authRequestInFlight = false
        hookListener?.stateUpdateHandler = nil
        hookListener?.newConnectionHandler = nil
        hookListener?.cancel()
        hookListener = nil
        proxyListener?.stateUpdateHandler = nil
        proxyListener?.newConnectionHandler = nil
        proxyListener?.cancel()
        proxyListener = nil
        for session in Array(sessions.values) {
            finish(session)
        }
        sessions.removeAll()
    }

    // MARK: Hooking state (queue)

    private var isHookingActive: Bool {
        guard let since = hookingSince else { return false }
        if Date().timeIntervalSince(since) > Self.hookTimeout {
            clearHookingLocked()
            return false
        }
        return true
    }

    private func beginHooking() {
        hookingSince = Date()
        captureArmed = true
        hookingTimeout?.cancel()
        let work = DispatchWorkItem { [weak self] in
            // 10 分钟未完成授权视为放弃，自动解锁。
            self?.clearHookingLocked()
        }
        hookingTimeout = work
        queue.asyncAfter(deadline: .now() + Self.hookTimeout, execute: work)
    }

    private func clearHookingLocked() {
        hookingSince = nil
        hookingTimeout?.cancel()
        hookingTimeout = nil
    }

    // MARK: Session handling (queue)

    private func accept(kind: ListenerKind, connection: NWConnection) {
        guard !stopped else {
            connection.cancel()
            return
        }
        let session = Session(kind: kind, client: connection)
        sessions[session.id] = session
        connection.start(queue: queue)

        let timeout = DispatchWorkItem { [weak self, weak session] in
            guard let self, let session, !session.headerHandled else { return }
            self.finish(session)
        }
        session.headerTimeout = timeout
        queue.asyncAfter(deadline: .now() + Self.headerTimeout, execute: timeout)

        receiveHeader(session)
    }

    /// 读到请求头结束（\r\n\r\n，兼容 \n\n）为止，处理分包；上限 64KB。
    private func receiveHeader(_ session: Session) {
        session.client.receive(minimumIncompleteLength: 1,
                               maximumLength: Self.maxHeaderBytes) { [weak self, weak session] data, _, isComplete, error in
            guard let self, let session, !session.finished, !session.headerHandled else { return }
            if let data, !data.isEmpty {
                session.buffer.append(data)
                if let headerRange = Self.headerEndRange(in: session.buffer) {
                    session.headerHandled = true
                    session.headerTimeout?.cancel()
                    session.headerTimeout = nil
                    let headerData = Data(session.buffer[..<headerRange.lowerBound])
                    let rest = Data(session.buffer[headerRange.upperBound...])
                    session.buffer = Data()
                    self.handleHeader(session, headerData: headerData, rest: rest)
                    return
                }
                if session.buffer.count > Self.maxHeaderBytes {
                    self.respondPage(session, status: 431,
                                     title: tr("请求头过大"))
                    return
                }
            }
            if error != nil || isComplete {
                self.finish(session)
                return
            }
            self.receiveHeader(session)
        }
    }

    private static func headerEndRange(in data: Data) -> Range<Int>? {
        let crlf = data.range(of: Data([13, 10, 13, 10]))
        let lf = data.range(of: Data([10, 10]))
        switch (crlf, lf) {
        case let (crlf?, lf?): return crlf.lowerBound <= lf.lowerBound ? crlf : lf
        case let (crlf?, nil): return crlf
        case let (nil, lf?): return lf
        case (nil, nil): return nil
        }
    }

    private struct ParsedRequest {
        var method: String
        var target: String
        var headers: [(name: String, value: String)]

        func header(_ name: String) -> String? {
            headers.first { $0.name.caseInsensitiveCompare(name) == .orderedSame }?.value
        }
    }

    private static func parseRequest(_ headerData: Data) -> ParsedRequest? {
        let text = String(decoding: headerData, as: UTF8.self)
        var lines = text.split(separator: "\n", omittingEmptySubsequences: false)
            .map { $0.hasSuffix("\r") ? String($0.dropLast()) : String($0) }
        guard !lines.isEmpty else { return nil }
        let requestLine = lines.removeFirst()
        let parts = requestLine.split(separator: " ", maxSplits: 2, omittingEmptySubsequences: true)
        guard parts.count >= 2 else { return nil }
        var headers: [(name: String, value: String)] = []
        for line in lines where !line.isEmpty {
            guard let colon = line.firstIndex(of: ":") else { continue }
            let name = String(line[..<colon]).trimmingCharacters(in: .whitespaces)
            let value = String(line[line.index(after: colon)...])
                .trimmingCharacters(in: .whitespaces)
            if !name.isEmpty { headers.append((name, value)) }
        }
        return ParsedRequest(method: String(parts[0]).uppercased(),
                             target: String(parts[1]),
                             headers: headers)
    }

    private func handleHeader(_ session: Session, headerData: Data, rest: Data) {
        guard let request = Self.parseRequest(headerData) else {
            respondPage(session, status: 400, title: tr("请求无效"))
            return
        }
        switch session.kind {
        case .hook:
            handleHook(session, request: request)
        case .proxy:
            handleProxy(session, request: request, rest: rest)
        }
    }

    // MARK: Hook server routes (queue)

    private func handleHook(_ session: Session, request: ParsedRequest) {
        guard request.method == "GET" else {
            respondPage(session, status: 404, title: tr("未找到"))
            return
        }
        switch Self.path(ofTarget: request.target) {
        case "/1":
            // 带毫秒时间戳穿透微信 webview 缓存。
            let random = Int64(Date().timeIntervalSince1970 * 1000)
            respondRedirect(
                session,
                location: "http://\(WahlapCaptureStore.proxyAddress):\(WahlapCaptureStore.hookPort)/auth/chunithm?random=\(random)"
            )
        case "/auth/chunithm":
            if isHookingActive || authRequestInFlight {
                respondPage(session, status: 202,
                            title: tr("查分进程已开始，请耐心等待"))
                return
            }
            authRequestInFlight = true
            let requestAuthUrl = self.requestAuthUrl
            Task { [weak self, weak session] in
                let authUrl = await requestAuthUrl()
                guard let self else { return }
                self.queue.async { [weak session] in
                    self.authRequestInFlight = false
                    guard !self.stopped, let session, !session.finished else { return }
                    if let authUrl, Self.isValidRedirectLocation(authUrl) {
                        // 成功拿到授权链接后才置 hooking，失败可重试。
                        self.beginHooking()
                        self.respondRedirect(session, location: authUrl)
                    } else {
                        self.onProblem(tr("授权链接获取失败，请重试。"))
                        self.respondPage(session, status: 502,
                                         title: tr("授权链接获取失败，请重试。"))
                    }
                }
            }
        default:
            respondPage(session, status: 404, title: tr("未找到"))
        }
    }

    /// 请求目标可能是相对路径，也可能是经代理转发的绝对 URI。
    private static func path(ofTarget target: String) -> String {
        if target.contains("://"), let components = URLComponents(string: target) {
            return components.path.isEmpty ? "/" : components.path
        }
        let path = target.split(separator: "?", maxSplits: 1).first.map(String.init) ?? target
        return path.isEmpty ? "/" : path
    }

    /// 防止授权链接里混入空白/换行造成响应头注入。
    private static func isValidRedirectLocation(_ url: String) -> Bool {
        guard url.rangeOfCharacter(from: .whitespacesAndNewlines) == nil,
              let components = URLComponents(string: url),
              let scheme = components.scheme?.lowercased(),
              scheme == "http" || scheme == "https",
              components.host != nil else {
            return false
        }
        return true
    }

    // MARK: Capture proxy (queue)

    private func handleProxy(_ session: Session, request: ParsedRequest, rest: Data) {
        if request.method == "CONNECT" {
            guard let authority = Self.parseAuthority(request.target, defaultPort: 443) else {
                respondPage(session, status: 400, title: tr("请求无效"))
                return
            }
            guard !isProxyLoop(host: authority.host, port: authority.port) else {
                respondPage(session, status: 400, title: tr("请求无效"))
                return
            }
            session.isConnectTunnel = true
            session.initialRemoteData = rest
            connectRemote(session, host: authority.host, port: authority.port)
            return
        }

        // 明文 HTTP：绝对 URI 形式为主，兼容 origin-form + Host 头。
        let host: String
        let port: Int
        let pathWithQuery: String
        let fullUrl: String
        if request.target.contains("://"),
           let components = URLComponents(string: request.target),
           let targetHost = components.host {
            guard components.scheme?.lowercased() == "http" else {
                respondPage(session, status: 400, title: tr("请求无效"))
                return
            }
            host = targetHost
            port = components.port ?? 80
            let path = components.percentEncodedPath.isEmpty ? "/" : components.percentEncodedPath
            pathWithQuery = components.percentEncodedQuery.map { "\(path)?\($0)" } ?? path
            fullUrl = request.target
        } else if let hostHeader = request.header("Host"),
                  let authority = Self.parseAuthority(hostHeader, defaultPort: 80) {
            host = authority.host
            port = authority.port
            pathWithQuery = request.target.isEmpty ? "/" : request.target
            fullUrl = "http://\(hostHeader)\(pathWithQuery)"
        } else {
            respondPage(session, status: 400, title: tr("请求无效"))
            return
        }

        // 命中 OAuth 回跳：捕获完整 URL，不转发给真实服务器。
        let path = Self.path(ofTarget: fullUrl)
        if host.caseInsensitiveCompare(Self.captureHost) == .orderedSame,
           path.contains(Self.capturePathMarker),
           captureArmed {
            captureArmed = false
            clearHookingLocked()
            onCaptured(fullUrl)
            respondPage(session, status: 202,
                        title: tr("登录信息已获取"),
                        message: tr("可关闭该窗口并切回应用等待分数上传。"))
            return
        }

        guard !isProxyLoop(host: host, port: port) else {
            respondPage(session, status: 400, title: tr("请求无效"))
            return
        }

        // 其余明文 HTTP 转发：请求行绝对 URI 改相对路径，补/修正 Host，
        // 去掉 Proxy-* 头，Connection: close 让对端响应后主动断开。
        var head = "\(request.method) \(pathWithQuery) HTTP/1.1\r\n"
        head += "Host: \(Self.hostHeaderValue(host: host, port: port))\r\n"
        for header in request.headers {
            let name = header.name.lowercased()
            if name == "host" || name == "connection" || name.hasPrefix("proxy-") {
                continue
            }
            head += "\(header.name): \(header.value)\r\n"
        }
        head += "Connection: close\r\n\r\n"
        session.isConnectTunnel = false
        session.initialRemoteData = Data(head.utf8) + rest
        connectRemote(session, host: host, port: port)
    }

    private func isProxyLoop(host: String, port: Int) -> Bool {
        let normalized = host.lowercased()
        let isLoopback = normalized == "127.0.0.1" || normalized == "localhost" || normalized == "::1"
        return isLoopback && port == Int(WahlapCaptureStore.proxyPort)
    }

    /// 解析 `host:port` / `[ipv6]:port` / 裸 host。
    private static func parseAuthority(_ authority: String,
                                       defaultPort: Int) -> (host: String, port: Int)? {
        let trimmed = authority.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty,
              trimmed.rangeOfCharacter(from: .whitespacesAndNewlines) == nil,
              !trimmed.contains("/") else {
            return nil
        }
        var host = trimmed
        var port = defaultPort
        if trimmed.hasPrefix("[") {
            guard let close = trimmed.firstIndex(of: "]") else { return nil }
            host = String(trimmed[trimmed.index(after: trimmed.startIndex)..<close])
            let remainder = trimmed[trimmed.index(after: close)...]
            if remainder.hasPrefix(":") {
                guard let parsed = Int(remainder.dropFirst()) else { return nil }
                port = parsed
            } else if !remainder.isEmpty {
                return nil
            }
        } else if let colon = trimmed.lastIndex(of: ":"),
                  trimmed[..<colon].contains(":") == false {
            let portText = trimmed[trimmed.index(after: colon)...]
            guard let parsed = Int(portText) else { return nil }
            host = String(trimmed[..<colon])
            port = parsed
        }
        guard !host.isEmpty, (1...65535).contains(port) else { return nil }
        return (host, port)
    }

    private static func hostHeaderValue(host: String, port: Int) -> String {
        let bracketed = host.contains(":") ? "[\(host)]" : host
        return port == 80 ? bracketed : "\(bracketed):\(port)"
    }

    // MARK: Remote connection & pumping (queue)

    private func connectRemote(_ session: Session, host: String, port: Int) {
        guard let nwPort = NWEndpoint.Port(rawValue: UInt16(port)) else {
            respondPage(session, status: 400, title: tr("请求无效"))
            return
        }
        let remote = NWConnection(host: NWEndpoint.Host(host), port: nwPort, using: .tcp)
        session.remote = remote
        remote.stateUpdateHandler = { [weak self, weak session] state in
            guard let self, let session, !session.finished else { return }
            switch state {
            case .ready:
                guard !session.tunnelReady else { return }
                session.tunnelReady = true
                session.connectTimeout?.cancel()
                session.connectTimeout = nil
                self.remoteDidConnect(session)
            case .failed:
                session.connectTimeout?.cancel()
                session.connectTimeout = nil
                if session.tunnelReady {
                    self.finish(session)
                } else {
                    self.respondPage(session, status: 502, title: tr("连接目标服务器失败"))
                }
            case .cancelled:
                break
            default:
                break
            }
        }
        let timeout = DispatchWorkItem { [weak self, weak session] in
            guard let self, let session, !session.finished, !session.tunnelReady else { return }
            self.respondPage(session, status: 504, title: tr("连接目标服务器超时"))
        }
        session.connectTimeout = timeout
        queue.asyncAfter(deadline: .now() + Self.connectTimeout, execute: timeout)
        remote.start(queue: queue)
    }

    private func remoteDidConnect(_ session: Session) {
        guard let remote = session.remote else {
            finish(session)
            return
        }
        let initial = session.initialRemoteData
        session.initialRemoteData = Data()
        if session.isConnectTunnel {
            // 先回 200 再透传（rest 里可能已有提前到达的字节）。
            let established = Data("HTTP/1.1 200 Connection Established\r\n\r\n".utf8)
            session.client.send(content: established, contentContext: .defaultMessage,
                                isComplete: false,
                                completion: .contentProcessed { [weak self, weak session] error in
                guard let self, let session, !session.finished else { return }
                guard error == nil else {
                    self.finish(session)
                    return
                }
                self.sendInitialAndPump(session, remote: remote, initial: initial)
            })
        } else {
            sendInitialAndPump(session, remote: remote, initial: initial)
        }
    }

    private func sendInitialAndPump(_ session: Session, remote: NWConnection, initial: Data) {
        guard !initial.isEmpty else {
            pumpClientToRemote(session)
            pumpRemoteToClient(session)
            return
        }
        remote.send(content: initial, contentContext: .defaultMessage, isComplete: false,
                    completion: .contentProcessed { [weak self, weak session] error in
            guard let self, let session, !session.finished else { return }
            guard error == nil else {
                self.finish(session)
                return
            }
            self.pumpClientToRemote(session)
            self.pumpRemoteToClient(session)
        })
    }

    /// 双向透传。每次 receive 后等 send 完成再读下一块，形成天然背压；
    /// 一端 EOF 时向另一端发 FIN（半关闭），不立即掐断反方向数据。
    private func pumpClientToRemote(_ session: Session) {
        session.client.receive(minimumIncompleteLength: 1,
                               maximumLength: 64 * 1024) { [weak self, weak session] data, _, isComplete, error in
            guard let self, let session, !session.finished, let remote = session.remote else { return }
            if error != nil {
                self.finish(session)
                return
            }
            if let data, !data.isEmpty {
                remote.send(content: data, contentContext: .defaultMessage,
                            isComplete: isComplete,
                            completion: .contentProcessed { [weak self, weak session] sendError in
                    guard let self, let session, !session.finished else { return }
                    if sendError != nil {
                        self.finish(session)
                    } else if isComplete {
                        session.clientEOF = true
                        self.checkTunnelEnd(session)
                    } else {
                        self.pumpClientToRemote(session)
                    }
                })
            } else if isComplete {
                session.clientEOF = true
                self.halfClose(remote)
                self.checkTunnelEnd(session)
            } else {
                self.pumpClientToRemote(session)
            }
        }
    }

    private func pumpRemoteToClient(_ session: Session) {
        guard let remote = session.remote else { return }
        remote.receive(minimumIncompleteLength: 1,
                       maximumLength: 64 * 1024) { [weak self, weak session] data, _, isComplete, error in
            guard let self, let session, !session.finished else { return }
            if error != nil {
                self.finish(session)
                return
            }
            if let data, !data.isEmpty {
                session.client.send(content: data, contentContext: .defaultMessage,
                                    isComplete: isComplete,
                                    completion: .contentProcessed { [weak self, weak session] sendError in
                    guard let self, let session, !session.finished else { return }
                    if sendError != nil {
                        self.finish(session)
                    } else if isComplete {
                        session.remoteEOF = true
                        self.checkTunnelEnd(session)
                    } else {
                        self.pumpRemoteToClient(session)
                    }
                })
            } else if isComplete {
                session.remoteEOF = true
                self.halfClose(session.client)
                self.checkTunnelEnd(session)
            } else {
                self.pumpRemoteToClient(session)
            }
        }
    }

    private func halfClose(_ connection: NWConnection) {
        connection.send(content: nil, contentContext: .defaultMessage, isComplete: true,
                        completion: .contentProcessed { _ in })
    }

    private func checkTunnelEnd(_ session: Session) {
        if session.clientEOF && session.remoteEOF {
            finish(session)
            return
        }
        // 明文转发是一请求一连接：响应读完（remote EOF）后给客户端短暂
        // 时间读完并主动断开，超时则回收，避免连接挂死。
        if !session.isConnectTunnel, session.remoteEOF, session.endGrace == nil {
            let work = DispatchWorkItem { [weak self, weak session] in
                guard let self, let session else { return }
                self.finish(session)
            }
            session.endGrace = work
            queue.asyncAfter(deadline: .now() + 2, execute: work)
        }
    }

    private func finish(_ session: Session) {
        guard !session.finished else { return }
        session.finished = true
        session.headerTimeout?.cancel()
        session.connectTimeout?.cancel()
        session.endGrace?.cancel()
        session.client.stateUpdateHandler = nil
        session.client.cancel()
        session.remote?.stateUpdateHandler = nil
        session.remote?.cancel()
        session.remote = nil
        sessions.removeValue(forKey: session.id)
    }

    // MARK: Responses (queue)

    private func respondRedirect(_ session: Session, location: String) {
        respond(session, status: 302, reason: "Found",
                headers: [
                    ("Location", location),
                    ("Cache-Control", "no-cache, no-store, must-revalidate"),
                    ("Pragma", "no-cache"),
                    ("Expires", "0"),
                ],
                body: Data())
    }

    private func respondPage(_ session: Session, status: Int, title: String, message: String? = nil) {
        let reason: String
        switch status {
        case 202: reason = "Accepted"
        case 400: reason = "Bad Request"
        case 404: reason = "Not Found"
        case 431: reason = "Request Header Fields Too Large"
        case 502: reason = "Bad Gateway"
        case 504: reason = "Gateway Timeout"
        default: reason = "OK"
        }
        let detail = message.map { "<p>\(Self.escapeHtml($0))</p>" } ?? ""
        let html = """
        <!DOCTYPE html><html><head><meta charset="utf-8">\
        <meta name="viewport" content="width=device-width, initial-scale=1">\
        <title>\(Self.escapeHtml(title))</title></head>\
        <body><h1>\(Self.escapeHtml(title))</h1>\(detail)</body></html>
        """
        respond(session, status: status, reason: reason,
                headers: [("Content-Type", "text/html; charset=utf-8")],
                body: Data(html.utf8))
    }

    private func respond(_ session: Session, status: Int, reason: String,
                         headers: [(String, String)], body: Data) {
        guard !session.finished else { return }
        var head = "HTTP/1.1 \(status) \(reason)\r\n"
        for (name, value) in headers {
            head += "\(name): \(value)\r\n"
        }
        head += "Content-Length: \(body.count)\r\n"
        head += "Connection: close\r\n\r\n"
        session.client.send(content: Data(head.utf8) + body,
                            contentContext: .defaultMessage, isComplete: true,
                            completion: .contentProcessed { [weak self, weak session] _ in
            guard let self, let session else { return }
            self.finish(session)
        })
    }

    private static func escapeHtml(_ text: String) -> String {
        text.replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;")
    }

    // MARK: Session

    /// 单个客户端连接。只在引擎 queue 上访问（队列 confinement）。
    private final class Session: @unchecked Sendable {
        let id = UUID()
        let kind: ListenerKind
        let client: NWConnection
        var remote: NWConnection?
        var buffer = Data()
        var headerHandled = false
        var finished = false
        var isConnectTunnel = false
        var tunnelReady = false
        var initialRemoteData = Data()
        var clientEOF = false
        var remoteEOF = false
        var headerTimeout: DispatchWorkItem?
        var connectTimeout: DispatchWorkItem?
        var endGrace: DispatchWorkItem?

        init(kind: ListenerKind, client: NWConnection) {
            self.kind = kind
            self.client = client
        }
    }
}
