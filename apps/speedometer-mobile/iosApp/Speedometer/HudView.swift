import PlainOssUI
import SpeedometerShared
import SwiftUI

struct HudView: View {
    let state: SpeedState
    let boost: Bool
    let showHint: Bool
    let onHintShown: () -> Void
    let onExit: () -> Void

    @Environment(\.speedColors) private var baseColors
    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase

    @State private var mirrored = true
    @State private var controlsBright = false
    @State private var hintVisible = false
    @State private var hintStarted = false
    @State private var toastText: String?
    @State private var hideControlsTask: Task<Void, Never>?
    @State private var hideToastTask: Task<Void, Never>?

    var body: some View {
        let model = GaugeModel.companion.from(state: state)
        let hudColors = boost ? SpeedColors(
            background: .black,
            surface1: baseColors.surface1,
            surface2: baseColors.surface2,
            surface3: baseColors.surface3,
            line: baseColors.line,
            ink: .white,
            muted: baseColors.muted,
            dim: baseColors.dim,
            amber: baseColors.amber,
            onAmber: baseColors.onAmber,
            green: baseColors.green,
            red: baseColors.red,
            onRed: baseColors.onRed,
            sheet: baseColors.sheet
        ) : baseColors

        ZStack {
            Color.black.ignoresSafeArea()

            VStack(spacing: 18) {
                DigitsGaugeView(model: model)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                SpeedBarView(model: model, barHeight: 5)
                    .frame(maxWidth: 320)
                    .padding(.bottom, 72)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 24)
            .scaleEffect(x: mirrored ? -1 : 1, y: 1)
            .animation(reduceMotion ? nil : .spring(response: 0.35, dampingFraction: 0.8), value: mirrored)
            .contentShape(Rectangle())
            .onTapGesture {
                toggleControls()
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(SpeedStrings.localized("hud_area_description"))
            .accessibilityAction(named: SpeedStrings.localized("hud_action_controls")) {
                revealControls()
            }
            .accessibilityAction(named: SpeedStrings.localized("hud_action_flip")) {
                flipMirror()
            }

            VStack(spacing: 12) {
                Spacer()
                if hintVisible {
                    VStack(spacing: 4) {
                        Text(SpeedStrings.localized("hud_hint_title"))
                            .font(.headline)
                            .foregroundStyle(baseColors.ink)
                        Text(SpeedStrings.localized("hud_hint_text"))
                            .font(.subheadline)
                            .foregroundStyle(baseColors.muted)
                            .multilineTextAlignment(.center)
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .frame(maxWidth: 480)
                    .background(baseColors.surface1.opacity(0.92), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .transition(.opacity)
                }

                if let toastText {
                    Text(toastText)
                        .font(.subheadline)
                        .foregroundStyle(baseColors.ink)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(baseColors.surface2, in: Capsule())
                        .transition(.opacity)
                }

                HStack(spacing: 10) {
                    Button {
                        mirrored.toggle()
                        revealControls()
                    } label: {
                        Text(SpeedStrings.localized(mirrored ? "hud_mirror_on" : "hud_mirror_off"))
                            .font(SpeedTypography.label(size: 15, weight: .semibold))
                            .foregroundStyle(baseColors.ink)
                            .padding(.horizontal, 18)
                            .frame(minHeight: 48)
                            .plainGlassPill(interactive: true, fallbackFill: baseColors.surface2)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(SpeedStrings.localized("hud_mirror"))

                    Button(action: onExit) {
                        Text(SpeedStrings.localized("hud_exit"))
                            .font(SpeedTypography.label(size: 15, weight: .semibold))
                            .foregroundStyle(baseColors.onAmber)
                            .padding(.horizontal, 22)
                            .frame(minHeight: 48)
                            .background(baseColors.amber, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
                .opacity(controlsBright ? 1.0 : 0.80)
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.35), value: controlsBright)
            }
            .padding(.horizontal, 24)
            .padding(.bottom, 22)
        }
        .environment(\.speedColors, hudColors)
        .statusBarHidden(true)
        .persistentSystemOverlays(.hidden)
        .brightnessOverride(boost ? 1.0 : nil)
        .onAppear {
            if boost {
                IosSpeedometer.shared.brightnessManager.setBrightness(level: KotlinFloat(float: 1.0))
            }
            if showHint && !hintStarted {
                hintStarted = true
                hintVisible = true
                onHintShown()
                Task { @MainActor in
                    try? await Task.sleep(for: .seconds(5.5))
                    hintVisible = false
                }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active {
                IosSpeedometer.shared.brightnessManager.setBrightness(level: nil)
            } else if boost {
                IosSpeedometer.shared.brightnessManager.setBrightness(level: KotlinFloat(float: 1.0))
            }
        }
        .onDisappear {
            hideControlsTask?.cancel()
            hideToastTask?.cancel()
            IosSpeedometer.shared.brightnessManager.setBrightness(level: nil)
        }
    }

    private func toggleControls() {
        if controlsBright {
            hideControlsTask?.cancel()
            controlsBright = false
        } else {
            revealControls()
        }
    }

    private func revealControls() {
        controlsBright = true
        hideControlsTask?.cancel()
        hideControlsTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(3.0))
            guard !Task.isCancelled else { return }
            controlsBright = false
        }
    }

    private func flipMirror() {
        mirrored.toggle()
        toastText = SpeedStrings.localized(mirrored ? "hud_mirrored" : "hud_unmirrored")
        revealControls()
        hideToastTask?.cancel()
        hideToastTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(1.8))
            guard !Task.isCancelled else { return }
            toastText = nil
        }
    }
}
