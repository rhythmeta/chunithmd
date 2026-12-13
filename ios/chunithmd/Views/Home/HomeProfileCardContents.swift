import SwiftUI

@Animatable
struct HomeProfileCardContents: View {
    @AnimatableIgnored var profile: PersonalSnapshot.Profile?
    @AnimatableIgnored var avatar: UIImage?
    @AnimatableIgnored var rating: Double?
    @AnimatableIgnored var accessory: HomeProfileCard.Accessory
    var expansion: CGFloat
    var shadowOpacity: Double

    @AnimatableIgnored @Environment(\.isProfileCardPressed) private var isPressed

    var body: some View {
        let avatarSize = 40 + 20 * expansion
        let inset = 12 + 4 * expansion

        HStack(spacing: inset) {
            ProfileAvatarView(image: avatar)
                .frame(width: avatarSize, height: avatarSize)
            .accessibilityHidden(true)
            .overlay(alignment: .bottomTrailing) {
                if let rating {
                    HomeProfileCardRatingBadge(rating: rating)
                        .offset(x: 4, y: 4)
                }
            }

            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 6) {
                    Text(profile?.name ?? tr("我的档案"))
                        .font(.headline)
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                        .layoutPriority(1)

                    if let profile {
                        ScoreTintBadge(
                            text: AppTheme.serverName(profile.server),
                            tint: AnyShapeStyle(AppTheme.serverColor(profile.server)),
                            font: .caption2.bold()
                        )
                    }
                }

                if let plate = profile?.title, !plate.allSatisfy(\.isWhitespace) {
                    Text(plate)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .padding(.top, 4)
                } else if accessory != .none {
                    ProfileCardEditHintLayout(expansion: expansion) {
                        Text(tr("点击编辑"))
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                            .padding(.top, 4)
                    }
                    .clipped()
                    .opacity(expansion)
                    .accessibilityHidden(expansion <= 0)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            switch accessory {
            case .current:
                Image(systemName: "checkmark")
                    .foregroundStyle(Color.accentColor)
                    .frame(width: 44)
                    .accessibilityLabel(Text(tr("当前档案")))
            case .switchProfile:
                Image(systemName: "arrow.up.arrow.down")
                    .foregroundStyle(.secondary)
                    .frame(width: 44)
                    .accessibilityHidden(true)
            case .switchButtonSpace:
                Color.clear.frame(width: 44, height: 1)
                    .accessibilityHidden(true)
            case .disclosure:
                Image(systemName: "chevron.right")
                    .font(.footnote.bold())
                    .foregroundStyle(.secondary.opacity(0.3))
                    .accessibilityHidden(true)
            case .none:
                EmptyView()
            }
        }
        .padding(inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            RoundedRectangle(cornerRadius: 28)
                .fill(AppTheme.surface)
                .shadow(color: .black.opacity(shadowOpacity), radius: 8, x: 0, y: 4)
                .overlay {
                    RoundedRectangle(cornerRadius: 28)
                        .fill(.primary.opacity(isPressed ? 0.08 : 0))
                }
        }
        .overlay {
            RoundedRectangle(cornerRadius: 28).strokeBorder(.primary.opacity(0.05), lineWidth: 1)
                .allowsHitTesting(false)
        }
        .contentShape(.rect(cornerRadius: 28))
    }

}
