import BabyMonitorShared
import CoreImage.CIFilterBuiltins
import PlainOssUI
import SwiftUI

struct ModeView: View {
    @Environment(\.bmColors) private var c
    @Environment(\.windowWidthClass) private var widthClass
    let interrupted: RunningSession?
    let nowMs: Int64
    let onBaby: () -> Void
    let onParent: () -> Void
    let onStartAgain: () -> Void
    let onDismissInterrupted: () -> Void

    var body: some View {
        BmScreen {
            HStack(spacing: 10) {
                Image(systemName: "moon.fill")
                    .font(.title3)
                    .foregroundStyle(c.accent)
                Text(L10n.string("app_name"))
                    .font(.title3.weight(.semibold))
            }
            .padding(.top, 12)

            if let session = interrupted {
                InterruptedCard(
                    session: session,
                    nowMs: nowMs,
                    onStartAgain: onStartAgain,
                    onDismiss: onDismissInterrupted
                )
            }

            Spacer().frame(height: 6)

            Text(L10n.string("role_title"))
                .font(.largeTitle.weight(.bold))
                .fixedSize(horizontal: false, vertical: true)

            Text(L10n.string("role_subtitle"))
                .font(.body)
                .foregroundStyle(c.muted)
                .fixedSize(horizontal: false, vertical: true)

            if widthClass != .compact {
                HStack(alignment: .top, spacing: 14) {
                    ModeChoiceCard(
                        systemName: "bed.double.fill",
                        title: L10n.string("mode_baby"),
                        subtitle: L10n.string("role_nursery_hint"),
                        action: onBaby
                    )
                    ModeChoiceCard(
                        systemName: "ear.fill",
                        title: L10n.string("mode_parent"),
                        subtitle: L10n.string("role_parent_hint"),
                        action: onParent
                    )
                }
            } else {
                ModeChoiceCard(
                    systemName: "bed.double.fill",
                    title: L10n.string("mode_baby"),
                    subtitle: L10n.string("role_nursery_hint"),
                    action: onBaby
                )

                ModeChoiceCard(
                    systemName: "ear.fill",
                    title: L10n.string("mode_parent"),
                    subtitle: L10n.string("role_parent_hint"),
                    action: onParent
                )
            }

            Spacer(minLength: 16)

            Text(L10n.string("role_privacy"))
                .font(.footnote)
                .foregroundStyle(c.muted)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.bottom, 4)
        }
    }
}

private struct ModeChoiceCard: View {
    @Environment(\.bmColors) private var c
    let systemName: String
    let title: String
    let subtitle: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                ZStack {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(c.surface2)
                        .frame(width: 54, height: 54)
                    Image(systemName: systemName)
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(c.accent)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(title)
                        .font(.headline)
                        .foregroundStyle(c.fg)
                    Text(subtitle)
                        .font(.subheadline)
                        .foregroundStyle(c.muted)
                }
                Spacer()
                Image(systemName: "chevron.forward")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.muted)
            }
            .padding(18)
            .plainGlassSurface(cornerRadius: 24, interactive: true, fallbackFill: c.surface)
        }
        .buttonStyle(.plain)
    }
}

private struct InterruptedCard: View {
    @Environment(\.bmColors) private var c
    let session: RunningSession
    let nowMs: Int64
    let onStartAgain: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        let sameDay = BmFormat.isSameDay(session.aliveAt, now: nowMs)
        let key: String = switch (session.mode, sameDay) {
        case (.parent, true): "interrupted_parent"
        case (.parent, false): "interrupted_parent_on"
        case (_, true): "interrupted_baby"
        case (_, false): "interrupted_baby_on"
        }
        let at = sameDay ? BmFormat.timeOfDay(session.aliveAt) : BmFormat.since(session.aliveAt, now: nowMs)
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                Image(systemName: "bell.badge.fill")
                    .foregroundStyle(c.warn)
                    .font(.title3)
                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.format(key, at))
                        .font(.subheadline.weight(.semibold))
                        .monospacedDigit()
                    Text(L10n.string("interrupted_body"))
                        .font(.caption)
                        .foregroundStyle(c.muted)
                }
            }
            HStack {
                Button(L10n.string("interrupted_start"), action: onStartAgain)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.accent)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                Spacer()
                Button(L10n.string("interrupted_dismiss"), action: onDismiss)
                    .font(.subheadline)
                    .foregroundStyle(c.muted)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
        }
        .padding(14)
        .plainGlassSurface(cornerRadius: 18, fallbackFill: c.surface2)
    }
}

