import SwiftUI

extension EnvironmentValues {
    @Entry var isProfileCardPressed = false
}

struct HomeProfileCardPressStyle: ButtonStyle {
    let isHeldByDrag: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .environment(\.isProfileCardPressed, configuration.isPressed || isHeldByDrag)
    }
}
