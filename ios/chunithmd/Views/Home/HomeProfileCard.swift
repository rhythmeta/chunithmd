import SwiftUI

struct HomeProfileCard: View {
    enum Accessory {
        case disclosure
        case current
        case switchProfile
        case switchButtonSpace
        case none
    }

    let profile: PersonalSnapshot.Profile?
    let rating: Double?
    var action: (() -> Void)?
    var accessory: Accessory = .disclosure
    var switchAction: (() -> Void)?
    var isHeldByDrag = false
    var expansion: CGFloat = 1
    var shadowOpacity = 0.02

    var body: some View {
        let avatar = profile.flatMap { profile in
            UIImage(data: Data(profile.avatar.map { UInt8(bitPattern: $0) }))
        }
        let visibleAccessory = switchAction != nil ? Accessory.switchButtonSpace : accessory

        Group {
            if let action {
                Button(action: action) {
                    HomeProfileCardContents(
                        profile: profile,
                        avatar: avatar,
                        rating: rating,
                        accessory: visibleAccessory,
                        expansion: expansion,
                        shadowOpacity: shadowOpacity
                    )
                }
                .buttonStyle(HomeProfileCardPressStyle(isHeldByDrag: isHeldByDrag))
                .accessibilityIdentifier(accessory == .disclosure ? "home-profile" : "home-profile-" + (profile?.id ?? ""))
            } else {
                HomeProfileCardContents(
                    profile: profile,
                    avatar: avatar,
                    rating: rating,
                    accessory: accessory == .disclosure ? .none : accessory,
                    expansion: expansion,
                    shadowOpacity: shadowOpacity
                )
            }
        }
        .overlay(alignment: .trailing) {
            if let switchAction {
                Button(action: switchAction) {
                    Label {
                        Text(tr("切换档案"))
                    } icon: {
                        Image(systemName: "arrow.up.arrow.down")
                    }
                    .labelStyle(.iconOnly)
                    .foregroundStyle(.secondary)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .padding(.trailing, 16)
            }
        }
    }
}