struct PermissionGateView: View {
    @Environment(\.bmColors) private var c
    let permissions: Permissions
    let permission: Permission
    let systemName: String
    let title: String
    let bodyText: String
    let required: Bool
    let onNext: () -> Void

    @State private var denied = false
    @State private var canRetry = true

    var body: some View {
        BmScreen {
            Spacer()
            ZStack {
                RoundedRectangle(cornerRadius: 28, style: .continuous)
                    .fill(c.surface)
                    .frame(width: 88, height: 88)
                Image(systemName: systemName)
                    .font(.system(size: 36, weight: .semibold))
                    .foregroundStyle(c.accent)
            }
            Text(title)
                .font(.largeTitle.weight(.bold))
            Text(bodyText)
                .font(.body)
                .foregroundStyle(c.muted)
            if denied && !canRetry {
                Text(L10n.string("perm_denied"))
                    .font(.subheadline)
                    .foregroundStyle(c.warn)
            }
            Spacer()
            if denied {
                if canRetry {
                    BmPrimaryButton(title: L10n.string("pair_retry")) { requestPermission() }
                    BmSecondaryButton(title: L10n.string("perm_open_settings")) { permissions.openAppSettings() }
                } else {
                    BmPrimaryButton(title: L10n.string("perm_open_settings")) { permissions.openAppSettings() }
                    BmSecondaryButton(title: L10n.string("pair_retry")) { checkAndProceed() }
                }
            } else {
                BmPrimaryButton(title: L10n.string("perm_allow")) { requestPermission() }
            }
            if !required {
                Button(L10n.string("perm_skip"), action: onNext)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.muted)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
            }
        }
    }

    private func checkAndProceed() {
        if permissions.has(permission: permission) {
            onNext()
        } else {
            requestPermission()
        }
    }

    private func requestPermission() {
        permissions.request(permission: permission) { ok in
            let granted = ok.boolValue
            if granted || !required {
                onNext()
            } else {
                denied = true
                canRetry = permissions.canAskAgain(permission: permission)
            }
        }
    }
}

struct NurserySetupView: View {
    let controller: AppController
    let onDone: () -> Void
    @State private var step = 0

    var body: some View {
        let perms = controller.platform.permissions
        if step == 0 && !perms.has(permission: .microphone) {
            PermissionGateView(
                permissions: perms,
                permission: .microphone,
                systemName: "mic.fill",
                title: L10n.string("perm_mic_title"),
                bodyText: L10n.string("perm_mic_body"),
                required: true
            ) {
                step = 1
            }
        } else if !perms.has(permission: .camera) && perms.canAskAgain(permission: .camera) {
            PermissionGateView(
                permissions: perms,
                permission: .camera,
                systemName: "video.fill",
                title: L10n.string("perm_camera_title"),
                bodyText: L10n.string("perm_camera_body"),
                required: false
            ) {
                onDone()
            }
        } else {
            Color.clear.onAppear(perform: onDone)
        }
    }
}

struct QrCodeCard: View {
    @Environment(\.bmColors) private var c
    let link: String

