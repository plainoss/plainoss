import AVFoundation
import BabyMonitorCore
import CoreImage.CIFilterBuiltins
import PlainOssUI
import SwiftUI
import UIKit

// MARK: - Shared Onboarding Primitives

@MainActor
enum SetupQrGenerator {
    private static let context = CIContext()
    private static let filter = CIFilter.qrCodeGenerator()
    private static var cachedPayload: String?
    private static var cachedImage: UIImage?

    static func makeImage(from string: String) -> UIImage? {
        if cachedPayload == string, let cachedImage {
            return cachedImage
        }
        filter.message = Data(string.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage,
              let cg = context.createCGImage(output, from: output.extent) else {
            return nil
        }
        let image = UIImage(cgImage: cg)
        cachedPayload = string
        cachedImage = image
        return image
    }
}

struct BreathingDotView: View {
    var color: Color = BabyPalette.accent
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pulse = false

    var body: some View {
        Circle()
            .fill(color)
            .frame(width: 10, height: 10)
            .scaleEffect(reduceMotion ? 1.0 : (pulse ? 1.25 : 0.8))
            .opacity(reduceMotion ? 1.0 : (pulse ? 1.0 : 0.45))
            .onAppear {
                guard !reduceMotion else { return }
                withAnimation(.easeInOut(duration: 1.0).repeatForever(autoreverses: true)) {
                    pulse = true
                }
            }
            .onChange(of: reduceMotion) { _, newValue in
                if newValue {
                    pulse = false
                } else {
                    withAnimation(.easeInOut(duration: 1.0).repeatForever(autoreverses: true)) {
                        pulse = true
                    }
                }
            }
    }
}

struct SuccessBadgeView: View {
    var body: some View {
        ZStack {
            Circle()
                .fill(BabyPalette.ok)
                .frame(width: 76, height: 76)
            Image(systemName: "checkmark")
                .font(.system(size: 34, weight: .bold))
                .foregroundStyle(BabyPalette.bg)
        }
    }
}

struct QrFrameView<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        GeometryReader { proxy in
            let size = min(max(proxy.size.width * 0.72, 220), 280)
            content()
                .frame(width: size, height: size)
                .padding(16)
                .background(Color.white, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                .padding(6)
                .overlay(
                    RoundedRectangle(cornerRadius: 30, style: .continuous)
                        .strokeBorder(BabyPalette.surface, lineWidth: 6)
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .frame(height: 312)
    }
}

struct ScanCornersView: View {
    var color: Color = BabyPalette.accent

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let inset: CGFloat = 36
            let len = min(w, h) * 0.16
            Path { path in
                // Top-left
                path.move(to: CGPoint(x: inset, y: inset + len))
                path.addLine(to: CGPoint(x: inset, y: inset))
                path.addLine(to: CGPoint(x: inset + len, y: inset))
                // Top-right
                path.move(to: CGPoint(x: w - inset - len, y: inset))
                path.addLine(to: CGPoint(x: w - inset, y: inset))
                path.addLine(to: CGPoint(x: w - inset, y: inset + len))
                // Bottom-left
                path.move(to: CGPoint(x: inset, y: h - inset - len))
                path.addLine(to: CGPoint(x: inset, y: h - inset))
                path.addLine(to: CGPoint(x: inset + len, y: h - inset))
                // Bottom-right
                path.move(to: CGPoint(x: w - inset - len, y: h - inset))
                path.addLine(to: CGPoint(x: w - inset, y: h - inset))
                path.addLine(to: CGPoint(x: w - inset, y: h - inset - len))
            }
            .stroke(color, style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
        }
        .allowsHitTesting(false)
    }
}

private struct PrimarySetupButton: View {
    let title: String
    var isDisabled: Bool = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 54)
                .background(isDisabled ? BabyPalette.surfaceElevated : BabyPalette.accent, in: Capsule())
                .foregroundStyle(isDisabled ? BabyPalette.muted : Color.black)
        }
        .disabled(isDisabled)
        .buttonStyle(.plain)
    }
}

