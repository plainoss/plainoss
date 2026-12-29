import SwiftUI
import SpeedometerCore
import UIKit

struct HudView: View {
    let store: SpeedStore
    let onExit: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var mirrored = true
    @State private var showControls = false
    @State private var savedBrightness: CGFloat?
    @State private var showHint = false
    @State private var flipToast: String?
    @State private var toastTask: Task<Void, Never>?
    @State private var controlsTask: Task<Void, Never>?
    @State private var hintTask: Task<Void, Never>?

    private var state: SpeedState { store.state }
    private var speedText: String {
        state.displaySpeed.map(String.init) ?? SpeedFormatting.blank
    }

    private var scale: GaugeScale {
        GaugeScale.forSpeeds(
            unit: state.settings.unit,
            recentMaxMps: max(state.recent.peakMps, state.tripStats.maxMps),
            limitMps: state.settings.limitMps
        )
    }

    private var digitColor: Color {
        if state.alert.over && !state.dimmed { return palette.red }
        if state.dimmed { return palette.dim }
        return store.prefs.hudBoost ? Color.white : palette.ink
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            VStack(spacing: 12) {
                Text(speedText)
                    .font(.system(size: 168, weight: .semibold).monospacedDigit())
                    .minimumScaleFactor(0.35)
                    .lineLimit(1)
                    .foregroundStyle(digitColor)
                Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                    .font(.title2.weight(.semibold))
                    .tracking(2)
                    .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : palette.amber)

                hudSpeedBar
                    .frame(maxWidth: 260)
                    .padding(.top, 8)
            }
            .padding(24)
            .scaleEffect(x: mirrored ? -1 : 1, y: 1)

            // Bottom hint (first open) or flip toast
            VStack {
                Spacer()
                if let flipToast {
                    Text(flipToast)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(palette.ink)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(palette.surface2.opacity(0.92), in: Capsule())
                        .transition(.opacity)
                        .padding(.bottom, 82)
                } else if showHint {
                    VStack(spacing: 4) {
                        Text(L10n.string("hud_hint_title", default: "Digits are mirrored so they read correctly in the glass"))
                            .font(.footnote.weight(.semibold))
                            .foregroundStyle(palette.ink)
                        Text(L10n.string("hud_hint_text", default: "Lay the phone flat under the windshield · double-tap to un-mirror"))
                            .font(.caption)
                            .foregroundStyle(palette.muted)
                    }
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(palette.surface2.opacity(0.92), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .padding(.horizontal, 24)
                    .padding(.bottom, 82)
                    .transition(.opacity)
                }
            }

            // Bottom controls with subtle resting alpha when hidden
            VStack {
                Spacer()
                HStack {
                    Button {
                        toggleMirror()
                    } label: {
                        Label(
                            mirrored
                                ? L10n.string("hud_mirror_on", default: "Mirror: on")
                                : L10n.string("hud_mirror_off", default: "Mirror: off"),
                            systemImage: "arrow.left.and.right.righttriangle.left.righttriangle.right"
                        )
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 16)
                        .frame(minHeight: 44)
                        .background(
                            (mirrored && showControls) ? palette.amber : palette.surface2,
                            in: Capsule()
                        )
                        .overlay(
                            Capsule().strokeBorder(
                                mirrored ? palette.amber.opacity(showControls ? 0 : 0.65) : palette.line,
                                lineWidth: 1
                            )
                        )
                        .foregroundStyle(
                            mirrored
                                ? (showControls ? palette.onAmber : palette.amber)
                                : palette.ink
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L10n.string("hud_mirror", default: "Mirror digits"))
                    .accessibilityIdentifier("hud_mirror_button")

                    Spacer()

                    Button(action: onExit) {
                        Label(L10n.string("hud_exit", default: "Exit HUD"), systemImage: "xmark")
                            .font(.subheadline.weight(.semibold))
                            .padding(.horizontal, 16)
                            .frame(minHeight: 44)
                            .background(palette.surface2, in: Capsule())
                            .overlay(Capsule().strokeBorder(palette.line, lineWidth: 1))
                            .foregroundStyle(palette.ink)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("hud_exit_button")
                }
                .padding(.horizontal, 24)
                .padding(.bottom, 22)
                .opacity(showControls ? 1.0 : 0.42)
                .animation(.easeInOut(duration: 0.2), value: showControls)
            }
        }
        .contentShape(Rectangle())
        .statusBarHidden(true)
        .onTapGesture(count: 2) {
            toggleMirror()
        }
        .onTapGesture {
            revealControls()
        }
        .accessibilityHint(L10n.string("hud_area_description", default: "Windshield HUD. Tap to show controls."))
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            applyBrightnessBoostIfNeeded()
            if !store.prefs.hudHintSeen {
                store.prefs.hudHintSeen = true
                showHint = true
                hintTask?.cancel()
                hintTask = Task { @MainActor in
                    try? await Task.sleep(for: .seconds(4.0))
                    guard !Task.isCancelled else { return }
                    withAnimation { showHint = false }
                }
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            switch newPhase {
            case .active:
                UIApplication.shared.isIdleTimerDisabled = true
                applyBrightnessBoostIfNeeded()
            case .background:
                UIApplication.shared.isIdleTimerDisabled = false
                restoreBrightness()
            default:
                break
            }
        }
        .onDisappear {
            toastTask?.cancel()
            controlsTask?.cancel()
            hintTask?.cancel()
            UIApplication.shared.isIdleTimerDisabled = store.prefs.keepScreenOn
            restoreBrightness()
        }
        .preferredColorScheme(.dark)
    }