    private static let context = CIContext()

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 26, style: .continuous)
                .fill(Color.white)
                .overlay(
                    RoundedRectangle(cornerRadius: 26, style: .continuous)
                        .strokeBorder(c.surface, lineWidth: 6)
                )
            if let image = generateQr(link) {
                Image(uiImage: image)
                    .interpolation(.none)
                    .resizable()
                    .scaledToFit()
                    .padding(18)
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .frame(maxWidth: 280)
        .accessibilityLabel(L10n.string("pair_show_title"))
    }

    private func generateQr(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let scaled = output.transformed(by: CGAffineTransform(scaleX: 10, y: 10))
        guard let cg = Self.context.createCGImage(scaled, from: scaled.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}

struct ParentRequestCard: View {
    @Environment(\.bmColors) private var c
    let request: ParentRequest
    let onAllow: () -> Void
    let onDeny: () -> Void

    var body: some View {
        let who = BmFormat.friendlyName(request.name) ?? L10n.string("approve_someone")
        VStack(alignment: .leading, spacing: 14) {
            Text(L10n.format("approve_title", who))
                .font(.title2.weight(.bold))
            Text(L10n.string("approve_body"))
                .font(.body)
                .foregroundStyle(c.muted)
            HStack(spacing: 8) {
                Image(systemName: request.via == .code ? "keyboard" : "qrcode")
                    .foregroundStyle(c.accent)
                Text(L10n.string(request.via == .code ? "approve_via_code" : "approve_via_qr"))
                    .font(.subheadline.weight(.semibold))
            }
            Text(L10n.format("approve_check", BmFormat.checkNumberText(request.check)))
                .font(.subheadline)
                .foregroundStyle(c.fg)
                .padding(.vertical, 8)
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(c.surface2, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            HStack(spacing: 12) {
                BmSecondaryButton(title: L10n.string("approve_deny"), action: onDeny)
                BmPrimaryButton(title: L10n.string("approve_allow"), action: onAllow)
            }
        }
        .padding(20)
        .plainGlassSurface(cornerRadius: 24, fallbackFill: c.surface)
    }
}

struct NurseryPairView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let onPaired: (String) -> Void
    let onBack: () -> Void
    var previewLink: String? = nil

    @State private var flow: NurseryPairingFlow?
    @StateObject private var stateObs = FlowObserver<AnyObject>(initial: NurseryPairingStatePreparing.shared)
    @StateObject private var reqObs = FlowObserver<[ParentRequest]>(initial: [])

    var body: some View {
        BmScreen(alignment: .center) {
            HStack {
                BmRoundIconButton(systemName: "chevron.backward", label: L10n.string("back"), action: onBack)
                Spacer()
            }

            if !reqObs.value.isEmpty {
                Spacer()
                ForEach(reqObs.value, id: \.id) { req in
                    ParentRequestCard(
                        request: req,
                        onAllow: { controller.approveParent(id: req.id) },
                        onDeny: { controller.denyParent(id: req.id) }
                    )
                }
                Spacer()
            } else {
                Text(L10n.string("pair_show_title"))
                    .font(.title.weight(.bold))
                    .multilineTextAlignment(.center)
                Text(L10n.string("pair_show_body"))
                    .font(.subheadline)
                    .foregroundStyle(c.muted)
                    .multilineTextAlignment(.center)

                pairContent

                Spacer(minLength: 12)
            }
        }
        .onAppear {
            guard previewLink == nil else { return }
            let f = controller.nurseryPairing()
            flow = f
            f.start()
            stateObs.bind {
                for await val in f.state {
                    await MainActor.run { stateObs.value = val as AnyObject }
                }
            }
            reqObs.bind {
                for await val in controller.parentRequests.requests {
                    await MainActor.run { reqObs.value = val }
                }
            }
        }
        .onDisappear {
            flow?.stop()
        }
        .onChange(of: stateObs.value as? NurseryPairingStatePaired) { _, paired in
            if let paired {
                controller.refresh()
                onPaired(paired.parentName)
            }
        }
    }

    @ViewBuilder
    private var pairContent: some View {
        if let link = previewLink {
            QrCodeCard(link: link)
            HStack(spacing: 10) {
                BreathingDot(color: c.accent)
                Text(L10n.string("pair_waiting")).font(.subheadline)
            }
            Text(L10n.string("pair_show_code"))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(c.accent)
        } else if let ready = stateObs.value as? NurseryPairingStateReady {
            QrCodeCard(link: ready.invite.link())
            HStack(spacing: 10) {
                BreathingDot(color: c.accent)
                Text(L10n.string("pair_waiting")).font(.subheadline)
            }
            switch onEnum(of: ready.code) {
            case .hidden:
                Button(L10n.string("pair_show_code")) { flow?.showCode(refresh: false) }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.accent)
                    .frame(minHeight: 44)
            case .loading:
                Text(L10n.string("pair_preparing"))
                    .font(.subheadline)
                    .foregroundStyle(c.muted)
            case .shown(let shown):
                Text(L10n.string("pair_or_code"))
                    .font(.caption)
                    .foregroundStyle(c.muted)
                Text(Pairing.shared.formatCode(code: shown.code))
                    .font(.system(size: 34, weight: .bold, design: .monospaced))
                    .monospacedDigit()
                    .tracking(4)
                Button(L10n.string("pair_new_code")) { flow?.showCode(refresh: true) }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(c.muted)
                    .frame(minHeight: 44)
            case .failed:
                Text(L10n.string("pair_code_failed"))
                    .font(.caption)
                    .foregroundStyle(c.warn)
                    .multilineTextAlignment(.center)
                Button(L10n.string("pair_retry")) { flow?.showCode(refresh: true) }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.accent)
                    .frame(minHeight: 44)
            }
        } else if let failed = stateObs.value as? NurseryPairingStateFailed {
            Text(L10n.string(failed.error == .network ? "pair_failed_network" : "pair_failed_generic"))
                .font(.body)
                .multilineTextAlignment(.center)
                .padding(16)
                .plainGlassSurface(cornerRadius: 18, fallbackFill: c.surface)
            BmPrimaryButton(title: L10n.string("pair_retry")) { flow?.start() }
        } else {
            ZStack {
                RoundedRectangle(cornerRadius: 26, style: .continuous)
                    .fill(Color.white)
                    .frame(width: 240, height: 240)
                ProgressView()
                    .tint(Color(hex: 0x14152E))
            }
            Text(L10n.string("pair_preparing"))
                .font(.subheadline)
                .foregroundStyle(c.muted)
        }
    }
}