private struct SecondarySetupButton: View {
    let title: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(BabyPalette.surface, in: Capsule())
                .foregroundStyle(BabyPalette.fg)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Approval Cards

struct ParentApprovalCard: View {
    let name: String?
    let checkNumber: String
    var viaCode: Bool?
    let onAllow: () -> Void
    let onDeny: () -> Void

    private var displayName: String {
        AppModel.friendlyName(name) ?? L10n.tr("approve_someone")
    }

    private var spacedCheck: String {
        AppModel.formatCheckNumber(checkNumber)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "ear.fill")
                    .font(.title3)
                    .foregroundStyle(BabyPalette.accent)
                Text(L10n.tr("approve_title", displayName))
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
            }
            Text(L10n.tr("approve_body"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)
            Text(spacedCheck)
                .font(.system(size: 36, weight: .bold, design: .monospaced))
                .tracking(4)
                .foregroundStyle(BabyPalette.accent)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
                .padding(.horizontal, 16)
                .background(BabyPalette.bg, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            Text(L10n.tr("approve_check", spacedCheck))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.fg)
            if let viaCode {
                Text(L10n.tr(viaCode ? "approve_via_code" : "approve_via_qr"))
                    .font(.caption)
                    .foregroundStyle(BabyPalette.muted)
            }
            HStack(spacing: 10) {
                Button(L10n.tr("approve_deny"), action: onDeny)
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(BabyPalette.surface, in: Capsule())
                    .foregroundStyle(BabyPalette.fg)

                Button(L10n.tr("approve_allow"), action: onAllow)
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(BabyPalette.accent, in: Capsule())
                    .foregroundStyle(Color.black)
            }
            .padding(.top, 4)
        }
        .padding(20)
        .background(BabyPalette.surfaceElevated, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .accessibilityElement(children: .contain)
    }
}

struct WaitingForApprovalContent: View {
    let checkNumber: String
    let onCancel: () -> Void

    var body: some View {
        VStack(spacing: 18) {
            BreathingDotView(color: BabyPalette.accent)
            Text(L10n.tr("wait_title"))
                .font(.headline)
                .foregroundStyle(BabyPalette.fg)
                .multilineTextAlignment(.center)
            Text(AppModel.formatCheckNumber(checkNumber))
                .font(.system(size: 44, weight: .bold, design: .monospaced))
                .tracking(4)
                .foregroundStyle(BabyPalette.accent)
                .padding(.vertical, 16)
                .padding(.horizontal, 30)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            Text(L10n.tr("wait_body"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)
                .multilineTextAlignment(.center)
            Button(L10n.tr("cancel"), action: onCancel)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(BabyPalette.muted)
                .padding(.top, 4)
        }
        .padding(24)
        .frame(maxWidth: .infinity)
    }
}

// MARK: - 1. NurserySetupView (Sequential Pre-Permission Explainers)

struct NurserySetupView: View {
    @Bindable var model: AppModel
    @Environment(\.scenePhase) private var scenePhase

    private struct PermStep: Identifiable {
        let id: AppPermission
        let icon: String
        let titleKey: String
        let bodyKey: String
        let required: Bool
    }

    @State private var steps: [PermStep] = []
    @State private var index = 0
    @State private var denied = false
    @State private var canRetry = true
    @State private var initialized = false

