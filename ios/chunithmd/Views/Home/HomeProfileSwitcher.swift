import Shared
import SwiftUI

struct HomeProfileSwitcher<Content: View>: View {
    let onEdit: () -> Void
    @ViewBuilder var content: Content

    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var source: PersonalSnapshot.Profile?
    @State private var sourceRating: Double?
    @State private var selection: PersonalSnapshot.Profile?
    @State private var selectionOffset: CGSize = .zero
    @State private var selectionAttempt: UUID?
    @State private var isClosing = false
    @State private var reveal: CGFloat = 0
    @State private var flight: CGFloat = 0
    @State private var didFinishFlight = false
    @State private var didCommitSelection = false
    @State private var longPressFeedback = false
    @State private var errorMessage: String?
    @State private var drag = HomeProfileSwitcherDrag()
    @GestureState private var isHolding = false

    private var profiles: [PersonalSnapshot.Profile] { personal.snapshot.profiles }
    private var activeProfile: PersonalSnapshot.Profile? { personal.snapshot.activeProfile }

    var body: some View {
        let card = HomeProfileCard(
            profile: activeProfile,
            rating: personal.rating,
            action: edit,
            switchAction: switchAction
        )
        let selectionRating = selection?.id == activeProfile?.id ? personal.rating : nil
        let dashboard = ScrollView(.vertical) {
            VStack(spacing: 16) {
                card
                    .simultaneousGesture(switcherGesture, isEnabled: canSwitch)
                    .onGeometryChange(for: CGRect.self) { proxy in
                        proxy.frame(in: .named(HomeProfileSwitcherDrag.coordinateSpace))
                    } action: { drag.sourceFrame = $0 }
                    .anchorPreference(key: HomeProfileCardAnchor.self, value: .bounds) { Optional($0) }
                content
            }
            .padding(16)
        }
        return dashboard
            .scrollDisabled(source != nil)
            .accessibilityHidden(source != nil)
            .overlayPreferenceValue(HomeProfileCardAnchor.self) { anchor in
                if let anchor, let source {
                    GeometryReader { proxy in
                        HomeProfileSwitcherOverlay(
                            source: source,
                            sourceRating: sourceRating,
                            selection: selection,
                            selectionRating: selectionRating,
                            options: profiles.filter { $0.id != source.id },
                            cardFrame: proxy[anchor],
                            viewport: proxy.size,
                            selectionOffset: selectionOffset,
                            isClosing: isClosing,
                            reveal: reveal,
                            flight: flight,
                            errorMessage: errorMessage,
                            drag: drag,
                            onAppear: expand,
                            onClose: close,
                            onSelect: select,
                            onFlightAppear: fly
                        )
                    }
                    .transition(.identity)
                }
            }
            .coordinateSpace(.named(HomeProfileSwitcherDrag.coordinateSpace))
            .onChange(of: isHolding) { _, isHolding in
                if !isHolding { drag.setLocation(nil) }
            }
            .onChange(of: activeProfile?.id) { _, id in
                if let source, id != source.id, id != selection?.id { close() }
            }
            .sensoryFeedback(.impact(weight: .medium), trigger: longPressFeedback)
            .onDisappear(perform: reset)
    }

    private var canSwitch: Bool { activeProfile != nil && profiles.count > 1 }

    private var switchAction: (() -> Void)? {
        guard canSwitch else { return nil }
        return { open() }
    }

    private var switcherGesture: some Gesture {
        LongPressGesture()
            .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named(HomeProfileSwitcherDrag.coordinateSpace)))
            .updating($isHolding) { value, isHolding, _ in
                if case .second(true, _) = value { isHolding = true }
            }
            .onChanged { value in
                guard case .second(true, let movement) = value, !isClosing else { return }
                open(playsHaptic: true)
                drag.setLocation(movement?.location)
            }
            .onEnded { value in
                drag.setLocation(nil)
                guard case .second(true, let movement?) = value, source != nil, !isClosing else { return }
                releaseDrag(at: movement.location)
            }
    }

    private func edit() {
        guard source == nil else { return }
        onEdit()
    }

    private func open(playsHaptic: Bool = false) {
        guard source == nil, canSwitch, !personal.isSwitchingProfile, let activeProfile else { return }
        sourceRating = personal.rating
        source = activeProfile
        if playsHaptic { longPressFeedback.toggle() }
    }

    private func expand(_ opensAbove: Bool) {
        guard !isClosing else { return }
        let animation: Animation = reduceMotion || opensAbove
            ? .easeOut(duration: 0.2)
            : .spring(duration: 0.36, bounce: 0.16)
        withAnimation(animation) { reveal = 1 }
    }

    private func close() {
        guard source != nil, !isClosing else { return }
        isClosing = true
        withAnimation(.easeInOut(duration: reduceMotion ? 0.14 : 0.22)) {
            reveal = 0
        } completion: {
            reset()
        }
    }

    private func releaseDrag(at point: CGPoint) {
        switch drag.destination(at: point) {
        case .source:
            break
        case .option(let id):
            guard let profile = profiles.first(where: { $0.id == id }) else {
                close()
                return
            }
            select(profile)
        case .outside:
            close()
        }
    }

    private func select(_ profile: PersonalSnapshot.Profile) {
        guard !isClosing, !personal.isSwitchingProfile, let offset = drag.flightOffset(for: profile.id) else { return }
        let attempt = UUID()
        withTransaction(Transaction(animation: nil)) {
            errorMessage = nil
            isClosing = true
            selectionAttempt = attempt
            selectionOffset = offset
            selection = profile
        }
        // A committed user action must finish even if the user leaves Home during the flight.
        Task {
            do {
                try await personal.activateProfile(id: profile.id, catalog: catalog)
                guard selectionAttempt == attempt else { return }
                didCommitSelection = true
                if didFinishFlight { reset() }
            } catch {
                guard selectionAttempt == attempt else {
                    personal.error = error.localizedDescription
                    return
                }
                if activeProfile?.id == source?.id {
                    withTransaction(Transaction(animation: nil)) {
                        selection = nil
                        selectionAttempt = nil
                        selectionOffset = .zero
                        flight = 0
                        reveal = 1
                        isClosing = false
                        didFinishFlight = false
                        didCommitSelection = false
                        errorMessage = error.localizedDescription
                    }
                } else {
                    reset()
                    personal.error = error.localizedDescription
                }
            }
        }
    }

    private func fly() {
        guard let attempt = selectionAttempt else { return }
        withAnimation(.easeInOut(duration: reduceMotion ? 0.14 : 0.20)) { reveal = 0 }
        withAnimation(.easeInOut(duration: reduceMotion ? 0.15 : 0.22)) {
            flight = 1
        } completion: {
            guard selectionAttempt == attempt else { return }
            didFinishFlight = true
            if didCommitSelection { reset() }
        }
    }

    private func reset() {
        drag.reset()
        source = nil
        sourceRating = nil
        selection = nil
        selectionAttempt = nil
        selectionOffset = .zero
        reveal = 0
        flight = 0
        didFinishFlight = false
        didCommitSelection = false
        isClosing = false
        errorMessage = nil
    }
}
