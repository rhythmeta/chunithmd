import SwiftUI
import UIKit

/// 华立（Wahlap）微信授权捕获的设置区块，供 ScoreImportView 放在 List 里。
///
/// iOS 不能在应用内设置系统代理，需要用户手动把 Wi-Fi HTTP 代理指向本机
/// 捕获代理，再在微信打开 hook 链接完成授权；授权回跳经代理时被捕获。
/// 本组件只负责展示与回调，服务启停和同步逻辑由调用方接线。
struct WahlapImportSections: View {
    let isRunning: Bool
    let hasCapturedAuth: Bool
    var isStarting = false
    var busy = false
    var error: String?
    let start: () -> Void
    let stop: () -> Void
    let sync: () -> Void

    @State private var copiedHookLink = false
    @State private var copiedProxyAddress = false

    private var proxyAddressText: String {
        "\(WahlapCaptureStore.proxyAddress):\(WahlapCaptureStore.proxyPort)"
    }

    var body: some View {
        Section {
            HStack {
                ScoreImportIcon(
                    symbol: isRunning ? "antenna.radiowaves.left.and.right" : "antenna.radiowaves.left.and.right.slash",
                    tint: isRunning ? .green : .gray
                )
                Text(isRunning ? tr("捕获服务运行中") : tr("捕获服务未启动"))
                Spacer()
                if hasCapturedAuth {
                    Label(tr("已获取登录信息"), systemImage: "checkmark.circle.fill")
                        .foregroundStyle(.green)
                        .font(.subheadline)
                }
            }
            if isRunning {
                Button(role: .destructive, action: stop) {
                    Label(tr("停止捕获服务"), systemImage: "stop.circle.fill")
                }
                .disabled(busy)
                .accessibilityIdentifier("import-wahlap-stop")
            } else {
                Button(action: start) {
                    HStack {
                        if isStarting { ProgressView() }
                        Label(isStarting ? tr("正在启动…") : tr("启动捕获服务"),
                              systemImage: "play.circle.fill")
                    }
                }
                .disabled(isStarting || busy)
                .accessibilityIdentifier("import-wahlap-start")
            }
            if let error {
                Label(error, systemImage: "xmark.circle.fill")
                    .foregroundStyle(.red)
                    .textSelection(.enabled)
            }
        } header: {
            Text(tr("华立授权捕获"))
        } footer: {
            Text(tr("服务只监听本机 {0}，不会对外开放。", WahlapCaptureStore.proxyAddress))
        }

        Section {
            stepRow(number: 1, text: tr("启动上方捕获服务"))
            VStack(alignment: .leading, spacing: 8) {
                stepRow(number: 2,
                        text: tr("在 Wi-Fi 设置中将 HTTP 代理手动设为 {0}，端口 {1}",
                                 WahlapCaptureStore.proxyAddress,
                                 String(WahlapCaptureStore.proxyPort)))
                copyRow(text: proxyAddressText,
                        buttonTitle: tr("复制代理地址"),
                        copied: copiedProxyAddress,
                        identifier: "import-wahlap-copy-proxy") {
                    copy(proxyAddressText, copied: $copiedProxyAddress)
                }
            }
            VStack(alignment: .leading, spacing: 8) {
                stepRow(number: 3, text: tr("复制下方链接，在微信中打开并完成授权"))
                copyRow(text: WahlapCaptureStore.hookUrl,
                        buttonTitle: tr("复制授权链接"),
                        copied: copiedHookLink,
                        identifier: "import-wahlap-copy-hook") {
                    copy(WahlapCaptureStore.hookUrl, copied: $copiedHookLink)
                }
            }
            stepRow(number: 4, text: tr("授权完成后回到本页，点击同步成绩"))
        } header: {
            Text(tr("操作步骤"))
        } footer: {
            Text(tr("同步完成后，请记得在 Wi-Fi 设置中关闭 HTTP 代理，否则可能影响正常上网。"))
        }

        Section {
            Button(action: sync) {
                HStack {
                    Spacer()
                    if busy { ProgressView() }
                    Label(busy ? tr("正在同步…") : tr("同步成绩"),
                          systemImage: "arrow.triangle.2.circlepath")
                        .bold()
                    Spacer()
                }
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .disabled(!hasCapturedAuth || busy)
            .accessibilityIdentifier("import-wahlap-sync")
        } footer: {
            Text(hasCapturedAuth
                 ? tr("登录信息已获取，可以同步成绩。")
                 : tr("完成微信授权后，这里会变为可同步。"))
        }
    }

    private func stepRow(number: Int, text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text(String(number))
                .font(.footnote.bold())
                .foregroundStyle(.white)
                .frame(width: 22, height: 22)
                .background(Color.accentColor.gradient, in: .circle)
                .accessibilityHidden(true)
            Text(text)
        }
        .padding(.vertical, 2)
    }

    private func copyRow(text: String, buttonTitle: String, copied: Bool,
                         identifier: String, action: @escaping () -> Void) -> some View {
        HStack(spacing: 12) {
            Text(text)
                .font(.callout.monospaced())
                .foregroundStyle(.secondary)
                .textSelection(.enabled)
            Spacer()
            Button(action: action) {
                Label(copied ? tr("已复制") : buttonTitle,
                      systemImage: copied ? "checkmark" : "doc.on.doc")
                    .font(.subheadline)
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            .disabled(!isRunning)
            .accessibilityIdentifier(identifier)
        }
        .padding(.leading, 34)
    }

    private func copy(_ text: String, copied: Binding<Bool>) {
        UIPasteboard.general.string = text
        copied.wrappedValue = true
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2))
            copied.wrappedValue = false
        }
    }
}