    private var currentStep: PermStep? {
        guard index < steps.count else { return nil }
        return steps[index]
    }

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            VStack(alignment: .leading, spacing: 18) {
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

                if let step = currentStep {
                    ZStack {
                        RoundedRectangle(cornerRadius: 28, style: .continuous)
                            .fill(BabyPalette.surface)
                            .frame(width: 88, height: 88)
                        Image(systemName: step.icon)
                            .font(.system(size: 38, weight: .semibold))
                            .foregroundStyle(BabyPalette.accent)
                    }
                    Text(L10n.tr(step.titleKey))
                        .font(.largeTitle.weight(.bold))
                        .foregroundStyle(BabyPalette.fg)
                    Text(L10n.tr(step.bodyKey))
                        .font(.body)
                        .foregroundStyle(BabyPalette.muted)
                        .fixedSize(horizontal: false, vertical: true)
                    if denied && !canRetry {
                        Text(L10n.tr("perm_denied"))
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.warn)
                    }

                    Spacer()

                    VStack(spacing: 10) {
                        if denied {
                            if canRetry {
                                PrimarySetupButton(title: L10n.tr("pair_retry")) {
                                    Task { await requestCurrentStep(step) }
                                }
                                SecondarySetupButton(title: L10n.tr("perm_open_settings")) {
                                    IosPermissions.shared.openAppSettings()
                                }
                            } else {
                                PrimarySetupButton(title: L10n.tr("perm_open_settings")) {
                                    IosPermissions.shared.openAppSettings()
                                }
                                SecondarySetupButton(title: L10n.tr("pair_retry")) {
                                    Task { await requestCurrentStep(step) }
                                }
                            }
                        } else {
                            PrimarySetupButton(title: L10n.tr("perm_allow")) {
                                Task { await requestCurrentStep(step) }
                            }
                        }
                        if !step.required {
                            SecondarySetupButton(title: L10n.tr("perm_skip")) {
                                advance()
                            }
                        }
                    }
                } else {
                    Spacer()
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
        .onAppear {
            guard !initialized else { return }
            initialized = true
            let all: [PermStep] = [
                PermStep(
                    id: .microphone,
                    icon: "mic.fill",
                    titleKey: "perm_mic_title",
                    bodyKey: "perm_mic_body",
                    required: true
                ),
                PermStep(
                    id: .camera,
                    icon: "video.fill",
                    titleKey: "perm_camera_title",
                    bodyKey: "perm_camera_body",
                    required: false
                ),
            ]
            steps = all.filter { !IosPermissions.shared.has($0.id) }
            if steps.isEmpty {
                model.setupStep = .nurseryPair
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            guard newPhase == .active, let step = currentStep else { return }
            if IosPermissions.shared.has(step.id) {
                advance()
            }
        }
    }

    private func requestCurrentStep(_ step: PermStep) async {
        if IosPermissions.shared.has(step.id) {
            advance()
            return
        }
        let granted = await IosPermissions.shared.request(step.id)
        if granted || !step.required {
            advance()
        } else {
            denied = true
            canRetry = IosPermissions.shared.canAskAgain(step.id)
        }
    }

    private func advance() {
        denied = false
        canRetry = true
        index += 1
        if index >= steps.count {
            model.setupStep = .nurseryPair
        }
    }
}

// MARK: - 2. NurseryPairScreen (Full-screen QR + lazy 6-digit code + Approval takeover)

struct NurseryPairScreen: View {
    @Bindable var model: AppModel

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            VStack(spacing: 16) {
                NurseryPairContent(
                    model: model,
                    onBack: { model.returnToRoleChoice() },
                    onApproved: nil
                )
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
        .task {
            await model.ensureRoomInvite()
        }
    }
}

struct NurseryPairContent: View {
    @Bindable var model: AppModel
    var onBack: (() -> Void)?
    var onApproved: (() -> Void)?

