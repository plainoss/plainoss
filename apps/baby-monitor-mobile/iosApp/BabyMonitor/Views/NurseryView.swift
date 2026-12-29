import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct NurseryView: View {
    @Bindable var model: AppModel
    @State private var showStopConfirm = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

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
                GeometryReader { geo in
                    ScrollView(showsIndicators: false) {
                        VStack(spacing: model.pendingPairingCheck != nil ? 14 : 20) {
                            header
                            if model.showCameraCheckBanner {
                                cameraCheckBanner
                            }
                            Spacer(minLength: 4)
                            statusCircle
                            if let check = model.pendingPairingCheck {
                                approvalCard(check: check)
                            }
                            infoBadges
                            Spacer(minLength: 4)
                            controlRow
                            primaryActionButton
                        }
                        .padding(.horizontal, 24)
                        .padding(.vertical, 16)
                        .frame(maxWidth: 540)
                        .frame(minHeight: geo.size.height)
                        .frame(maxWidth: .infinity)
                    }
                }
            }
        }
        .sheet(isPresented: $model.showLightSheet) {
            LightSheet(model: model)
        }
        .fullScreenCover(isPresented: $model.showCameraCheck) {
            CameraCheckView()
        }
        .alert(
            L10n.tr("stop_confirm_title"),
            isPresented: $showStopConfirm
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
                Image(systemName: "chevron.backward")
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
        let diameter: CGFloat = dynamicTypeSize.isAccessibilitySize
            ? 248
            : (model.pendingPairingCheck != nil ? 164 : 204)
        return ZStack {
            Circle()
                .fill(model.isListening ? BabyPalette.ok.opacity(0.14) : BabyPalette.surface)
                .frame(width: diameter, height: diameter)
                .overlay(
                    Circle()
                        .strokeBorder(model.isListening ? BabyPalette.ok : BabyPalette.accent, lineWidth: 3)
                )
            VStack(spacing: 10) {
                Image(systemName: model.isListening ? "waveform" : "mic.fill")
                    .font(.system(size: diameter < 180 ? 38 : 44, weight: .semibold))
                    .foregroundStyle(model.isListening ? BabyPalette.ok : BabyPalette.accent)
                Text(model.isListening ? L10n.tr("nursery_listening") : L10n.tr("start_listening"))
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
                    .multilineTextAlignment(.center)
                    .minimumScaleFactor(0.8)
                    .padding(.horizontal, 20)
                if !model.isListening {
                    Text(L10n.tr("home_nursery_ready"))
                        .font(.caption)
                        .foregroundStyle(BabyPalette.muted)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, 22)
                }
            }
            .frame(maxWidth: diameter - 20)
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
        VStack(spacing: 8) {
            FlowHStack(spacing: 10, rowSpacing: 8, horizontalAlignment: .center) {
                Label(
                    model.isCharging
                        ? L10n.tr("nursery_battery_charging", model.batteryPercent)
                        : L10n.tr("nursery_battery", model.batteryPercent),
                    systemImage: model.isCharging ? "battery.100.bolt" : "battery.75"
                )
                .font(.footnote.weight(.medium))
                .foregroundStyle(model.batteryPercent < 20 ? BabyPalette.warn : BabyPalette.muted)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .plainGlassPill(fallbackFill: BabyPalette.surface)

                if model.isListening {
                    let connectedNames = model.connectedParentNames
                    let badgeText: String = {
                        if !model.isConnected {
                            return L10n.tr("nursery_connecting")
                        } else if !connectedNames.isEmpty {
                            return L10n.tr("ntf_listened_by", connectedNames.joined(separator: ", "))
                        } else {
                            return L10n.tr("nursery_no_parent")
                        }
                    }()
                    let badgeColor: Color = (!model.isConnected || connectedNames.isEmpty) ? BabyPalette.muted : BabyPalette.ok
                    Label(badgeText, systemImage: "person.wave.2")
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(badgeColor)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .plainGlassPill(fallbackFill: BabyPalette.surface)
                }
            }
            .frame(maxWidth: .infinity)

            if let problem = model.nurseryProblem {
                Text(L10n.tr(problem == .microphone ? "nursery_no_mic" : "nursery_no_detection"))
                    .font(.caption)
                    .foregroundStyle(BabyPalette.alert)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 12)
            }
        }
    }

    @ViewBuilder
    private var controlRow: some View {
        if dynamicTypeSize.isAccessibilitySize {
            LazyVGrid(
                columns: [
                    GridItem(.flexible(), spacing: 10),
                    GridItem(.flexible(), spacing: 10),
                ],
                spacing: 10
            ) {
                controlTiles
            }
        } else {
            HStack(spacing: 10) {
                controlTiles
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder
    private var controlTiles: some View {
        nurseryTile(
            icon: model.settings.nightLightOn ? "lightbulb.fill" : "lightbulb",
            title: L10n.tr("act_glow"),
            foreground: model.settings.nightLightOn ? BabyPalette.accent : BabyPalette.fg
        ) {
            model.showLightSheet = true
        }
        nurseryTile(
            icon: "video.fill",
            title: L10n.tr("camera_check"),
            foreground: BabyPalette.fg
        ) {
            model.showCameraCheck = true
        }
        nurseryTile(
            icon: "moon.zzz.fill",
            title: L10n.tr("dim_screen"),
            foreground: BabyPalette.fg
        ) {
            model.isDimmed = true
        }
        nurseryTile(
            icon: "bell.badge.fill",
            title: L10n.tr("alert_test"),
            foreground: BabyPalette.accent
        ) {
            model.triggerTestAlert()
        }
    }

    private func nurseryTile(
        icon: String,
        title: String,
        foreground: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.title3)
                Text(title)
                    .font(.caption.weight(.medium))
                    .multilineTextAlignment(.center)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
                    .minimumScaleFactor(0.75)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 68, maxHeight: .infinity)
            .foregroundStyle(foreground)
            .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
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