struct NurseryPairedView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let nurseryRoomId: String
    let parentName: String
    let onStartListening: () -> Void
    let onDone: () -> Void

    @State private var babyName = ""
    @State private var sentTest = false

    var body: some View {
        BmScreen(scroll: false) {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 10) {
                        Image(systemName: "checkmark.circle.fill")
                            .font(.title)
                            .foregroundStyle(c.ok)
                        Text(L10n.string("paired_title"))
                            .font(.largeTitle.weight(.bold))
                    }
                    Text(L10n.string("paired_nursery_body"))
                        .font(.body)
                        .foregroundStyle(c.muted)

                    TextField(L10n.string("baby_name_label"), text: $babyName)
                        .padding(14)
                        .background(c.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .onChange(of: babyName) { _, newValue in
                            controller.setBabyName(roomId: nurseryRoomId, name: newValue)
                        }

                    VStack(alignment: .leading, spacing: 8) {
                        Text(L10n.string("setup_tips_title")).font(.headline)
                        Label(L10n.string("tip_place"), systemImage: "ruler")
                        Label(L10n.string("tip_power"), systemImage: "battery.100.bolt")
                        Label(L10n.string("tip_test"), systemImage: "bell.badge")
                    }
                    .font(.subheadline)
                    .foregroundStyle(c.fg)
                    .padding(16)
                    .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)

                    BmSecondaryButton(title: sentTest ? L10n.string("test_alert_sent") : L10n.string("test_alert")) {
                        sentTest = true
                        controller.testAlarm()
                    }
                    Text(L10n.string("not_medical"))
                        .font(.caption)
                        .foregroundStyle(c.muted)
                }
            }
            BmPrimaryButton(title: L10n.string("start_listening"), action: onStartListening)
            Button(L10n.string("done"), action: onDone)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(c.muted)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
    }
}