    var body: some View {
        VStack(spacing: 16) {
            if let check = model.pendingPairingCheck {
                Spacer()
                ParentApprovalCard(
                    name: model.pendingPairingName,
                    checkNumber: check,
                    viaCode: model.isCodeVisible ? true : nil,
                    onAllow: {
                        model.approvePendingPairing()
                        onApproved?()
                    },
                    onDeny: {
                        model.denyPendingPairing()
                    }
                )
                Spacer()
                if let onBack {
                    Button(L10n.tr("back"), action: onBack)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(BabyPalette.muted)
                }
            } else {
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 14) {
                        Text(L10n.tr("pair_show_title"))
                            .font(.largeTitle.weight(.bold))
                            .foregroundStyle(BabyPalette.fg)
                        Text(L10n.tr("pair_show_body"))
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.muted)

                        if model.isPairingBusy && model.activeInvite == nil {
                            QrFrameView {
                                ProgressView()
                                    .tint(Color(red: 0x14 / 255, green: 0x15 / 255, blue: 0x2E / 255))
                            }
                            Text(L10n.tr("pair_preparing"))
                                .font(.footnote)
                                .foregroundStyle(BabyPalette.muted)
                                .frame(maxWidth: .infinity)
                        } else if let error = model.pairingError, model.activeInvite == nil {
                            VStack(spacing: 14) {
                                Text(error)
                                    .font(.subheadline)
                                    .foregroundStyle(BabyPalette.fg)
                                    .multilineTextAlignment(.center)
                                PrimarySetupButton(title: L10n.tr("pair_retry")) {
                                    Task { await model.ensureRoomInvite() }
                                }
                            }
                            .padding(20)
                            .frame(maxWidth: .infinity)
                            .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                        } else {
                            QrFrameView {
                                if let qr = SetupQrGenerator.makeImage(from: model.currentInvitePayload) {
                                    Image(uiImage: qr)
                                        .interpolation(.none)
                                        .resizable()
                                        .scaledToFit()
                                } else {
                                    ProgressView()
                                        .tint(Color(red: 0x14 / 255, green: 0x15 / 255, blue: 0x2E / 255))
                                }
                            }

                            HStack(spacing: 10) {
                                BreathingDotView(color: BabyPalette.accent)
                                Text(L10n.tr("pair_waiting"))
                                    .font(.subheadline)
                                    .foregroundStyle(BabyPalette.fg)
                            }
                            .frame(maxWidth: .infinity)

                            // Lazy 6-digit code: only call POST /v1/codes when user taps "Show a code instead".
                            if !model.isCodeVisible {
                                Button(L10n.tr("pair_show_code")) {
                                    Task { await model.requestPairingCode() }
                                }
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(BabyPalette.accent)
                                .frame(maxWidth: .infinity)
                                .padding(.top, 4)
                            } else if model.isCodeLoading {
                                Text(L10n.tr("pair_preparing"))
                                    .font(.footnote)
                                    .foregroundStyle(BabyPalette.muted)
                                    .frame(maxWidth: .infinity)
                            } else if let codeError = model.codeError {
                                VStack(spacing: 8) {
                                    Text(codeError)
                                        .font(.footnote)
                                        .foregroundStyle(BabyPalette.muted)
                                        .multilineTextAlignment(.center)
                                    Button(L10n.tr("pair_retry")) {
                                        Task { await model.requestPairingCode(refresh: true) }
                                    }
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(BabyPalette.accent)
                                }
                                .frame(maxWidth: .infinity)
                            } else {
                                VStack(spacing: 6) {
                                    Text(L10n.tr("pair_or_code"))
                                        .font(.caption)
                                        .foregroundStyle(BabyPalette.muted)
                                    Text(model.formattedPairingCode)
                                        .font(.system(size: 36, weight: .semibold, design: .monospaced))
                                        .tracking(6)
                                        .foregroundStyle(BabyPalette.fg)
                                        .accessibilityLabel(model.pairingCode.map(String.init).joined(separator: " "))
                                    Button(L10n.tr("pair_new_code")) {
                                        Task { await model.requestPairingCode(refresh: true) }
                                    }
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(BabyPalette.muted)
                                    .padding(.top, 2)
                                }
                                .frame(maxWidth: .infinity)
                            }

                            if let error = model.pairingError {
                                Text(error)
                                    .font(.footnote)
                                    .foregroundStyle(BabyPalette.alert)
                                    .multilineTextAlignment(.center)
                                    .frame(maxWidth: .infinity)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                if let onBack {
                    Button(L10n.tr("back"), action: onBack)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(BabyPalette.muted)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
            }
        }
    }
}

// MARK: - 3. NurseryPairedView

struct NurseryPairedView: View {
    @Bindable var model: AppModel
    let parentName: String

    private var titleText: String {
        if let friendly = AppModel.friendlyName(parentName) {
            return L10n.tr("paired_with", friendly)
        }
        return L10n.tr("paired_title")
    }

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            VStack(spacing: 14) {
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 14) {
                        SuccessBadgeView()
                            .padding(.top, 8)
                        Text(titleText)
                            .font(.largeTitle.weight(.bold))
                            .foregroundStyle(BabyPalette.fg)
                        Text(L10n.tr("paired_nursery_body"))
                            .font(.body)
                            .foregroundStyle(BabyPalette.muted)

                        VStack(alignment: .leading, spacing: 12) {
                            Text(L10n.tr("setup_tips_title"))
                                .font(.headline)
                                .foregroundStyle(BabyPalette.fg)
                            tipRow(L10n.tr("tip_place"))
                            tipRow(L10n.tr("tip_power"))
                        }
                        .padding(18)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                VStack(spacing: 10) {
                    SecondarySetupButton(title: L10n.tr("camera_check")) {
                        model.showCameraCheck = true
                    }
                    PrimarySetupButton(title: L10n.tr("start_listening")) {
                        model.finishNurseryPaired(startListening: true)
                    }
                    Text(L10n.tr("not_medical"))
                        .font(.caption)
                        .foregroundStyle(BabyPalette.muted)
                        .multilineTextAlignment(.center)
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
        .fullScreenCover(isPresented: $model.showCameraCheck) {
            CameraCheckView()
        }
    }

    private func tipRow(_ text: String) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Circle()
                .fill(BabyPalette.accent)
                .frame(width: 6, height: 6)
                .padding(.top, 7)
            Text(text)
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)
        }
    }
}

// MARK: - 4. ParentScanView (Full-screen QR scanner default)

struct ParentScanView: View {
    @Bindable var model: AppModel

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            ParentScanContent(
                model: model,
                onTypeCode: { model.setupStep = .parentCode },
                onBack: { model.returnToRoleChoice() }
            )
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
    }
}

struct ParentScanContent: View {
    @Bindable var model: AppModel
    let onTypeCode: () -> Void
    var onBack: (() -> Void)?
    @Environment(\.scenePhase) private var scenePhase

