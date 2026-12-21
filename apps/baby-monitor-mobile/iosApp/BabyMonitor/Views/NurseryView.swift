import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct NurseryView: View {
    @Bindable var model: AppModel
    @State private var showStopConfirm = false

    var body: some View {
        ZStack {
            if model.isDimmed {
                Color.black.ignoresSafeArea()
                    .onTapGesture { model.isDimmed = false }
                    .overlay(alignment: .center) {
                        VStack(spacing: 10) {
                            Image(systemName: "moon.fill")
                                .font(.title2)
                                .foregroundStyle(Color.white.opacity(0.25))
                            Text(L10n.tr("nursery_tap_hint"))
                                .font(.caption)
                                .foregroundStyle(Color.white.opacity(0.28))
                        }
                    }
            } else {
                BabyPalette.bg.ignoresSafeArea()
                if model.settings.nightLightOn {
                    RadialGradient(
                        colors: [BabyPalette.nightLight.opacity(max(0.15, model.settings.nightLightLevel * 0.65)), .clear],
                        center: .center,
                        startRadius: 20,
                        endRadius: 320
                    )
                    .ignoresSafeArea()
                }
                VStack(spacing: 20) {
                    header
                    if model.showCameraCheckBanner {
                        cameraCheckBanner
                    }
                    Spacer(minLength: 8)
                    statusCircle
                    if let check = model.pendingPairingCheck {
                        approvalCard(check: check)
                    }
                    infoBadges
                    Spacer()
                    controlRow
                    primaryActionButton
                }
                .padding(.horizontal, 24)
                .padding(.vertical, 16)
                .frame(maxWidth: 540)
            }
        }
        .sheet(isPresented: $model.showLightSheet) {
            LightSheet(model: model)
        }
        .fullScreenCover(isPresented: $model.showCameraCheck) {
            CameraCheckView()
        }
        .confirmationDialog(
            L10n.tr("stop_confirm_title"),
            isPresented: $showStopConfirm,
            titleVisibility: .visible
        ) {
            Button(L10n.tr("stop_confirm_yes"), role: .destructive) {
                model.stopSession()
            }
            Button(L10n.tr("stop_confirm_no"), role: .cancel) {}
        } message: {
            Text(L10n.tr("stop_confirm_text"))
        }
    }

    private var header: some View {
        HStack {
            Button {
                model.returnToRoleChoice()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
            }
            .accessibilityLabel(L10n.tr("back"))

            Spacer()
            Text(L10n.tr("mode_baby"))
                .font(.headline)
                .foregroundStyle(BabyPalette.fg)
            Spacer()

            HStack(spacing: 8) {
                Button {
                    model.showPairing = true
                } label: {
                    Image(systemName: "qrcode")
                        .font(.headline)
                        .foregroundStyle(BabyPalette.accent)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
                }
                .accessibilityLabel(L10n.tr("picker_add"))

                Button {
                    model.showSettings = true
                } label: {
                    Image(systemName: "gearshape.fill")
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
                }
                .accessibilityLabel(L10n.tr("settings"))
            }
        }
    }

    private var cameraCheckBanner: some View {
        HStack(alignment: .center, spacing: 10) {
            Image(systemName: "video.fill")
                .font(.subheadline)
                .foregroundStyle(BabyPalette.accent)
            VStack(alignment: .leading, spacing: 6) {
                Text(L10n.tr("banner_check_camera"))
                    .font(.footnote)
                    .foregroundStyle(BabyPalette.fg)
                    .fixedSize(horizontal: false, vertical: true)
                Button {
                    model.showCameraCheck = true
                    model.showCameraCheckBanner = false
                } label: {
                    Text(L10n.tr("camera_check"))
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(BabyPalette.accent)
                }
                .buttonStyle(.plain)
            }
            Spacer(minLength: 0)
            Button {
                model.showCameraCheckBanner = false
            } label: {
                Image(systemName: "xmark")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(BabyPalette.muted)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L10n.tr("cancel"))
        }
        .padding(.leading, 14)
        .padding(.trailing, 4)
        .padding(.vertical, 8)
        .background(BabyPalette.surfaceElevated, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(BabyPalette.accent.opacity(0.32), lineWidth: 1)
        )
    }

    private var statusCircle: some View {
        ZStack {
            Circle()
                .fill(model.isListening ? BabyPalette.ok.opacity(0.14) : BabyPalette.surface)
                .frame(width: 210, height: 210)
                .overlay(
                    Circle()
                        .strokeBorder(model.isListening ? BabyPalette.ok : BabyPalette.accent, lineWidth: 3)
                )
            VStack(spacing: 10) {
                Image(systemName: model.isListening ? "waveform" : "mic.fill")
                    .font(.system(size: 46, weight: .semibold))
                    .foregroundStyle(model.isListening ? BabyPalette.ok : BabyPalette.accent)
                Text(model.isListening ? L10n.tr("nursery_listening") : L10n.tr("start_listening"))
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
                if !model.isListening {
                    Text(L10n.tr("home_nursery_ready"))
                        .font(.caption)
                        .foregroundStyle(BabyPalette.muted)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 20)
                }
            }
        }
        .contentShape(Circle())
        .onTapGesture {
            if !model.isListening {
                model.startListening()
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(model.isListening ? [] : .isButton)
        .accessibilityLabel(model.isListening ? L10n.tr("nursery_listening") : L10n.tr("start_listening"))
    }

    private func approvalCard(check: String) -> some View {
        ParentApprovalCard(
            name: model.pendingPairingName,
            checkNumber: check,
            viaCode: nil,
            onAllow: { model.approvePendingPairing() },
            onDeny: { model.denyPendingPairing() }
        )
    }

    private var infoBadges: some View {
        HStack(spacing: 12) {
            Label(
                model.isCharging
                    ? L10n.tr("nursery_battery_charging", model.batteryPercent)
                    : L10n.tr("nursery_battery", model.batteryPercent),
                systemImage: model.isCharging ? "battery.100.bolt" : "battery.75"
            )
            .font(.footnote.weight(.medium))
            .foregroundStyle(model.batteryPercent < 20 ? BabyPalette.warn : BabyPalette.muted)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .plainGlassPill(fallbackFill: BabyPalette.surface)

            if model.isListening {
                Label(L10n.tr("nursery_no_parent"), systemImage: "person.wave.2")
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(BabyPalette.muted)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .plainGlassPill(fallbackFill: BabyPalette.surface)
            }
        }
    }

    private var controlRow: some View {
        HStack(spacing: 10) {
            Button {
                model.showLightSheet = true
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: model.settings.nightLightOn ? "lightbulb.fill" : "lightbulb")
                        .font(.title3)
                    Text(L10n.tr("act_glow"))
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, minHeight: 68)
                .foregroundStyle(model.settings.nightLightOn ? BabyPalette.accent : BabyPalette.fg)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }

            Button {
                model.showCameraCheck = true
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: "video.fill")
                        .font(.title3)
                    Text(L10n.tr("camera_check"))
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
                .frame(maxWidth: .infinity, minHeight: 68)
                .foregroundStyle(BabyPalette.fg)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }

            Button {
                model.isDimmed = true
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: "moon.zzz.fill")
                        .font(.title3)
                    Text(L10n.tr("dim_screen"))
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
                .frame(maxWidth: .infinity, minHeight: 68)
                .foregroundStyle(BabyPalette.fg)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }

            Button {
                model.triggerTestAlert()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: "bell.badge.fill")
                        .font(.title3)
                    Text(L10n.tr("alert_test"))
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
                .frame(maxWidth: .infinity, minHeight: 68)
                .foregroundStyle(BabyPalette.accent)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
        }
    }

    @ViewBuilder
    private var primaryActionButton: some View {
        if model.isListening {
            Button {
                showStopConfirm = true
            } label: {
                Label(L10n.tr("stop_listening"), systemImage: "stop.fill")
                    .font(.headline)
                    .foregroundStyle(BabyPalette.alert)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(BabyPalette.alert.opacity(0.14), in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(BabyPalette.alert.opacity(0.55), lineWidth: 1)
                    )
            }
            .buttonStyle(.plain)
        } else {
            Button {
                model.startListening()
            } label: {
                Label(L10n.tr("start_listening"), systemImage: "mic.fill")
                    .font(.headline)
                    .foregroundStyle(BabyPalette.accentInk)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(BabyPalette.accent, in: Capsule())
            }
            .buttonStyle(.plain)
        }
    }
}