    private var hudSpeedBar: some View {
        let currentScale = scale
        let fraction = state.displaySpeedMps.map { currentScale.fraction($0) } ?? 0.0
        let limitFrac = state.settings.limitMps.map { currentScale.fraction($0) }
        let barColor: Color = (state.alert.over && !state.dimmed)
            ? palette.red
            : (state.dimmed ? palette.dim : palette.amber)

        return GeometryReader { barGeo in
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(palette.track)
                    .frame(height: 6)
                Capsule()
                    .fill(barColor)
                    .frame(width: max(0, barGeo.size.width * fraction), height: 6)
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: fraction)
                if let limitFrac {
                    RoundedRectangle(cornerRadius: 1.5)
                        .fill(palette.ink)
                        .frame(width: 3, height: 14)
                        .offset(x: max(0, min(barGeo.size.width - 3, barGeo.size.width * limitFrac - 1.5)))
                }
            }
            .frame(height: 14)
        }
        .frame(height: 14)
        .accessibilityHidden(true)
    }

    private func revealControls() {
        withAnimation(.easeInOut(duration: 0.2)) {
            showControls = true
        }
        controlsTask?.cancel()
        controlsTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(3.0))
            guard !Task.isCancelled else { return }
            withAnimation(.easeInOut(duration: 0.35)) {
                showControls = false
            }
        }
    }

    private func toggleMirror() {
        withAnimation(.easeInOut(duration: 0.2)) {
            mirrored.toggle()
        }
        revealControls()
        let message = mirrored
            ? L10n.string("hud_mirrored", default: "Mirrored for the windshield")
            : L10n.string("hud_unmirrored", default: "Mirror off · for reading directly")
        showHint = false
        withAnimation(.easeInOut(duration: 0.15)) {
            flipToast = message
        }
        toastTask?.cancel()
        toastTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(1.8))
            guard !Task.isCancelled else { return }
            withAnimation(.easeInOut(duration: 0.2)) {
                flipToast = nil
            }
        }
    }

    private func applyBrightnessBoostIfNeeded() {
        guard store.prefs.hudBoost, let screen = activeScreen() else { return }
        if savedBrightness == nil {
            savedBrightness = screen.brightness
        }
        screen.brightness = 1.0
    }

    private func restoreBrightness() {
        if let savedBrightness, let screen = activeScreen() {
            screen.brightness = savedBrightness
        }
        savedBrightness = nil
    }

    private func activeScreen() -> UIScreen? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first?.screen
    }
}