    @State private var cameraGranted = IosPermissions.shared.has(.camera)
    @State private var askedCamera = false
    @State private var canRetry = IosPermissions.shared.canAskAgain(.camera)

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(L10n.tr("scan_title"))
                .font(.largeTitle.weight(.bold))
                .foregroundStyle(BabyPalette.fg)
            Text(L10n.tr("scan_body"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)

            ZStack {
                RoundedRectangle(cornerRadius: 28, style: .continuous)
                    .fill(Color(red: 0x0E / 255, green: 0x0F / 255, blue: 0x1F / 255))

                if cameraGranted && !model.isPairingBusy {
                    QrScannerRepresentable { raw in
                        Task {
                            _ = await model.submitPairingPayload(raw)
                        }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
                    ScanCornersView(color: BabyPalette.accent)
                } else if model.isPairingBusy {
                    VStack(spacing: 12) {
                        ProgressView()
                            .tint(BabyPalette.accent)
                        Text(L10n.tr("joining"))
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.fg)
                    }
                } else {
                    VStack(spacing: 14) {
                        Image(systemName: "video.fill")
                            .font(.system(size: 34))
                            .foregroundStyle(BabyPalette.accent)
                        Text(L10n.tr("scan_need_camera"))
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.fg)
                            .multilineTextAlignment(.center)
                        if !askedCamera && canRetry {
                            PrimarySetupButton(title: L10n.tr("perm_allow")) {
                                askCamera()
                            }
                        } else if canRetry {
                            PrimarySetupButton(title: L10n.tr("pair_retry")) {
                                askCamera()
                            }
                            Button(L10n.tr("perm_open_settings")) {
                                IosPermissions.shared.openAppSettings()
                            }
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.muted)
                        } else {
                            PrimarySetupButton(title: L10n.tr("perm_open_settings")) {
                                IosPermissions.shared.openAppSettings()
                            }
                        }
                    }
                    .padding(24)
                }
            }
            .aspectRatio(0.9, contentMode: .fit)
            .frame(maxWidth: .infinity)