struct ParentScanView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let onPaired: (ParentPairing) -> Void
    let onTypeCode: () -> Void
    let onBack: () -> Void

    @State private var cameraAllowed = false
    @State private var askedCamera = false
    @State private var canRetryCamera = true
    @State private var checkCode: String?
    @State private var errorMsg: String?
    @State private var joining = false

    var body: some View {
        BmScreen {
            HStack {
                BmRoundIconButton(systemName: "chevron.backward", label: L10n.string("back"), action: onBack)
                Spacer()
            }

            if let checkCode {
                Spacer()
                WaitingApprovalCard(checkCode: checkCode)
                Spacer()
            } else {
                Text(L10n.string("scan_title")).font(.title.weight(.bold))
                Text(L10n.string("scan_body")).font(.subheadline).foregroundStyle(c.muted)

                ZStack {
                    if cameraAllowed {
                        QrScannerView { scanned in
                            guard !joining else { return }
                            joinScan(scanned)
                        }
                    } else {
                        ZStack {
                            RoundedRectangle(cornerRadius: 24, style: .continuous).fill(c.surface)
                            VStack(spacing: 14) {
                                Image(systemName: "camera.fill")
                                    .font(.title)
                                    .foregroundStyle(c.accent)
                                Text(L10n.string("scan_need_camera"))
                                    .font(.subheadline)
                                    .foregroundStyle(c.muted)
                                    .multilineTextAlignment(.center)
                                if !askedCamera {
                                    BmPrimaryButton(title: L10n.string("perm_allow")) { requestCamera() }
                                } else if canRetryCamera {
                                    BmPrimaryButton(title: L10n.string("pair_retry")) { requestCamera() }
                                } else {
                                    BmPrimaryButton(title: L10n.string("perm_open_settings")) {
                                        controller.platform.permissions.openAppSettings()
                                    }
                                }
                            }
                            .padding(20)
                        }
                    }
                }
                .aspectRatio(1, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(c.accent.opacity(0.6), lineWidth: 2))

                if joining {
                    HStack(spacing: 8) {
                        ProgressView().tint(c.accent)
                        Text(L10n.string("joining")).font(.subheadline)
                    }
                }
                if let errorMsg {
                    Text(errorMsg).font(.subheadline).foregroundStyle(c.alert)
                }
                Spacer()
                BmPrimaryButton(title: L10n.string("scan_type_code"), action: onTypeCode)
            }
        }
        .onAppear {
            let perms = controller.platform.permissions
            cameraAllowed = perms.has(permission: .camera)
            canRetryCamera = perms.canAskAgain(permission: .camera)
            if !cameraAllowed && !canRetryCamera { askedCamera = true }
            if let pendingLink = controller.pairingLink.value as? String {
                controller.consumePairingLink()
                joinScan(pendingLink)
            }
        }
    }

    private func requestCamera() {
        let perms = controller.platform.permissions
        perms.request(permission: .camera) { ok in
            cameraAllowed = ok.boolValue
            askedCamera = true
            canRetryCamera = perms.canAskAgain(permission: .camera)
        }
    }

    private func joinScan(_ text: String) {
        joining = true
        errorMsg = nil
        let flow = controller.parentPairing()
        let name = L10n.string("baby_default")
        Task {
            do {
                let pairing = try await flow.joinWithScan(text: text, babyName: name) { check in
                    Task { @MainActor in self.checkCode = check }
                }
                await MainActor.run {
                    joining = false
                    controller.refresh()
                    onPaired(pairing)
                }
            } catch {
                await MainActor.run {
                    joining = false
                    checkCode = nil
                    errorMsg = mapPairingError(error)
                }
            }
        }
    }
}

