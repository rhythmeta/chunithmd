import SwiftUI

struct ScoreImportHeader: View {
    let provider: String

    private var details: (symbol: String, title: String, summary: String) {
        switch provider {
        case "fish":
            ("fish.fill", tr("水鱼查分器"), tr("授权水鱼账号并导入中二节奏成绩"))
        case "lxns":
            ("snowflake", tr("落雪咖啡屋"), tr("导入至当前档案，已有成绩会保留。"))
        case "wahlap":
            ("antenna.radiowaves.left.and.right", tr("华立（国服）"), tr("通过微信授权捕获导入中二节奏最佳成绩"))
        default:
            ("gamecontroller.fill", "Otogame", tr("仅导入最近四页游玩记录"))
        }
    }

    var body: some View {
        let details = self.details
        HStack(spacing: 16) {
            Image(systemName: details.symbol)
                .font(.system(size: 32, weight: .semibold))
                .foregroundStyle(.tint)
                .frame(width: 48, height: 48)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(details.title).font(.headline)
                Text(details.summary)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(20)
    }
}