            if let error = model.pairingError {
                Text(error)
                    .font(.subheadline)
                    .foregroundStyle(BabyPalette.alert)
            }

            Spacer(minLength: 8)

            SecondarySetupButton(title: L10n.tr("scan_type_code"), action: onTypeCode)

            if let onBack {
                Button(L10n.tr("back"), action: onBack)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(BabyPalette.muted)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 4)
            }
        }
        .onAppear {
            refreshCameraState()
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase == .active {
                refreshCameraState()
            }
        }
    }

    private func refreshCameraState() {
        cameraGranted = IosPermissions.shared.has(.camera)
        canRetry = IosPermissions.shared.canAskAgain(.camera)
    }

    private func askCamera() {
        Task {
            let ok = await IosPermissions.shared.request(.camera)
            cameraGranted = ok
            askedCamera = true
            if !ok {
                canRetry = IosPermissions.shared.canAskAgain(.camera)
            }
        }
    }
}

// MARK: - 5. ParentCodeView (Full-screen 6-digit boxes)

struct ParentCodeView: View {
    @Bindable var model: AppModel

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            ParentCodeContent(
                model: model,
                onScanInstead: { model.setupStep = .parentScan },
                onBack: { model.returnToRoleChoice() }
            )
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
    }
}

struct ParentCodeContent: View {
    @Bindable var model: AppModel
    let onScanInstead: () -> Void
    var onBack: (() -> Void)?
    @FocusState private var isCodeFieldFocused: Bool

    private var normalizedDigits: String {
        Pairing.normaliseCode(model.enteredCode)
    }

    private var canSubmit: Bool {
        normalizedDigits.count == Pairing.codeLength && !model.isPairingBusy
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(L10n.tr("code_title"))
                .font(.largeTitle.weight(.bold))
                .foregroundStyle(BabyPalette.fg)
            Text(L10n.tr("code_body"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)

            ZStack {
                // Invisible input capturing native .numberPad typing and paste.
                TextField("", text: $model.enteredCode)
                    .keyboardType(.numberPad)
                    .textContentType(.oneTimeCode)
                    .focused($isCodeFieldFocused)
                    .opacity(0.01)
                    .frame(width: 1, height: 1)
                    .accessibilityIdentifier("pairing_code_input")
                    .onChange(of: model.enteredCode) { _, newValue in
                        let digits = String(Pairing.normaliseCode(newValue).prefix(Pairing.codeLength))
                        if digits != newValue {
                            model.enteredCode = digits
                        }
                        if model.pairingError != nil {
                            model.pairingError = nil
                        }
                        if digits.count == Pairing.codeLength && !model.isPairingBusy {
                            Task { await model.submitPairingCode() }
                        }
                    }

                HStack(spacing: 8) {
                    ForEach(0..<Pairing.codeLength, id: \.self) { index in
                        if index == 3 {
                            Spacer().frame(width: 8)
                        }
                        let char = digitAt(index)
                        let isCurrent = index == normalizedDigits.count && !model.isPairingBusy
                        Text(char)
                            .font(.title.weight(.semibold).monospacedDigit())
                            .foregroundStyle(BabyPalette.fg)
                            .frame(width: 44, height: 58)
                            .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .strokeBorder(isCurrent ? BabyPalette.accent : Color.clear, lineWidth: 2)
                            )
                    }
                }
                .contentShape(Rectangle())
                .onTapGesture {
                    isCodeFieldFocused = true
                }
                .frame(maxWidth: .infinity)
            }
            .padding(.top, 12)

            if model.isPairingBusy {
                HStack(spacing: 10) {
                    ProgressView()
                        .tint(BabyPalette.accent)
                    Text(L10n.tr("joining"))
                        .font(.subheadline)
                        .foregroundStyle(BabyPalette.muted)
                }
                .frame(maxWidth: .infinity)
            }

            if let error = model.pairingError {
                Text(error)
                    .font(.subheadline)
                    .foregroundStyle(BabyPalette.alert)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
            }

            Spacer()

            PrimarySetupButton(title: model.isPairingBusy ? L10n.tr("joining") : L10n.tr("picker_add"), isDisabled: !canSubmit) {
                Task { await model.submitPairingCode() }
            }
            .accessibilityIdentifier("submit_pairing_code")

            Button(L10n.tr("code_scan_instead"), action: onScanInstead)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(BabyPalette.accent)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 4)