struct ParentCodeView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let onPaired: (ParentPairing) -> Void
    let onScanInstead: () -> Void
    let onBack: () -> Void

    @State private var code = ""
    @State private var checkCode: String?
    @State private var errorMsg: String?
    @State private var joining = false

    var body: some View {
        BmScreen {
            HStack {
                BmRoundIconButton(systemName: "chevron.backward", label: L10n.string("back"), action: onBack)
                Spacer()
            }

            if let checkCode {
                Spacer()
                WaitingApprovalCard(checkCode: checkCode)
                Spacer()
            } else {
                Text(L10n.string("code_title")).font(.title.weight(.bold))
                Text(L10n.string("code_body")).font(.subheadline).foregroundStyle(c.muted)

                TextField("000 000", text: $code)
                    .keyboardType(.numberPad)
                    .font(.system(size: 32, weight: .bold, design: .monospaced))
                    .monospacedDigit()
                    .multilineTextAlignment(.center)
                    .padding(18)
                    .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)
                    .onChange(of: code) { _, newValue in
                        let digits = String(newValue.filter(\.isNumber).prefix(6))
                        let changed = digits != code
                        if changed { code = digits }
                        errorMsg = nil
                        if changed && digits.count == 6 && !joining { submitCode(digits) }
                    }

                if joining {
                    HStack(spacing: 8) {
                        ProgressView().tint(c.accent)
                        Text(L10n.string("joining")).font(.subheadline)
                    }
                }
                if let errorMsg {
                    Text(errorMsg).font(.subheadline).foregroundStyle(c.alert)
                }
                Spacer()
                BmPrimaryButton(
                    title: L10n.string("code_pair_cta"),
                    enabled: code.count == 6 && !joining
                ) {
                    submitCode(code)
                }
                BmSecondaryButton(title: L10n.string("code_scan_instead"), action: onScanInstead)
            }
        }
    }

    private func submitCode(_ digits: String) {
        joining = true
        errorMsg = nil
        let flow = controller.parentPairing()
        let name = L10n.string("baby_default")
        Task {
            do {
                let pairing = try await flow.joinWithCode(code: digits, babyName: name) { check in
                    Task { @MainActor in self.checkCode = check }
                }
                await MainActor.run {
                    joining = false
                    controller.refresh()
                    onPaired(pairing)
                }
            } catch {
                await MainActor.run {
                    joining = false
                    checkCode = nil
                    errorMsg = mapPairingError(error)
                }
            }
        }
    }
}

struct ParentPairedView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let pairing: ParentPairing
    let onStartMonitoring: () -> Void
    let onDone: () -> Void

    @State private var babyName: String

    init(controller: AppController, pairing: ParentPairing, onStartMonitoring: @escaping () -> Void, onDone: @escaping () -> Void) {
        self.controller = controller
        self.pairing = pairing
        self.onStartMonitoring = onStartMonitoring
        self.onDone = onDone
        self._babyName = State(initialValue: pairing.babyName)
    }

    var body: some View {
        BmScreen {
            Spacer()
            HStack(spacing: 10) {
                Image(systemName: "checkmark.circle.fill")
                    .font(.title)
                    .foregroundStyle(c.ok)
                Text(L10n.string("paired_title"))
                    .font(.largeTitle.weight(.bold))
            }
            Text(L10n.format("paired_with", pairing.babyPhoneName))
                .font(.headline)
            Text(L10n.string("paired_parent_body"))
                .font(.body)
                .foregroundStyle(c.muted)

            TextField(L10n.string("baby_name_label"), text: $babyName)
                .padding(14)
                .background(c.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .onChange(of: babyName) { _, newValue in
                    controller.setBabyName(roomId: pairing.roomId, name: newValue)
                }
            Spacer()
            BmPrimaryButton(title: L10n.string("start_listening"), action: onStartMonitoring)
            Button(L10n.string("done"), action: onDone)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(c.muted)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
    }
}

private struct WaitingApprovalCard: View {
    @Environment(\.bmColors) private var c
    let checkCode: String

    var body: some View {
        VStack(spacing: 14) {
            ProgressView().tint(c.accent)
            Text(L10n.string("wait_title"))
                .font(.title3.weight(.bold))
                .multilineTextAlignment(.center)
            Text(L10n.string("wait_body"))
                .font(.subheadline)
                .foregroundStyle(c.muted)
                .multilineTextAlignment(.center)
            Text(BmFormat.checkNumberText(checkCode))
                .font(.system(size: 36, weight: .bold, design: .monospaced))
                .tracking(4)
                .foregroundStyle(c.accent)
        }
        .padding(24)
        .plainGlassSurface(cornerRadius: 24, fallbackFill: c.surface)
    }
}

private func mapPairingError(_ error: Error) -> String {
    guard let failure = (error as NSError).kotlinException as? PairingFailure else {
        return L10n.string("err_network")
    }
    switch failure.error {
    case .codeWrong: return L10n.string("err_code_wrong")
    case .codeExpired: return L10n.string("err_code_expired")
    case .rateLimited: return L10n.string("err_rate_limited")
    case .roomFull: return L10n.string("err_room_full")
    case .notAPairingCode: return L10n.string("err_not_code")
    case .notApproved: return L10n.string("err_not_approved")
    case .network: return L10n.string("err_network")
    default: return L10n.string("pair_failed_generic")
    }
}
