import BabyMonitorCore
import SwiftUI

/// Modal night light sheet matching Android `LightSheet`:
/// Off / Soft / Bright / Flashlight (press-and-hold to turn on, tap to turn off) + brightness slider.
struct LightSheet: View {
    @Bindable var model: AppModel
    var palette: BabyThemeColors = .moonlight
    @Environment(\.dismiss) private var dismiss
    @State private var showTorchHint = false
    @State private var torchHoldProgress: CGFloat = 0
    @State private var holdTask: Task<Void, Never>?

    private var isOff: Bool { !model.settings.nightLightOn && !model.settings.nightLightTorch }
    private var isSoft: Bool {
        model.settings.nightLightOn && !model.settings.nightLightTorch && model.settings.nightLightLevel < 0.5
    }
    private var isBright: Bool {
        model.settings.nightLightOn && !model.settings.nightLightTorch && model.settings.nightLightLevel >= 0.5
    }
    private var isTorchOn: Bool { model.settings.nightLightTorch }

    private var hasTorch: Bool {
        #if targetEnvironment(simulator)
        return true
        #else
        return CameraTorchHelper.hasTorch
        #endif
    }

    var body: some View {
        NavigationStack {
            ZStack {
                palette.bg.ignoresSafeArea()
                VStack(spacing: 18) {
                    HStack(spacing: 10) {
                        choiceTile(
                            title: L10n.tr("light_off"),
                            systemImage: "lightbulb.slash",
                            selected: isOff
                        ) {
                            showTorchHint = false
                            model.setNightLight(on: false)
                        }

                        choiceTile(
                            title: L10n.tr("light_soft"),
                            systemImage: "lightbulb",
                            selected: isSoft
                        ) {
                            showTorchHint = false
                            model.setNightLight(on: true, level: 0.25)
                        }

                        choiceTile(
                            title: L10n.tr("light_bright"),
                            systemImage: "sun.max.fill",
                            selected: isBright
                        ) {
                            showTorchHint = false
                            model.setNightLight(on: true, level: 0.85)
                        }

                        if hasTorch {
                            torchTile
                        }
                    }

                    if showTorchHint {
                        Text(L10n.tr("light_torch_hold_hint"))
                            .font(.footnote)
                            .foregroundStyle(palette.warn)
                            .multilineTextAlignment(.center)
                    }

                    if model.settings.nightLightOn && !model.settings.nightLightTorch {
                        HStack(spacing: 12) {
                            Image(systemName: "lightbulb")
                                .foregroundStyle(palette.muted)
                            Slider(
                                value: Binding(
                                    get: { max(0.05, min(1.0, model.settings.nightLightLevel)) },
                                    set: { model.setNightLight(on: true, level: $0) }
                                ),
                                in: 0.05...1.0
                            )
                            .tint(palette.accent)
                            .accessibilityLabel(L10n.tr("light_brightness"))
                            Image(systemName: "sun.max.fill")
                                .foregroundStyle(palette.muted)
                        }
                        .padding(.horizontal, 4)
                    }

                    if hasTorch {
                        Text(L10n.tr("light_torch_hint"))
                            .font(.caption)
                            .foregroundStyle(palette.muted)
                            .multilineTextAlignment(.center)
                    }

                    Spacer()
                }
                .padding(20)
            }
            .navigationTitle(L10n.tr("light_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) { dismiss() }
                        .foregroundStyle(palette.accent)
                }
            }
        }
        .presentationDetents([.height(hasTorch ? 300 : 250), .medium])
        .preferredColorScheme(.dark)
        .onDisappear {
            holdTask?.cancel()
            holdTask = nil
        }
    }

    private func choiceTile(
        title: String,
        systemImage: String,
        selected: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: systemImage)
                    .font(.title3)
                    .foregroundStyle(selected ? palette.accent : palette.fg)
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.fg)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity, minHeight: 82)
            .background(selected ? palette.surfaceElevated : palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(selected ? palette.accent : palette.divider, lineWidth: selected ? 2 : 1)
            )
        }
        .buttonStyle(.plain)
    }

    private var torchTile: some View {
        VStack(spacing: 4) {
            ZStack {
                if torchHoldProgress > 0 {
                    Circle()
                        .trim(from: 0, to: torchHoldProgress)
                        .stroke(palette.accent, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .frame(width: 30, height: 30)
                }
                Image(systemName: isTorchOn ? "flashlight.on.fill" : "flashlight.off.fill")
                    .font(.title3)
                    .foregroundStyle(isTorchOn ? palette.accent : palette.fg)
            }
            Text(L10n.tr("light_torch"))
                .font(.caption.weight(.semibold))
                .foregroundStyle(palette.fg)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
            if !isTorchOn {
                Text(L10n.tr("light_hold"))
                    .font(.caption2)
                    .foregroundStyle(palette.muted)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 82)
        .background(isTorchOn ? palette.surfaceElevated : palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(isTorchOn ? palette.accent : palette.divider, lineWidth: isTorchOn ? 2 : 1)
        )
        .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .onTapGesture {
            if isTorchOn {
                showTorchHint = false
                model.setNightLight(on: false)
            } else {
                showTorchHint = true
            }
        }
        .onLongPressGesture(minimumDuration: 0.6, pressing: { isPressing in
            guard !isTorchOn else { return }
            if isPressing {
                torchHoldProgress = 0
                withAnimation(.linear(duration: 0.6)) {
                    torchHoldProgress = 1.0
                }
            } else {
                withAnimation(.easeOut(duration: 0.15)) {
                    torchHoldProgress = 0
                }
            }
        }, perform: {
            torchHoldProgress = 0
            showTorchHint = false
            if isTorchOn {
                model.setNightLight(on: false)
            } else {
                model.setNightLight(on: true, torch: true)
            }
        })
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel(L10n.tr("light_torch"))
    }
}

#if !targetEnvironment(simulator)
import AVFoundation

enum CameraTorchHelper {
    static var hasTorch: Bool {
        AVCaptureDevice.default(for: .video)?.hasTorch ?? false
    }

    static func setTorch(on: Bool) {
        guard let device = AVCaptureDevice.default(for: .video), device.hasTorch else { return }
        do {
            try device.lockForConfiguration()
            device.torchMode = on ? .on : .off
            device.unlockForConfiguration()
        } catch {
            AppLog.app.error("Failed to toggle torch: \(error.localizedDescription, privacy: .public)")
        }
    }
}
#endif
