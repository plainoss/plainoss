import SwiftUI
import SpeedometerCore
import UIKit

struct HudView: View {
    let store: SpeedStore
    let onExit: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.scenePhase) private var scenePhase
    @State private var mirrored = true
    @State private var showControls = false
    @State private var savedBrightness: CGFloat?
    @State private var showHint = false

    private var state: SpeedState { store.state }
    private var speedText: String {
        state.displaySpeed.map(String.init) ?? SpeedFormatting.blank
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            VStack(spacing: 12) {
                Text(speedText)
                    .font(.system(size: 168, weight: .semibold).monospacedDigit())
                    .minimumScaleFactor(0.35)
                    .lineLimit(1)
                    .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : (state.dimmed ? palette.dim : palette.ink))
                Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                    .font(.title2.weight(.semibold))
                    .tracking(2)
                    .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : palette.amber)
            }
            .padding(24)
            .scaleEffect(x: mirrored ? -1 : 1, y: 1)

            if showHint {
                VStack {
                    Spacer()
                    Text(L10n.string("hud_hint_text", default: "Lay the phone flat under the windshield · double-tap to un-mirror"))
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(palette.ink)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(palette.surface2.opacity(0.92), in: Capsule())
                        .padding(.bottom, 40)
                }
                .transition(.opacity)
            }

            if showControls {
                VStack {
                    HStack {
                        Button(action: onExit) {
                            Label(L10n.string("hud_exit", default: "Exit HUD"), systemImage: "xmark")
                                .font(.body.weight(.semibold))
                                .padding(.horizontal, 16)
                                .padding(.vertical, 10)
                                .background(palette.surface2, in: Capsule())
                                .foregroundStyle(palette.ink)
                        }
                        Spacer()
                        Button {
                            mirrored.toggle()
                        } label: {
                            Label(
                                L10n.string("hud_mirror", default: "Mirror"),
                                systemImage: "arrow.left.and.right.righttriangle.left.righttriangle.right"
                            )
                            .font(.body.weight(.semibold))
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .background(mirrored ? palette.amber : palette.surface2, in: Capsule())
                            .foregroundStyle(mirrored ? palette.onAmber : palette.ink)
                        }
                    }
                    .padding(24)
                    Spacer()
                }
                .transition(.opacity)
            }
        }
        .statusBarHidden(true)
        .onTapGesture(count: 2) {
            withAnimation(.easeInOut(duration: 0.2)) {
                mirrored.toggle()
            }
        }
        .onTapGesture {
            withAnimation(.easeInOut(duration: 0.2)) {
                showControls.toggle()
            }
        }
        .onAppear {
            applyBrightnessBoostIfNeeded()
            if !store.prefs.hudHintSeen {
                store.prefs.hudHintSeen = true
                showHint = true
                Task { @MainActor in
                    try? await Task.sleep(for: .seconds(3.5))
                    withAnimation { showHint = false }
                }
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            switch newPhase {
            case .active:
                applyBrightnessBoostIfNeeded()
            case .background:
                restoreBrightness()
            default:
                break
            }
        }
        .onDisappear {
            restoreBrightness()
        }
        .preferredColorScheme(.dark)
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