            if let onBack {
                Button(L10n.tr("back"), action: onBack)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(BabyPalette.muted)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 4)
            }
        }
        .onAppear {
            isCodeFieldFocused = true
        }
    }

    private func digitAt(_ index: Int) -> String {
        guard index < normalizedDigits.count else { return "" }
        let idx = normalizedDigits.index(normalizedDigits.startIndex, offsetBy: index)
        return String(normalizedDigits[idx])
    }
}

// MARK: - 6. WaitingForApprovalView

struct WaitingForApprovalView: View {
    @Bindable var model: AppModel
    let checkNumber: String

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            VStack {
                Spacer()
                WaitingForApprovalContent(checkNumber: checkNumber) {
                    model.cancelParentJoin()
                }
                Spacer()
            }
            .padding(.horizontal, 24)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
    }
}

// MARK: - 7. ParentPairedView

struct ParentPairedView: View {
    @Bindable var model: AppModel
    let roomId: String
    @State private var babyName = ""
    @FocusState private var nameFocused: Bool

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            VStack(spacing: 14) {
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 14) {
                        SuccessBadgeView()
                            .padding(.top, 8)
                        Text(L10n.tr("paired_title"))
                            .font(.largeTitle.weight(.bold))
                            .foregroundStyle(BabyPalette.fg)
                        Text(L10n.tr("paired_parent_body"))
                            .font(.body)
                            .foregroundStyle(BabyPalette.muted)

                        VStack(alignment: .leading, spacing: 6) {
                            Text(L10n.tr("baby_name_label"))
                                .font(.caption)
                                .foregroundStyle(BabyPalette.muted)
                            TextField(L10n.tr("baby_name_label"), text: $babyName)
                                .textInputAutocapitalization(.words)
                                .submitLabel(.done)
                                .focused($nameFocused)
                                .padding(14)
                                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                                        .strokeBorder(nameFocused ? BabyPalette.accent : BabyPalette.divider, lineWidth: 1.5)
                                )
                                .foregroundStyle(BabyPalette.fg)
                                .onChange(of: babyName) { _, newValue in
                                    if newValue.count > 40 {
                                        babyName = String(newValue.prefix(40))
                                    }
                                }
                        }
                        .padding(.top, 4)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                VStack(spacing: 10) {
                    PrimarySetupButton(title: L10n.tr("done")) {
                        model.finishParentPaired(roomId: roomId, babyName: babyName)
                    }
                    Text(L10n.tr("not_medical"))
                        .font(.caption)
                        .foregroundStyle(BabyPalette.muted)
                        .multilineTextAlignment(.center)
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
            .frame(maxWidth: 540)
            .frame(maxWidth: .infinity)
        }
        .onAppear {
            let existing = model.babyPhones.first(where: { $0.roomId == roomId })?.name ?? ""
            if existing != L10n.tr("mode_baby") {
                babyName = existing
            }
        }
    }
}
