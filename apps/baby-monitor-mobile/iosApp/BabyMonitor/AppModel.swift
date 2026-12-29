import BabyMonitorCore
import Foundation
import LiveKitWebRTC
import Observation
import UIKit

enum SetupStep: Equatable {
    case nurserySetup
    case nurseryPair
    case parentScan
    case parentCode
    case parentWaiting(checkNumber: String)
}

enum NurseryStopState: Equatable {
    case listening
    case stopping
    case stopped
    case unreachable
}

struct ParentStoppedState: Equatable {
    let roomId: String
    let nursery: NurseryStopState
    let offerUntilMs: Int64
}

@MainActor
@Observable
final class AppModel {
    static let defaultServerURL = URL(string: "https://babymonitor.plainoss.app")!

    var role: AppRole? {
        didSet { persistIfNeeded { sessionStore.saveRole(role) } }
    }
    var setupStep: SetupStep?
    var settings: AppSettings = AppSettings() {
        didSet {
            alertDetector.mode = settings.alertMode
            persistIfNeeded { sessionStore.saveSettings(settings) }
        }
    }
    var sessionState: SessionState = .quiet
    var heard: Heard = .quiet
    var isListening = false
    var isMonitoring = false
    var isDimmed = false
    var isTalking = false
    var isVideoActive = false
    var isConnected = false
    var remoteVideoTrack: Any?
    var nurseryProblem: NurseryProblem?
    var nurserySinceMs: Int64 = 0
    var nurseryBattery: Int?
    var nurseryCharging: Bool?
    var nurseryCanFlip = false
    var nurseryHasTorch = false
    var nurseryFront = false
    var pairedParentDeviceIds: [String: String] = [:]
    var onlineParentIds: Set<String> = []
    var topSounds: [HeardSound] = []
    var linkDropSinceMs: Int64?
    var linkLostAlarmActive = false
    var howlCutDb: Float = 0
    var batteryPercent: Int = 100
    var isCharging = false
    var pendingPairingCheck: String?
    var pendingPairingName: String?
    var pendingPairingDevice: PendingDevice?
    var waitingForApprovalCheck: String?
    var snoozedUntilMs: Int64?
    var pairingCode: String = "" {
        didSet { persistIfNeeded { sessionStore.savePairingCode(pairingCode) } }
    }
    var inviteExpiresAt: Int64? {
        didSet { persistIfNeeded { sessionStore.saveInviteExpiresAt(inviteExpiresAt) } }
    }
    var enteredCode: String = ""
    var isPairingBusy = false
    var isCodeVisible = false
    var isCodeLoading = false
    var codeError: String?
    var pairingError: String?
    var activeInvite: PairingInvite? {
        didSet { persistIfNeeded { sessionStore.saveActiveInvite(activeInvite) } }
    }
    var pairedParentNames: [String] = [] {
        didSet { persistIfNeeded { sessionStore.savePairedParentNames(pairedParentNames) } }
    }
    var hasPairedNursery: Bool { !pairedParentNames.isEmpty }
    var notificationPrompted = false {
        didSet { persistIfNeeded { sessionStore.saveNotificationPrompted(notificationPrompted) } }
    }
    var nightLog: NightLog = NightLog()
    var babyPhones: [BabyPhoneEntry] = [] {
        didSet { persistIfNeeded { sessionStore.saveBabyPhones(babyPhones) } }
    }
    var activeRoomId: String? {
        didSet { persistIfNeeded { sessionStore.saveActiveRoomId(activeRoomId) } }
    }
    var lastAlertText: String?
    var alertStartedAtMs: Int64?
    var isTestAlert = false
    var stopOffer: ParentStoppedState?
    var nightOverride = false
    var nightOverrideUntilMs: Int64 = 0
    var apnsTokenHex: String? {
        didSet { persistIfNeeded { sessionStore.saveApnsTokenHex(apnsTokenHex) } }
    }
    var showSettings = false
    var showPairing = false
    var showTonight = false
    var showHearsSheet = false
    var showBabyPhonePicker = false
    var showLightSheet = false
    var showCameraCheck = false
    var showCameraCheckBanner = false
    var showMicPermissionDeniedAlert = false
    var renameBannerRoomId: String?

    let keyStore: any DeviceKey
    let deviceId: String
    let deviceName: String
    let serverURL: URL
    let apiClient: any SignalApiServing
    let signalClient: any SignalSocketServing
    let sessionStore: PersistedSessionStore
    let alertDetector = AlertDetector()
    let heardTracker = HeardTracker()
    let howlGuard = HowlGuard()
    let roomLevel = RoomLevel()

    static let stopOfferDurationMs: Int64 = 15_000
    static let linkLostAfterMs: Int64 = 30_000
    private static let statusHeartbeatSeconds = 10

    var linkLostAfterMs: Int64 = AppModel.linkLostAfterMs
    var snoozeMinuteSeconds: Double = 60
    var approvalPollMaxIterations = 300
    var approvalPollInterval: Duration = .seconds(2)

    private let preview: Bool
    private let skipHardware: Bool
    private var isRestoring = false
    private let soundPlayer = SoundPlayer()
    private let previewKeyStore: DeviceKeyStore?
    private var snoozeTask: Task<Void, Never>?
    private var stopOfferTask: Task<Void, Never>?
    private var statusHeartbeatTask: Task<Void, Never>?
    private var approvalPollTask: Task<Void, Never>?
    private var linkLostTask: Task<Void, Never>?
    private var videoAutoStopTask: Task<Void, Never>?
    private var hasBeenConnectedThisSession = false
    private var hasWarnedLowBatteryThisSession = false
    private var peerLink: PeerLink?
    private var peerLinkRole: DeviceRole?
    private var peerLinkRoomId: String?
    private var iceServers: [IceServer] = []
    private var babyPeerId: String?
    private var webRtcMedia: WebRtcMedia?
    private var nurseryMic: NurseryMic?
    private var rtcPeers: [String: RtcPeer] = [:]
    private var rtcSessions: [String: String] = [:]
    private var rtcBridges: [String: AppPeerListener] = [:]
    private var activeAlertStartedAtMs: Int64?
    private var lastRoomSamplesBuffer = Data()
    private var pcmFrameAccum: [Float] = []

    init(
        serverURL: URL? = nil,
        preview: Bool = false,
        uiTestMode: Bool = false,
        apiClient: (any SignalApiServing)? = nil,
        signalClient: (any SignalSocketServing)? = nil,
        sessionStore: PersistedSessionStore? = nil,
        keyStore: (any DeviceKey)? = nil,
        deviceId: String? = nil,
        deviceName: String? = nil
    ) {
        self.preview = preview
        self.skipHardware = preview || uiTestMode
        let configuredURL: URL
        if let serverURL {
            configuredURL = serverURL
        } else if let plist = Bundle.main.object(forInfoDictionaryKey: "BMServerURL") as? String,
                  let parsed = URL(string: plist),
                  !plist.isEmpty {
            #if DEBUG
            configuredURL = parsed
            #else
            if parsed.scheme?.lowercased() == "https" {
                configuredURL = parsed
            } else {
                AppLog.app.error("Ignoring non-https BMServerURL in release build")
                configuredURL = Self.defaultServerURL
            }
            #endif
        } else {
            configuredURL = Self.defaultServerURL
        }
        self.serverURL = configuredURL
        self.apiClient = apiClient ?? SignalApiClient(baseURL: configuredURL)
        self.signalClient = signalClient ?? SignalWebSocketClient(baseURL: configuredURL)
        self.sessionStore = sessionStore ?? (preview ? .inMemory() : PersistedSessionStore())

        if preview {
            let store = DeviceKeyStore()
            self.previewKeyStore = store
            self.keyStore = keyStore ?? store
            self.deviceId = deviceId ?? "preview-device-id"
            self.deviceName = deviceName ?? "Preview iPhone"
            self.isRestoring = true
            self.babyPhones = [
                BabyPhoneEntry(
                    roomId: "room-1",
                    name: "Nursery iPhone",
                    status: .listening,
                    pairKey: Data(repeating: 1, count: 32)
                ),
            ]
            self.activeRoomId = "room-1"
            self.batteryPercent = 86
            self.isCharging = true
            self.isRestoring = false
        } else {
            let resolvedKey: any DeviceKey
            let resolvedId: String
            if let keyStore {
                self.previewKeyStore = nil
                resolvedKey = keyStore
                resolvedId = deviceId ?? Base64Url.encode(DeviceCrypto.randomBytes(16))
            } else {
                let realStore = DeviceKeyStore()
                self.previewKeyStore = realStore
                resolvedKey = realStore
                resolvedId = deviceId ?? realStore.deviceId()
            }
            self.keyStore = resolvedKey
            self.deviceId = resolvedId
            self.deviceName = deviceName ?? UIDevice.current.name
            restorePersistedState()
            UIDevice.current.isBatteryMonitoringEnabled = true
            refreshBattery()
        }
    }

    private func restorePersistedState() {
        isRestoring = true
        defer { isRestoring = false }
        // SPEC.md §1: Every launch begins on the role choice screen.
        role = nil
        let restoredSettings = sessionStore.loadSettings()
        settings = restoredSettings
        alertDetector.mode = restoredSettings.alertMode
        babyPhones = sessionStore.loadBabyPhones()
        activeRoomId = sessionStore.loadActiveRoomId()
        activeInvite = sessionStore.loadActiveInvite()
        pairingCode = sessionStore.loadPairingCode()
        inviteExpiresAt = sessionStore.loadInviteExpiresAt()
        apnsTokenHex = sessionStore.loadApnsTokenHex()
        pairedParentNames = sessionStore.loadPairedParentNames()
        notificationPrompted = sessionStore.loadNotificationPrompted()
    }

    private func persistIfNeeded(_ action: () -> Void) {
        guard !preview, !isRestoring else { return }
        action()
    }

    func refreshBattery() {
        let level = UIDevice.current.batteryLevel
        if level >= 0 {
            batteryPercent = Int((level * 100).rounded())
        }
        let state = UIDevice.current.batteryState
        isCharging = (state == .charging || state == .full)
    }

    func chooseRole(_ newRole: AppRole) {
        role = newRole
        pairingError = nil
        codeError = nil
        isCodeVisible = false
        waitingForApprovalCheck = nil
        if newRole == .parent {
            isMonitoring = false
            // Defer APNs permission prompt until ParentPaired "Done" (or entering ParentHome when already paired).
            setupStep = babyPhones.isEmpty ? .parentScan : nil
        } else {
            if activeRoomId == nil {
                activeRoomId = Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
            }
            setupStep = hasPairedNursery ? nil : .nurserySetup
        }
    }

    func resumeRole(_ newRole: AppRole) {
        role = newRole
        pairingError = nil
        codeError = nil
        isCodeVisible = false
        waitingForApprovalCheck = nil
        if newRole == .baby {
            if activeRoomId == nil {
                activeRoomId = Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
            }
            if !IosPermissions.shared.has(.microphone) {
                setupStep = .nurserySetup
            } else {
                setupStep = nil
                startListening()
            }
        } else {
            setupStep = nil
            if activeRoomId != nil {
                startMonitoring()
            }
        }
    }

    func requestNotificationPermissionIfNeeded() {
        guard !skipHardware, !notificationPrompted else { return }
        notificationPrompted = true
        Task {
            _ = await PushNotificationManager.shared.requestAuthorization()
            UIApplication.shared.registerForRemoteNotifications()
        }
    }

    func cancelParentJoin() {
        let roomId = activeRoomId
        approvalPollTask?.cancel()
        approvalPollTask = nil
        waitingForApprovalCheck = nil
        enteredCode = ""
        pairingError = nil
        if case .parentWaiting = setupStep {
            setupStep = .parentScan
        }
        if let roomId {
            babyPhones.removeAll { $0.roomId == roomId }
            if activeRoomId == roomId {
                activeRoomId = babyPhones.first?.roomId
            }
            let client = apiClient
            let id = deviceId
            let key = keyStore
            Task {
                try? await client.removeDevice(roomId: roomId, deviceId: id, key: key, targetId: id)
            }
        }
    }

    func startMonitoring() {
        guard role == .parent, activeRoomId != nil else { return }
        dismissStopOffer()
        isMonitoring = true
        let now = nowMs()
        nightLog.append(NightEvent(kind: .sessionStart, atMs: now), nowMs: now)
        connectSignal(listening: false)
        syncApnsToken()
    }

    func stopMonitoring() {
        guard role == .parent else {
            stopSession()
            return
        }
        let roomId = activeRoomId
        stopSession()
        if let roomId {
            let until = nowMs() + Self.stopOfferDurationMs
            stopOffer = ParentStoppedState(roomId: roomId, nursery: .listening, offerUntilMs: until)
            stopOfferTask?.cancel()
            stopOfferTask = Task { [weak self] in
                try? await Task.sleep(for: .milliseconds(Int(Self.stopOfferDurationMs)))
                guard !Task.isCancelled else { return }
                await MainActor.run {
                    if self?.stopOffer?.nursery == .listening {
                        self?.stopOffer = nil
                    }
                }
            }
        }
    }

    func stopNurseryFromOffer() {
        guard let offer = stopOffer else { return }
        stopOfferTask?.cancel()
        stopOffer = ParentStoppedState(roomId: offer.roomId, nursery: .stopping, offerUntilMs: offer.offerUntilMs)
        if preview {
            stopOffer = ParentStoppedState(roomId: offer.roomId, nursery: .stopped, offerUntilMs: offer.offerUntilMs)
            return
        }
        Task { [weak self] in
            guard let self else { return }
            let ok = self.sendToBaby(.cmd(CommandMsg(name: CommandMsg.stopSession, on: true)))
            if let idx = self.babyPhones.firstIndex(where: { $0.roomId == offer.roomId }) {
                self.babyPhones[idx].status = ok ? .notListening : .unreachable
            }
            self.stopOffer = ParentStoppedState(
                roomId: offer.roomId,
                nursery: ok ? .stopped : .unreachable,
                offerUntilMs: offer.offerUntilMs
            )
            try? await Task.sleep(for: .seconds(5))
            guard !Task.isCancelled else { return }
            await MainActor.run {
                if self.stopOffer?.roomId == offer.roomId, self.stopOffer?.nursery != .listening {
                    self.stopOffer = nil
                }
            }
        }
    }

    func dismissStopOffer() {
        stopOfferTask?.cancel()
        stopOfferTask = nil
        stopOffer = nil
    }

    /// Night palette evaluation matching Android `App.kt:110-118`.
    func isNightPaletteActive(now: Date = Date()) -> Bool {
        let nowMsVal = Int64(now.timeIntervalSince1970 * 1_000)
        if isMonitoring && nowMsVal < nightOverrideUntilMs {
            return nightOverride
        }
        switch settings.nightMode {
        case .on:
            return isMonitoring
        case .off:
            return false
        case .auto:
            return isMonitoring && BabyThemeColors.isNightHour(date: now)
        }
    }

    func toggleNightOverride() {
        let currentlyNight = isNightPaletteActive()
        nightOverride = !currentlyNight
        // Keep override active until 7:00 a.m. next morning (or 12 hours max).
        let cal = Calendar.current
        let now = Date()
        var comps = cal.dateComponents([.year, .month, .day], from: now)
        comps.hour = 7
        comps.minute = 0
        let morning = cal.date(from: comps).flatMap { $0 > now ? $0 : cal.date(byAdding: .day, value: 1, to: $0) }
        nightOverrideUntilMs = Int64((morning ?? now.addingTimeInterval(12 * 3_600)).timeIntervalSince1970 * 1_000)
    }

    func setNightLight(on: Bool, level: Double? = nil, torch: Bool = false) {
        if !on && !torch {
            settings.nightLightOn = false
            settings.nightLightTorch = false
        } else if torch {
            settings.nightLightTorch = true
            settings.nightLightOn = true
        } else {
            let clamped = max(0.05, min(1.0, level ?? settings.nightLightLevel))
            settings.nightLightTorch = false
            settings.nightLightLevel = clamped
            settings.nightLightOn = true
        }
        if role == .parent {
            let lvl = settings.nightLightOn ? Float(settings.nightLightLevel) : 0
            _ = sendToBaby(.cmd(CommandMsg(
                name: CommandMsg.glow,
                on: settings.nightLightOn,
                level: lvl,
                torch: settings.nightLightTorch
            )))
        } else if role == .baby {
            webRtcMedia?.setTorch(on: settings.nightLightTorch)
            broadcastStatusToParents()
        }
    }

    func setAlertMode(_ mode: AlertMode) {
        settings.alertMode = mode
        if role == .parent {
            _ = sendToBaby(.settings(SettingsMsg(alertMode: mode)))
        }
    }

    func renameBabyPhone(roomId: String, name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) else { return }
        babyPhones[idx].name = trimmed.isEmpty ? L10n.tr("mode_baby") : String(trimmed.prefix(40))
    }

    func unpairParentPhone(at index: Int) {
        guard pairedParentNames.indices.contains(index) else { return }
        let label = pairedParentNames.remove(at: index)
        let targetId = pairedParentDeviceIds.removeValue(forKey: label)
        if let targetId, let roomId = activeRoomId {
            onlineParentIds.remove(targetId)
            peerLink?.forget(peerId: targetId)
            closeRtcPeer(for: targetId)
            let client = apiClient
            let id = deviceId
            let key = keyStore
            Task {
                try? await client.removeDevice(roomId: roomId, deviceId: id, key: key, targetId: targetId)
            }
        }
        if pairedParentNames.isEmpty {
            stopSession()
            activeRoomId = nil
            pairedParentDeviceIds = [:]
            onlineParentIds = []
            activeInvite = nil
            pairingCode = ""
            inviteExpiresAt = nil
            isCodeVisible = false
            codeError = nil
            setupStep = .nurserySetup
        }
    }

    func unpairAllParentPhones() {
        let roomId = activeRoomId
        stopSession()
        activeRoomId = nil
        pairedParentNames = []
        pairedParentDeviceIds = [:]
        onlineParentIds = []
        activeInvite = nil
        pairingCode = ""
        inviteExpiresAt = nil
        isCodeVisible = false
        codeError = nil
        setupStep = .nurserySetup
        if let roomId {
            let client = apiClient
            let id = deviceId
            let key = keyStore
            Task {
                try? await client.removeDevice(roomId: roomId, deviceId: id, key: key, targetId: id)
            }
        }
    }

    func testAlertSound() {
        if settings.gentleChime {
            soundPlayer.startAlarm(kind: .test)
            Task { [weak self] in
                try? await Task.sleep(for: .seconds(2))
                await MainActor.run {
                    if self?.sessionState != .alert {
                        self?.soundPlayer.stopAlarm()
                    }
                }
            }
        } else {
            soundPlayer.startAlarm(kind: .cry)
            Task { [weak self] in
                try? await Task.sleep(for: .seconds(2))
                await MainActor.run {
                    if self?.sessionState != .alert {
                        self?.soundPlayer.stopAlarm()
                    }
                }
            }
        }
    }

    func handleAlertNotificationTap() {
        if role != .parent && !babyPhones.isEmpty {
            role = .parent
        }
        if role == .parent && activeRoomId != nil && !isMonitoring {
            startMonitoring()
        }
    }

    func returnToRoleChoice() {
        stopSession()
        setupStep = nil
        showCameraCheckBanner = false
        showMicPermissionDeniedAlert = false
        renameBannerRoomId = nil
        isCodeVisible = false
        codeError = nil
        pairingError = nil
        waitingForApprovalCheck = nil
        role = nil
    }

    func startListening() {
        isListening = true
        sessionState = .quiet
        nurseryProblem = nil
        let now = nowMs()
        nurserySinceMs = now
        nightLog.append(NightEvent(kind: .sessionStart, atMs: now), nowMs: now)
        if activeRoomId == nil {
            activeRoomId = Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
        }
        if !skipHardware {
            startNurseryAudioPipeline()
        }
        connectSignal(listening: true)
    }

    func stopListening() {
        stopSession()
    }

    func stopSession() {
        let wasConnected = isConnected
        if wasConnected, let link = peerLink {
            for peerId in link.readyPeers {
                if let frame = link.seal(.bye(ByeMsg()), to: peerId) {
                    sendSealedFrame(frame)
                }
            }
        }
        stopStatusHeartbeat()
        stopNurseryAudioPipeline()
        closeAllRtcPeers()
        peerLink?.reset()
        approvalPollTask?.cancel()
        approvalPollTask = nil
        linkLostTask?.cancel()
        linkLostTask = nil
        videoAutoStopTask?.cancel()
        videoAutoStopTask = nil
        hasBeenConnectedThisSession = false
        hasWarnedLowBatteryThisSession = false
        linkDropSinceMs = nil
        linkLostAlarmActive = false
        onlineParentIds.removeAll()
        topSounds = []
        isListening = false
        isMonitoring = false
        isDimmed = false
        isTalking = false
        isVideoActive = false
        remoteVideoTrack = nil
        nurseryProblem = nil
        activeAlertStartedAtMs = nil
        sessionState = .quiet
        heard = .quiet
        lastAlertText = nil
        alertStartedAtMs = nil
        isTestAlert = false
        cancelSnooze()
        soundPlayer.stopAlarm()
        Notifier.shared.clearAlert()
        Notifier.shared.clearWarning()
        let client = signalClient
        Task {
            await client.sendLeave()
            await client.disconnect()
        }
        isConnected = false
    }

    var isSnoozed: Bool {
        guard let until = snoozedUntilMs else { return false }
        return nowMs() < until
    }

    func snoozeAlerts(minutes: Int = 5) {
        snoozeTask?.cancel()
        snoozeTask = nil
        linkLostTask?.cancel()
        linkLostTask = nil
        let durationMs = Int64((Double(minutes) * snoozeMinuteSeconds * 1_000).rounded())
        let until = nowMs() + durationMs
        snoozedUntilMs = until
        sessionState = .quiet
        lastAlertText = nil
        linkLostAlarmActive = false
        soundPlayer.stopAlarm()
        Notifier.shared.clearAlert()
        Notifier.shared.clearWarning()
        snoozeTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(max(1, Int(durationMs))))
            guard !Task.isCancelled else { return }
            await MainActor.run {
                guard let self, self.snoozedUntilMs == until else { return }
                self.snoozedUntilMs = nil
                self.rearmLinkLostCheckIfStillDropped()
            }
        }
    }

    func cancelSnooze() {
        snoozeTask?.cancel()
        snoozeTask = nil
        snoozedUntilMs = nil
        rearmLinkLostCheckIfStillDropped()
    }

    private func rearmLinkLostCheckIfStillDropped() {
        guard role == .parent,
              isMonitoring,
              hasBeenConnectedThisSession,
              linkDropSinceMs != nil else {
            return
        }
        scheduleLinkLostCheckIfNeeded()
    }

    func triggerTestAlert() {
        let now = nowMs()
        sessionState = .alert
        heard = .crying
        alertStartedAtMs = now
        isTestAlert = true
        let name = activeBabyName
        let title = L10n.tr("alert_test")
        let body = L10n.tr("alert_body")
        lastAlertText = title
        nightLog.append(NightEvent(kind: .alert, atMs: now, note: name), nowMs: now)
        if role == .baby {
            broadcastToParents(.alert(AlertMsg(mode: settings.alertMode, test: true, level: 0, startedAt: now)))
        }
        Notifier.shared.postAlert(title: title, body: body)
        soundPlayer.startAlarm(kind: .test)
    }

    func acknowledgeAlert() {
        sessionState = .quiet
        heard = .quiet
        lastAlertText = nil
        alertStartedAtMs = nil
        isTestAlert = false
        soundPlayer.stopAlarm()
        Notifier.shared.clearAlert()
        let now = nowMs()
        nightLog.append(NightEvent(kind: .alertEnd, atMs: now), nowMs: now)
    }

    func restoreHowlVolume() {
        howlGuard.restore()
        howlCutDb = 0
    }

    func handleApnsToken(hex: String, sandbox: Bool) {
        apnsTokenHex = hex
        syncApnsToken(sandbox: sandbox)
    }

    func syncApnsToken(sandbox: Bool = PushNotificationManager.isSandboxBuild) {
        guard let roomId = activeRoomId,
              let hex = apnsTokenHex,
              !hex.isEmpty,
              role == .parent else {
            return
        }
        let client = apiClient
        let id = deviceId
        let key = keyStore
        Task {
            do {
                try await client.registerPushToken(
                    roomId: roomId,
                    deviceId: id,
                    key: key,
                    tokenHex: hex,
                    sandbox: sandbox
                )
            } catch {
                AppLog.push.error("Failed to sync APNs token: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    // MARK: - Signaling

    func toggleVideo() {
        setVideo(enabled: !isVideoActive)
    }

    func setVideo(enabled: Bool) {
        if enabled && role == .parent && !isMonitoring {
            return
        }
        isVideoActive = enabled
        videoAutoStopTask?.cancel()
        videoAutoStopTask = nil
        if enabled && settings.videoAutoStopMinutes > 0 {
            let minutes = settings.videoAutoStopMinutes
            videoAutoStopTask = Task { [weak self] in
                try? await Task.sleep(for: .seconds(minutes * 60))
                guard !Task.isCancelled else { return }
                await MainActor.run {
                    if self?.isVideoActive == true {
                        self?.setVideo(enabled: false)
                    }
                }
            }
        }
        guard role == .parent else { return }
        guard let babyId = resolvedBabyPeerId() else {
            if !enabled { remoteVideoTrack = nil }
            return
        }
        if enabled {
            if rtcPeers[babyId] == nil {
                startParentOffer(to: babyId, talk: isTalking, video: true)
            } else {
                _ = sendToBaby(.cmd(CommandMsg(name: CommandMsg.video, on: true)))
            }
        } else {
            _ = sendToBaby(.cmd(CommandMsg(name: CommandMsg.video, on: false)))
            remoteVideoTrack = nil
            if !isTalking {
                if let session = rtcSessions[babyId] {
                    _ = sendToBaby(.hangup(HangupMsg(session: session)))
                }
                closeRtcPeer(for: babyId)
            }
        }
    }

    func toggleTalk() {
        setTalking(enabled: !isTalking)
    }

    func setTalking(enabled: Bool) {
        if enabled && role == .parent && !isMonitoring {
            return
        }
        if enabled && !preview && !IosPermissions.shared.has(.microphone) {
            if IosPermissions.shared.canAskAgain(.microphone) {
                Task { @MainActor in
                    _ = await IosPermissions.shared.request(.microphone)
                }
            } else {
                showMicPermissionDeniedAlert = true
            }
            return
        }
        if !enabled && !isTalking {
            return
        }
        isTalking = enabled
        guard role == .parent else { return }
        guard let babyId = resolvedBabyPeerId() else { return }
        _ = sendToBaby(.cmd(CommandMsg(name: CommandMsg.talk, on: enabled)))
        if enabled && rtcPeers[babyId] == nil {
            startParentOffer(to: babyId, talk: true, video: isVideoActive)
        } else {
            rtcPeers[babyId]?.setTalking(enabled)
        }
    }

    func flipNurseryCamera(front: Bool) {
        if role == .parent {
            _ = sendToBaby(.cmd(CommandMsg(name: CommandMsg.camera, on: true, front: front)))
        } else if role == .baby {
            webRtcMedia?.setCameraFacing(front: front)
            nurseryFront = front
            broadcastStatusToParents()
        }
    }

    private func currentPairKey() -> Data? {
        guard let roomId = activeRoomId else { return nil }
        if role == .baby {
            guard let invite = activeInvite, invite.roomId == roomId else { return nil }
            return Pairing.pairKey(roomId: roomId, secret: invite.secret)
        } else if role == .parent {
            return babyPhones.first(where: { $0.roomId == roomId })?.pairKey
        }
        return nil
    }

    private func ensurePeerLink() -> PeerLink? {
        guard let appRole = role, let roomId = activeRoomId else { return nil }
        let deviceRole: DeviceRole = (appRole == .baby) ? .baby : .parent
        if let existing = peerLink, peerLinkRole == deviceRole, peerLinkRoomId == roomId {
            return existing
        }
        guard let pairKey = currentPairKey() else { return nil }
        let link = PeerLink(role: deviceRole) { _ in pairKey }
        self.peerLink = link
        self.peerLinkRole = deviceRole
        self.peerLinkRoomId = roomId
        return link
    }

    private func resolvedBabyPeerId() -> String? {
        if let babyPeerId, peerLink?.isReady(peerId: babyPeerId) == true {
            return babyPeerId
        }
        return peerLink?.readyPeers.first
    }

    private func sendSealedFrame(_ frame: PeerLink.SealedFrame) {
        let client = signalClient
        Task {
            try? await client.sendSealed(type: frame.type, to: frame.to, box: frame.box)
        }
    }

    @discardableResult
    private func sendToBaby(_ message: PeerMessage) -> Bool {
        guard let link = ensurePeerLink(),
              let peerId = resolvedBabyPeerId(),
              let frame = link.seal(message, to: peerId) else {
            return false
        }
        sendSealedFrame(frame)
        return true
    }

    private func broadcastToParents(_ message: PeerMessage) {
        guard role == .baby, let link = ensurePeerLink() else { return }
        for peerId in link.readyPeers {
            if let frame = link.seal(message, to: peerId) {
                sendSealedFrame(frame)
            }
        }
    }

    private func currentStatusMsg() -> StatusMsg {
        refreshBattery()
        let cams = webRtcMedia?.cameras
        return StatusMsg(
            level: 0,
            state: sessionState,
            battery: batteryPercent,
            charging: isCharging,
            camera: rtcPeers.values.contains(where: { $0.sendsVideo }),
            talk: false,
            since: nurserySinceMs,
            glowLevel: settings.nightLightOn ? Float(settings.nightLightLevel) : 0,
            torch: settings.nightLightTorch,
            front: nurseryFront,
            canFlip: (cams?.hasBack == true && cams?.hasFront == true),
            hasTorch: cams?.hasTorch ?? false,
            torchLeftS: 0,
            problem: nurseryProblem,
            hears: heard,
            top: Array(heardTracker.top.prefix(HeardSound.topCount))
        )
    }

    private func broadcastStatusToParents() {
        guard role == .baby else { return }
        broadcastToParents(.status(currentStatusMsg()))
    }

    private func startStatusHeartbeat() {
        statusHeartbeatTask?.cancel()
        statusHeartbeatTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(Self.statusHeartbeatSeconds))
                guard !Task.isCancelled else { break }
                await MainActor.run {
                    guard let self, self.role == .baby, self.isListening else { return }
                    self.broadcastStatusToParents()
                }
            }
        }
    }

    private func stopStatusHeartbeat() {
        statusHeartbeatTask?.cancel()
        statusHeartbeatTask = nil
    }

    // MARK: - Nursery Audio & Detection

    private func ensureWebRtcMedia() -> WebRtcMedia {
        if let media = webRtcMedia { return media }
        let media = WebRtcMedia()
        self.webRtcMedia = media
        return media
    }

    private func startNurseryAudioPipeline() {
        let media = ensureWebRtcMedia()
        let mic = nurseryMic ?? NurseryMic()
        self.nurseryMic = mic
        pcmFrameAccum.removeAll(keepingCapacity: true)
        do {
            try mic.start { [weak self] scores in
                Task { @MainActor [weak self] in
                    self?.handleClassifierScores(scores)
                }
            }
            nurseryProblem = nil
        } catch {
            AppLog.audio.error("YAMNet failed to load; degrading with detection problem: \(error.localizedDescription, privacy: .public)")
            nurseryProblem = .detection
        }
        let level = roomLevel
        media.inputTap.setSink { [weak mic] pcm in
            level.addSamples(pcm16Data: pcm)
            mic?.ingest(pcm16Data: pcm)
        }
    }

    private func stopNurseryAudioPipeline() {
        webRtcMedia?.inputTap.setSink(nil)
        nurseryMic?.stop()
    }

    private func handleClassifierScores(_ scores: ClassifierScores) {
        guard role == .baby, isListening else { return }
        let now = nowMs()
        heardTracker.add(scores: scores, nowMs: now)
        heard = heardTracker.heard
        let newSeconds = roomLevel.takeSeconds()
        if let change = alertDetector.add(scores: scores, newSeconds: newSeconds, nowMs: now) {
            switch change {
            case .started:
                sessionState = .alert
                alertStartedAtMs = now
                activeAlertStartedAtMs = now
                isTestAlert = false
                nightLog.append(NightEvent(kind: .alert, atMs: now, note: activeBabyName), nowMs: now)
                broadcastToParents(.alert(AlertMsg(mode: settings.alertMode, test: false, level: 0, startedAt: now)))
            case .ended:
                let started = activeAlertStartedAtMs ?? alertStartedAtMs ?? now
                activeAlertStartedAtMs = nil
                sessionState = .quiet
                nightLog.append(NightEvent(kind: .alertEnd, atMs: now), nowMs: now)
                broadcastToParents(.alertEnd(AlertEndMsg(
                    startedAt: started,
                    endedAt: now,
                    mode: settings.alertMode,
                    test: false,
                    held: false,
                    missed: false
                )))
            }
        } else if alertDetector.state != sessionState && sessionState != .alert {
            sessionState = alertDetector.state
        }
    }

    // MARK: - WebRTC Peer Management

    private func makePeerListener(for peerId: String) -> AppPeerListener {
        let bridge = AppPeerListener(peerId: peerId) { [weak self] event in
            self?.handleRtcPeerEvent(peerId: peerId, event: event)
        }
        rtcBridges[peerId] = bridge
        return bridge
    }

    private func handleRtcPeerEvent(peerId: String, event: AppPeerListener.Event) {
        guard let link = ensurePeerLink() else { return }
        switch event {
        case .ice(let mid, let index, let candidate):
            let session = rtcSessions[peerId] ?? ""
            let msg = PeerMessage.ice(IceMsg(session: session, candidate: candidate, sdpMid: mid, sdpMLineIndex: Int(index)))
            if let frame = link.seal(msg, to: peerId) {
                sendSealedFrame(frame)
            }
        case .remoteVideo(let active):
            if role == .parent {
                remoteVideoTrack = active ? rtcPeers[peerId]?.remoteVideo : nil
            }
        case .connectionState(let state):
            if state == .disconnected || state == .failed || state == .closed {
                if role == .parent && rtcPeers[peerId] != nil {
                    remoteVideoTrack = nil
                }
            }
        case .negotiationNeeded:
            if role == .parent, let peer = rtcPeers[peerId] {
                Task { [weak self] in
                    guard let self else { return }
                    guard let sdp = try? await peer.createOffer() else { return }
                    let session = self.rtcSessions[peerId] ?? UUID().uuidString
                    self.rtcSessions[peerId] = session
                    if let frame = self.ensurePeerLink()?.seal(.offer(OfferMsg(sdp: sdp, session: session)), to: peerId) {
                        self.sendSealedFrame(frame)
                    }
                }
            }
        }
    }

    private func startParentOffer(to babyId: String, talk: Bool, video: Bool) {
        guard !skipHardware else { return }
        let media = ensureWebRtcMedia()
        let bridge = makePeerListener(for: babyId)
        let peer = media.createPeer(config: PeerConfig(role: .parent, iceServers: iceServers), listener: bridge)
        let session = UUID().uuidString
        rtcPeers[babyId] = peer
        rtcSessions[babyId] = session
        if talk {
            peer.setTalking(true)
        }
        Task { [weak self] in
            guard let self else { return }
            do {
                let sdp = try await peer.createOffer()
                guard let link = self.ensurePeerLink(),
                      let frame = link.seal(.offer(OfferMsg(sdp: sdp, session: session)), to: babyId) else { return }
                self.sendSealedFrame(frame)
                if video {
                    _ = self.sendToBaby(.cmd(CommandMsg(name: CommandMsg.video, on: true)))
                }
            } catch {
                AppLog.audio.error("Failed to create WebRTC offer: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    private func handleIncomingOffer(_ offer: OfferMsg, from peerId: String) {
        guard role == .baby, !skipHardware else { return }
        closeRtcPeer(for: peerId)
        let media = ensureWebRtcMedia()
        let bridge = makePeerListener(for: peerId)
        let peer = media.createPeer(config: PeerConfig(role: .nursery, iceServers: iceServers), listener: bridge)
        rtcPeers[peerId] = peer
        rtcSessions[peerId] = offer.session
        Task { [weak self] in
            guard let self else { return }
            do {
                let answerSdp = try await peer.answer(remoteOfferSdp: offer.sdp)
                guard let link = self.ensurePeerLink(),
                      let frame = link.seal(.answer(AnswerMsg(sdp: answerSdp, session: offer.session)), to: peerId) else { return }
                self.sendSealedFrame(frame)
            } catch {
                AppLog.audio.error("Failed to answer WebRTC offer: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    private func closeRtcPeer(for peerId: String) {
        rtcPeers.removeValue(forKey: peerId)?.close()
        rtcSessions.removeValue(forKey: peerId)
        rtcBridges.removeValue(forKey: peerId)
        if role == .parent, babyPeerId == peerId {
            remoteVideoTrack = nil
        }
    }

    private func closeAllRtcPeers() {
        for peer in rtcPeers.values {
            peer.close()
        }
        rtcPeers.removeAll()
        rtcSessions.removeAll()
        rtcBridges.removeAll()
        remoteVideoTrack = nil
    }

    func connectSignal(listening: Bool) {
        guard let roomId = activeRoomId, !roomId.isEmpty else { return }
        let client = signalClient
        let id = deviceId
        let key = keyStore
        Task {
            do {
                try await client.connect(
                    roomId: roomId,
                    deviceId: id,
                    key: key,
                    listening: listening,
                    onEvent: { [weak self] event in
                        Task { @MainActor in
                            self?.handleSignalEvent(event)
                        }
                    },
                    onStateChange: { [weak self] connected in
                        Task { @MainActor in
                            guard let self else { return }
                            self.isConnected = connected
                            if !connected && self.role == .parent && self.isMonitoring && self.hasBeenConnectedThisSession {
                                self.scheduleLinkLostCheckIfNeeded()
                            }
                        }
                    }
                )
            } catch {
                AppLog.app.error("Signal connect failed: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    private static let relayedTypes: Set<String> = [
        "hello", "status", "alert", "alert_end", "cmd", "settings", "offer", "answer", "ice", "hangup", "bye",
    ]

    func handleSignalEvent(_ event: SignalEvent) {
        guard let data = event.rawText.data(using: .utf8),
              let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            return
        }
        switch event.type {
        case "pending":
            if let list = json["devices"] as? [[String: Any]] ?? json["pending"] as? [[String: Any]] {
                applyPendingDevices(list)
            } else if let pendingData = try? JSONSerialization.data(withJSONObject: json),
                      let pending = try? JSONDecoder().decode(PendingDevice.self, from: pendingData) {
                presentPendingPairing(pending)
            }
        case "welcome", "devices":
            if event.type == "welcome",
               let rawIce = json["iceServers"] as? [[String: Any]],
               let iceData = try? JSONSerialization.data(withJSONObject: rawIce),
               let parsedIce = try? JSONDecoder().decode([IceServer].self, from: iceData) {
                iceServers = parsedIce
            }
            if let rawDevices = json["devices"] as? [[String: Any]],
               let devData = try? JSONSerialization.data(withJSONObject: rawDevices),
               let devices = try? JSONDecoder().decode([RoomDevice].self, from: devData) {
                applyRoomDevices(devices)
                if event.type == "welcome" {
                    startPeerHandshakes(for: devices)
                }
            }
            if event.type == "welcome", let rawPending = json["pending"] as? [[String: Any]] {
                applyPendingDevices(rawPending)
            }
        case "presence":
            let peerId = json["id"] as? String
            let online = (json["online"] as? Bool) ?? false
            let listening = (json["listening"] as? Bool) ?? false
            if role == .baby, let peerId {
                if online {
                    onlineParentIds.insert(peerId)
                } else {
                    onlineParentIds.remove(peerId)
                }
            } else if role == .parent,
               let roomId = activeRoomId,
               let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
                if let peerId { babyPeerId = peerId }
                if online && listening {
                    babyPhones[idx].status = .listening
                    clearLinkLostState()
                } else if online {
                    babyPhones[idx].status = .notListening
                    clearLinkLostState()
                } else {
                    babyPhones[idx].status = .offline
                    if isMonitoring && hasBeenConnectedThisSession {
                        scheduleLinkLostCheckIfNeeded()
                    }
                }
            }
            if let peerId {
                let reachable = (role == .parent) ? (online && listening) : online
                if reachable {
                    if let link = ensurePeerLink(), let hello = link.startPeer(id: peerId) {
                        sendSealedFrame(hello)
                    }
                } else {
                    peerLink?.forget(peerId: peerId)
                    closeRtcPeer(for: peerId)
                }
            }
        default:
            guard Self.relayedTypes.contains(event.type),
                  let from = event.from,
                  let box = event.box,
                  let link = ensurePeerLink() else {
                // Drop unsealed or unknown relayed envelopes.
                return
            }
            switch link.receive(type: event.type, from: from, box: box) {
            case .hello(let reply, let didOpen):
                if let reply {
                    sendSealedFrame(reply)
                }
                if didOpen {
                    handlePeerChannelOpened(peerId: from)
                }
            case .message(let type, let plaintext):
                guard let msg = PeerMessage.decode(type: type, data: plaintext) else { return }
                handlePeerMessage(msg, from: from)
            case .rejected(let rejectedFrom):
                AppLog.app.error("Rejected unauthenticated envelope from \(rejectedFrom, privacy: .public)")
            case .dropped:
                break
            }
        }
    }

    private func startPeerHandshakes(for devices: [RoomDevice]) {
        guard let link = ensurePeerLink() else { return }
        link.reset()
        for dev in devices where dev.id != deviceId {
            if role == .baby && dev.role == .parent && dev.online {
                if let hello = link.startPeer(id: dev.id) {
                    sendSealedFrame(hello)
                }
            } else if role == .parent && dev.role == .baby {
                babyPeerId = dev.id
                if dev.online && (dev.listening ?? false) {
                    if let hello = link.startPeer(id: dev.id) {
                        sendSealedFrame(hello)
                    }
                }
            }
        }
    }

    private func handlePeerChannelOpened(peerId: String) {
        if role == .baby {
            if let frame = ensurePeerLink()?.seal(.status(currentStatusMsg()), to: peerId) {
                sendSealedFrame(frame)
            }
            if isListening {
                startStatusHeartbeat()
            }
        } else if role == .parent {
            babyPeerId = peerId
            hasBeenConnectedThisSession = true
            clearLinkLostState()
            if let roomId = activeRoomId {
                if let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
                    babyPhones[idx].status = .listening
                }
                if case .parentWaiting = setupStep {
                    approvalPollTask?.cancel()
                    approvalPollTask = nil
                    waitingForApprovalCheck = nil
                    showPairing = false
                    renameBannerRoomId = roomId
                    setupStep = nil
                }
            }
            _ = sendToBaby(.settings(SettingsMsg(alertMode: settings.alertMode)))
            if isMonitoring {
                _ = sendToBaby(.cmd(CommandMsg(name: CommandMsg.screen, on: true)))
                _ = sendToBaby(.cmd(CommandMsg(name: CommandMsg.hears, on: settings.showHears)))
            }
        }
    }

    private func handlePeerMessage(_ msg: PeerMessage, from peerId: String) {
        switch msg {
        case .status(let status):
            guard role == .parent else { return }
            hasBeenConnectedThisSession = true
            clearLinkLostState()
            sessionState = status.state
            if let h = status.hears {
                heard = h
            }
            topSounds = status.top ?? []
            nurseryProblem = status.problem
            nurserySinceMs = status.since
            if status.battery >= 0 {
                nurseryBattery = status.battery
                nurseryCharging = status.charging
                checkLowBatteryWarning(percent: status.battery, charging: status.charging)
            }
            nurseryCanFlip = status.canFlip
            nurseryHasTorch = status.hasTorch
            nurseryFront = status.front
            settings.nightLightOn = status.glowLevel > 0 || status.torch
            if status.glowLevel > 0 {
                settings.nightLightLevel = Double(status.glowLevel)
            }
            settings.nightLightTorch = status.torch
            if let roomId = activeRoomId,
               let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
                babyPhones[idx].status = .listening
            }
        case .alert(let alert):
            guard role == .parent, !isSnoozed else { return }
            let now = nowMs()
            sessionState = .alert
            heard = .crying
            alertStartedAtMs = alert.startedAt > 0 ? alert.startedAt : now
            isTestAlert = alert.test
            let title = alert.test ? L10n.tr("alert_test") : L10n.sentence("alert_crying", activeBabyName)
            let body = L10n.tr("alert_body")
            lastAlertText = title
            nightLog.append(NightEvent(kind: .alert, atMs: now, note: activeBabyName), nowMs: now)
            Notifier.shared.postAlert(title: title, body: body)
            soundPlayer.startAlarm(kind: alert.test ? .test : .cry)
        case .alertEnd:
            guard role == .parent else { return }
            acknowledgeAlert()
        case .cmd(let cmd):
            guard role == .baby else { return }
            handleNurseryCommand(cmd, from: peerId)
        case .settings(let s):
            guard role == .baby else { return }
            settings.alertMode = s.alertMode
        case .offer(let offer):
            handleIncomingOffer(offer, from: peerId)
        case .answer(let answer):
            guard role == .parent else { return }
            if let peer = rtcPeers[peerId] {
                Task {
                    try? await peer.setRemoteAnswer(sdp: answer.sdp)
                }
            }
        case .ice(let ice):
            rtcPeers[peerId]?.addIceCandidate(
                sdpMid: ice.sdpMid,
                sdpMLineIndex: Int32(ice.sdpMLineIndex),
                candidate: ice.candidate
            )
        case .hangup:
            closeRtcPeer(for: peerId)
            if role == .parent {
                isVideoActive = false
            }
        case .bye:
            peerLink?.forget(peerId: peerId)
            closeRtcPeer(for: peerId)
            if role == .baby {
                onlineParentIds.remove(peerId)
            } else if role == .parent,
               let roomId = activeRoomId,
               let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
                babyPhones[idx].status = .notListening
                clearLinkLostState()
            }
        case .hello:
            break
        }
    }

    private func handleNurseryCommand(_ cmd: CommandMsg, from peerId: String) {
        switch cmd.name {
        case CommandMsg.video:
            rtcPeers[peerId]?.setSendVideo(cmd.on)
            broadcastStatusToParents()
        case CommandMsg.glow:
            if let torch = cmd.torch {
                settings.nightLightTorch = torch
                webRtcMedia?.setTorch(on: torch)
            }
            if let level = cmd.level, level > 0 {
                settings.nightLightLevel = Double(max(0.05, min(1.0, level)))
            }
            settings.nightLightOn = cmd.on || settings.nightLightTorch
            broadcastStatusToParents()
        case CommandMsg.camera:
            if let front = cmd.front {
                nurseryFront = front
                webRtcMedia?.setCameraFacing(front: front)
                broadcastStatusToParents()
            }
        case CommandMsg.stopSession:
            if cmd.on {
                stopSession()
            }
        case CommandMsg.hears, CommandMsg.screen, CommandMsg.talk, CommandMsg.alarm:
            broadcastStatusToParents()
        default:
            break
        }
    }

    private func applyPendingDevices(_ list: [[String: Any]]) {
        guard let first = list.first else {
            pendingPairingDevice = nil
            pendingPairingName = nil
            pendingPairingCheck = nil
            return
        }
        guard let firstData = try? JSONSerialization.data(withJSONObject: first),
              let pending = try? JSONDecoder().decode(PendingDevice.self, from: firstData) else {
            return
        }
        presentPendingPairing(pending)
    }

    private func presentPendingPairing(_ pending: PendingDevice) {
        guard let invite = activeInvite,
              let roomId = activeRoomId,
              let pairKey = Pairing.pairKey(roomId: roomId, secret: invite.secret),
              Pairing.verifyJoinProof(
                  pairKey: pairKey,
                  roomId: roomId,
                  deviceId: pending.id,
                  pub: pending.pub,
                  proof: pending.proof
              ) else {
            AppLog.app.error("Rejected pending pairing with missing invite or invalid join proof")
            return
        }
        pendingPairingDevice = pending
        pendingPairingName = pending.name
        pendingPairingCheck = Pairing.checkNumber(proof: pending.proof)
        // Auto-dismiss QR sheet so the full-focus approval card is never hidden behind it.
        if showPairing {
            showPairing = false
        }
    }

    private func applyRoomDevices(_ devices: [RoomDevice]) {
        if role == .baby {
            onlineParentIds = Set(devices.filter { $0.role == .parent && $0.online }.map(\.id))
            for dev in devices where dev.role == .parent {
                let label = dev.name.isEmpty ? dev.id : dev.name
                pairedParentDeviceIds[label] = dev.id
            }
        }
        if role == .parent,
           waitingForApprovalCheck != nil,
           devices.contains(where: { $0.id == deviceId }) {
            approvalPollTask?.cancel()
            approvalPollTask = nil
            waitingForApprovalCheck = nil
            showPairing = false
            if let roomId = activeRoomId {
                switch setupStep {
                case .parentWaiting, .parentScan, .parentCode:
                    renameBannerRoomId = roomId
                    setupStep = nil
                default:
                    break
                }
            }
        }
        guard let roomId = activeRoomId,
              let baby = devices.first(where: { $0.role == .baby }) else { return }
        babyPeerId = baby.id
        if let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
            babyPhones[idx].name = baby.name
            babyPhones[idx].lastSeenMs = baby.lastSeen
            if baby.online && (baby.listening ?? false) {
                babyPhones[idx].status = .listening
                hasBeenConnectedThisSession = true
                clearLinkLostState()
            } else if baby.online {
                babyPhones[idx].status = .notListening
                clearLinkLostState()
            } else {
                babyPhones[idx].status = .offline
            }
        }
    }

    private func scheduleLinkLostCheckIfNeeded() {
        guard settings.linkAlarmEnabled, !linkLostAlarmActive else { return }
        if linkDropSinceMs == nil {
            linkDropSinceMs = nowMs()
        }
        guard linkLostTask == nil, !isSnoozed else { return }
        let delayMs = linkLostAfterMs
        linkLostTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(Int(delayMs)))
            guard !Task.isCancelled else { return }
            await MainActor.run {
                guard let self, !Task.isCancelled else { return }
                self.linkLostTask = nil
                guard self.isMonitoring,
                      self.settings.linkAlarmEnabled,
                      !self.isSnoozed else {
                    return
                }
                self.linkLostAlarmActive = true
                let now = self.nowMs()
                self.nightLog.append(NightEvent(kind: .linkLost, atMs: now, note: self.activeBabyName), nowMs: now)
                Notifier.shared.postWarning(title: L10n.tr("lost_title"), body: L10n.tr("lost_body"))
                self.soundPlayer.startAlarm(kind: .connectionLost)
            }
        }
    }

    private func clearLinkLostState() {
        let wasAlarming = linkLostAlarmActive
        linkLostTask?.cancel()
        linkLostTask = nil
        linkDropSinceMs = nil
        linkLostAlarmActive = false
        if wasAlarming {
            soundPlayer.stopAlarm()
            Notifier.shared.clearWarning()
            let now = nowMs()
            nightLog.append(NightEvent(kind: .linkBack, atMs: now), nowMs: now)
        }
    }

    private func checkLowBatteryWarning(percent: Int, charging: Bool) {
        guard settings.lowBatteryAlert, percent >= 0 else { return }
        if !charging && percent < 20 {
            if !hasWarnedLowBatteryThisSession {
                hasWarnedLowBatteryThisSession = true
                let now = nowMs()
                nightLog.append(NightEvent(kind: .lowBattery, atMs: now, note: "\(percent)%"), nowMs: now)
                Notifier.shared.postWarning(
                    title: L10n.tr("low_battery_title"),
                    body: L10n.tr("low_battery_body", percent)
                )
                soundPlayer.chime(kind: .warning)
            }
        } else if charging || percent >= 25 {
            hasWarnedLowBatteryThisSession = false
        }
    }

    // MARK: - Pairing & Approval

    /// Creates/reuses a room invite on the baby phone and calls `POST /v1/rooms` ONLY (does NOT eagerly call `/v1/codes`).
    func ensureRoomInvite(forceNew: Bool = false) async {
        guard !isPairingBusy else { return }
        pairingError = nil
        isPairingBusy = true
        defer { isPairingBusy = false }

        let roomId: String
        if let existingRoom = activeRoomId, !existingRoom.isEmpty {
            roomId = existingRoom
        } else {
            roomId = Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
            activeRoomId = roomId
        }

        let invite: PairingInvite
        if !forceNew, let existing = activeInvite, existing.roomId == roomId {
            invite = existing
        } else {
            invite = PairingInvite.create(roomId: roomId)
        }

        do {
            _ = try await apiClient.createRoom(
                roomId: roomId,
                deviceId: deviceId,
                deviceName: deviceName,
                key: keyStore,
                claimToken: invite.claimToken
            )
            activeInvite = invite
            if !isConnected {
                connectSignal(listening: isListening)
            }
        } catch {
            pairingError = Self.describeError(error)
        }
    }

    /// Requests a 6-digit pairing code from `POST /v1/codes` on demand (when user taps "Show a code instead").
    func requestPairingCode(refresh: Bool = false) async {
        guard !isCodeLoading else { return }
        isCodeVisible = true
        codeError = nil
        if !refresh, Pairing.normaliseCode(pairingCode).count == Pairing.codeLength {
            return
        }
        guard let roomId = activeRoomId, let invite = activeInvite else {
            codeError = L10n.tr("pair_code_failed")
            return
        }
        isCodeLoading = true
        defer { isCodeLoading = false }
        do {
            let issued = try await apiClient.issueCode(
                roomId: roomId,
                deviceId: deviceId,
                key: keyStore,
                secret: Base64Url.encode(invite.secret)
            )
            pairingCode = issued.code
            inviteExpiresAt = issued.expiresAt
        } catch {
            codeError = L10n.tr("pair_code_failed")
        }
    }

    /// Creates/reuses a room invite on the baby phone, calls `POST /v1/rooms` and `POST /v1/codes`.
    func prepareInvite(forceNew: Bool = false) async {
        await ensureRoomInvite(forceNew: forceNew)
        guard pairingError == nil else { return }
        isPairingBusy = true
        defer { isPairingBusy = false }
        await requestPairingCode(refresh: forceNew)
        if codeError != nil && pairingError == nil {
            pairingError = codeError
        }
    }

    func refreshInvite() {
        pairingCode = ""
        inviteExpiresAt = nil
        codeError = nil
        Task { await ensureRoomInvite(forceNew: true) }
    }

    /// Parent submits a 6-digit pairing code: claims it via `/v1/codes/claim` and joins the room.
    @discardableResult
    func submitPairingCode() async -> Bool {
        let normalized = Pairing.normaliseCode(enteredCode)
        guard normalized.count == Pairing.codeLength else {
            pairingError = L10n.tr("err_code_wrong")
            return false
        }
        guard !isPairingBusy else { return false }
        pairingError = nil
        isPairingBusy = true
        defer { isPairingBusy = false }

        do {
            let claimed = try await apiClient.claimCode(code: normalized)
            guard let secret = Base64Url.decode(claimed.secret),
                  let invite = PairingInvite(roomId: claimed.roomId, secret: secret) else {
                pairingError = L10n.tr("err_code_wrong")
                return false
            }
            let joined = try await completeJoin(invite: invite)
            if joined {
                enteredCode = ""
            }
            return joined
        } catch {
            pairingError = Self.describeError(error)
            return false
        }
    }

    /// Parent parses a `bm1:...` QR payload, awaits `completeJoin`, and returns whether joining succeeded.
    @discardableResult
    func submitPairingPayload(_ raw: String) async -> Bool {
        guard let invite = PairingInvite.parse(raw),
              let pairKey = Pairing.pairKey(roomId: invite.roomId, secret: invite.secret) else {
            pairingError = L10n.tr("err_not_code")
            return false
        }
        guard !isPairingBusy else { return false }
        pairingError = nil
        if preview {
            upsertBabyPhone(roomId: invite.roomId, name: L10n.tr("mode_baby"), status: .checking, pairKey: pairKey)
            activeRoomId = invite.roomId
            waitingForApprovalCheck = "1234"
            return true
        }
        isPairingBusy = true
        defer { isPairingBusy = false }
        do {
            return try await completeJoin(invite: invite)
        } catch {
            pairingError = Self.describeError(error)
            return false
        }
    }

    /// Synchronous wrapper for existing callers/tests; triggers `completeJoin` in a Task.
    @discardableResult
    func applyPairingPayload(_ raw: String) -> Bool {
        guard let invite = PairingInvite.parse(raw),
              let pairKey = Pairing.pairKey(roomId: invite.roomId, secret: invite.secret) else {
            pairingError = L10n.tr("err_not_code")
            return false
        }
        pairingError = nil
        if preview {
            upsertBabyPhone(roomId: invite.roomId, name: L10n.tr("mode_baby"), status: .checking, pairKey: pairKey)
            activeRoomId = invite.roomId
            waitingForApprovalCheck = "1234"
            return true
        }
        Task {
            isPairingBusy = true
            defer { isPairingBusy = false }
            do {
                _ = try await completeJoin(invite: invite)
            } catch {
                pairingError = Self.describeError(error)
            }
        }
        return true
    }

    func completeJoin(invite: PairingInvite) async throws -> Bool {
        guard let pairKey = Pairing.pairKey(roomId: invite.roomId, secret: invite.secret) else {
            throw SignalApiError.invalidURL
        }
        let proof = Pairing.joinProof(
            pairKey: pairKey,
            roomId: invite.roomId,
            deviceId: deviceId,
            pub: keyStore.publicKey
        )
        _ = try await apiClient.joinRoom(
            roomId: invite.roomId,
            claimToken: invite.claimToken,
            deviceId: deviceId,
            deviceName: deviceName,
            key: keyStore,
            proof: proof
        )
        upsertBabyPhone(roomId: invite.roomId, name: L10n.tr("mode_baby"), status: .checking, pairKey: pairKey)
        activeRoomId = invite.roomId
        let check = Pairing.checkNumber(proof: proof)
        waitingForApprovalCheck = check
        if setupStep == .parentScan || setupStep == .parentCode {
            setupStep = .parentWaiting(checkNumber: check)
        }
        startApprovalPolling(roomId: invite.roomId)
        return true
    }

    private func startApprovalPolling(roomId: String) {
        approvalPollTask?.cancel()
        let client = apiClient
        let id = deviceId
        let key = keyStore
        let maxIterations = approvalPollMaxIterations
        let interval = approvalPollInterval
        approvalPollTask = Task { [weak self] in
            var refusals = 0
            for _ in 0..<maxIterations {
                try? await Task.sleep(for: interval)
                guard !Task.isCancelled, let self else { return }
                do {
                    let res = try await client.listDevices(roomId: roomId, deviceId: id, key: key)
                    if res.pending == true {
                        refusals = 0
                        continue
                    }
                    let approved = await MainActor.run { () -> Bool in
                        self.applyRoomDevices(res.devices ?? [])
                        if self.waitingForApprovalCheck == nil {
                            self.connectSignal(listening: false)
                            self.syncApnsToken()
                            return true
                        }
                        return false
                    }
                    if approved {
                        return
                    }
                    continue
                } catch SignalApiError.httpStatus(401, let body) where body.contains("unpaired") {
                    refusals += 1
                    if refusals >= 2 {
                        await MainActor.run {
                            self.approvalPollTask = nil
                            self.waitingForApprovalCheck = nil
                            self.babyPhones.removeAll { $0.roomId == roomId }
                            if self.activeRoomId == roomId {
                                self.activeRoomId = self.babyPhones.first?.roomId
                            }
                            self.pairingError = L10n.tr("err_not_approved")
                            if case .parentWaiting = self.setupStep {
                                self.setupStep = .parentScan
                            }
                        }
                        return
                    }
                } catch {
                    continue
                }
            }
            guard !Task.isCancelled, let self else { return }
            await MainActor.run {
                guard !Task.isCancelled, self.waitingForApprovalCheck != nil else { return }
                self.approvalPollTask = nil
                self.waitingForApprovalCheck = nil
                self.babyPhones.removeAll { $0.roomId == roomId }
                if self.activeRoomId == roomId {
                    self.activeRoomId = self.babyPhones.first?.roomId
                }
                self.pairingError = L10n.tr("err_not_approved")
                if case .parentWaiting = self.setupStep {
                    self.setupStep = .parentScan
                }
            }
        }
    }

    func dismissPairingSheet() {
        if waitingForApprovalCheck != nil {
            cancelParentJoin()
        }
        approvalPollTask?.cancel()
        approvalPollTask = nil
        showPairing = false
        waitingForApprovalCheck = nil
    }

    func approvePendingPairing() {
        guard let pending = pendingPairingDevice, let roomId = activeRoomId else {
            pendingPairingCheck = nil
            pendingPairingName = nil
            pendingPairingDevice = nil
            return
        }
        let approvedName = pendingPairingName ?? pending.name
        pendingPairingCheck = nil
        pendingPairingName = nil
        pendingPairingDevice = nil
        let client = apiClient
        let id = deviceId
        let key = keyStore
        Task { [weak self] in
            do {
                _ = try await client.approveDevice(
                    roomId: roomId,
                    deviceId: id,
                    key: key,
                    targetId: pending.id,
                    targetPub: pending.pub
                )
                guard let self else { return }
                let label = approvedName.isEmpty ? pending.id : approvedName
                self.pairedParentDeviceIds[label] = pending.id
                if !self.pairedParentNames.contains(label) {
                    self.pairedParentNames.append(label)
                }
                if self.setupStep == .nurseryPair {
                    self.isCodeVisible = false
                    self.showCameraCheckBanner = true
                    self.setupStep = nil
                    self.startListening()
                }
            } catch {
                guard let self else { return }
                self.pairingError = Self.describeError(error)
                self.pendingPairingDevice = pending
                self.pendingPairingName = approvedName
                self.pendingPairingCheck = Pairing.checkNumber(proof: pending.proof)
            }
        }
    }

    func denyPendingPairing() {
        let pending = pendingPairingDevice
        let roomId = activeRoomId
        pendingPairingCheck = nil
        pendingPairingName = nil
        pendingPairingDevice = nil
        guard let pending, let roomId else { return }
        let client = apiClient
        let id = deviceId
        let key = keyStore
        Task {
            try? await client.removeDevice(
                roomId: roomId,
                deviceId: id,
                key: key,
                targetId: pending.id
            )
        }
    }

    func selectBabyPhone(roomId: String) {
        guard babyPhones.contains(where: { $0.roomId == roomId }) else { return }
        if activeRoomId == roomId { return }
        activeRoomId = roomId
        if isMonitoring {
            connectSignal(listening: false)
            syncApnsToken()
        }
    }

    func unpairAllBabyPhones() {
        let roomIds = babyPhones.map(\.roomId)
        for id in roomIds {
            removeBabyPhone(roomId: id)
        }
        if role == .baby {
            activeRoomId = nil
            pairedParentNames = []
            activeInvite = nil
            pairingCode = ""
            inviteExpiresAt = nil
            isCodeVisible = false
            codeError = nil
            setupStep = .nurserySetup
        } else if role == .parent {
            setupStep = .parentScan
        }
    }

    func removeBabyPhone(roomId: String) {
        babyPhones.removeAll { $0.roomId == roomId }
        if renameBannerRoomId == roomId {
            renameBannerRoomId = nil
        }
        if activeRoomId == roomId {
            activeRoomId = babyPhones.first?.roomId
        }
        if activeRoomId == nil {
            isMonitoring = false
            if role == .parent {
                setupStep = .parentScan
            }
        }
        let client = apiClient
        let id = deviceId
        let key = keyStore
        Task {
            try? await client.clearPushToken(roomId: roomId, deviceId: id, key: key)
            try? await client.removeDevice(roomId: roomId, deviceId: id, key: key, targetId: id)
        }
    }

    private func upsertBabyPhone(roomId: String, name: String, status: BabyPhoneStatusKind, pairKey: Data) {
        let entry = BabyPhoneEntry(roomId: roomId, name: name, status: status, pairKey: pairKey)
        if let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
            babyPhones[idx] = entry
        } else {
            babyPhones.append(entry)
        }
    }

    private static func describeError(_ error: Error) -> String {
        if case let SignalApiError.httpStatus(code, _) = error {
            switch code {
            case 404: return L10n.tr("err_code_wrong")
            case 410: return L10n.tr("err_code_expired")
            case 429: return L10n.tr("pair_failed_generic")
            default: return L10n.tr("pair_failed_generic")
            }
        }
        if error is URLError {
            return L10n.tr("pair_failed_network")
        }
        return L10n.tr("pair_failed_generic")
    }

    // MARK: - Presentation Helpers

    var activeBabyName: String {
        babyPhones.first(where: { $0.roomId == activeRoomId })?.name ?? L10n.tr("baby_default")
    }

    var connectedParentNames: [String] {
        pairedParentNames.filter { name in
            guard let id = pairedParentDeviceIds[name] else { return false }
            return onlineParentIds.contains(id)
        }
    }

    var isNurseryLowBattery: Bool {
        guard settings.lowBatteryAlert,
              let battery = nurseryBattery,
              battery >= 0,
              battery < 20,
              nurseryCharging != true else {
            return false
        }
        return true
    }

    /// Formats a 4-digit check number as shown on both phones: `"4721"` → `"47 21"`.
    static func formatCheckNumber(_ check: String) -> String {
        let digits = check.filter(\.isNumber)
        guard digits.count > 2 else { return digits }
        var pairs: [String] = []
        var idx = digits.startIndex
        while idx < digits.endIndex {
            let next = digits.index(idx, offsetBy: 2, limitedBy: digits.endIndex) ?? digits.endIndex
            pairs.append(String(digits[idx..<next]))
            idx = next
        }
        return pairs.joined(separator: " ")
    }

    /// A device name worth showing, or nil for technical ones like "sdk_gphone64_arm64" or a bare "iPhone".
    static func friendlyName(_ name: String?) -> String? {
        guard let name else { return nil }
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if n.isEmpty || n.contains("_") || n.lowercased().hasPrefix("sdk") { return nil }
        let lower = n.lowercased()
        if lower == "iphone" || lower == "ipad" || lower == "parent phone" { return nil }
        return n
    }

    var formattedPairingCode: String {
        let normalized = Pairing.normaliseCode(pairingCode)
        guard normalized.count == Pairing.codeLength else { return "— —" }
        return Pairing.formatCode(normalized)
    }

    var currentInvitePayload: String {
        if let activeInvite {
            return activeInvite.payload
        }
        let room = activeRoomId ?? Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
        let invite = PairingInvite.create(roomId: room)
        activeInvite = invite
        return invite.payload
    }

    func nightEventLabel(_ kind: NightEventKind) -> String {
        switch kind {
        case .alert: return L10n.tr("ev_cry")
        case .alertEnd: return L10n.tr("ev_going")
        case .sessionStart: return L10n.tr("started_monitoring")
        case .sessionStop: return L10n.tr("stop_monitoring")
        case .linkLost: return L10n.tr("ev_lost")
        case .linkBack: return L10n.tr("nursery_listening")
        case .lowBattery: return L10n.tr("low_battery_title")
        }
    }

    func heardLabel(_ h: Heard) -> String {
        switch h {
        case .quiet: return L10n.tr("hears_quiet")
        case .crying: return L10n.tr("hears_crying")
        case .baby: return L10n.tr("hears_baby")
        case .talking: return L10n.tr("hears_talking")
        case .music: return L10n.tr("hears_music")
        case .breathing: return L10n.tr("hears_breathing")
        case .coughing: return L10n.tr("hears_coughing")
        case .noise: return L10n.tr("hears_noise")
        }
    }

    func alertModeTitle(_ mode: AlertMode) -> String {
        switch mode {
        case .crying: return L10n.tr("am_crying")
        case .babySounds: return L10n.tr("am_baby")
        case .anySound: return L10n.tr("am_sound")
        }
    }

    func babyPhoneStatusLabel(_ status: BabyPhoneStatusKind) -> String {
        switch status {
        case .listening: return L10n.tr("nursery_listening")
        case .notListening: return L10n.tr("bp_not_listening")
        case .unreachable: return L10n.tr("lost_title")
        case .offline: return L10n.tr("conn_offline_title")
        case .unknown: return L10n.tr("bp_unknown")
        case .checking: return L10n.tr("bp_checking")
        }
    }

    func nightModeTitle(_ mode: NightMode) -> String {
        switch mode {
        case .auto: return L10n.tr("set_night_auto")
        case .on: return L10n.tr("set_night_on")
        case .off: return L10n.tr("set_night_off")
        }
    }

    func alertModeDescription(_ mode: AlertMode) -> String {
        switch mode {
        case .crying: return L10n.tr("am_crying_body")
        case .babySounds: return L10n.tr("am_baby_body")
        case .anySound: return L10n.tr("am_sound_body")
        }
    }

    private func nowMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1_000)
    }
}

@MainActor
private final class AppPeerListener: PeerListener {
    enum Event {
        case ice(sdpMid: String?, sdpMLineIndex: Int32, candidate: String)
        case connectionState(LKRTCPeerConnectionState)
        case negotiationNeeded
        case remoteVideo(active: Bool)
    }

    let peerId: String
    private let handler: (Event) -> Void

    init(peerId: String, handler: @escaping (Event) -> Void) {
        self.peerId = peerId
        self.handler = handler
    }

    func onIceCandidate(sdpMid: String?, sdpMLineIndex: Int32, candidate: String) {
        handler(.ice(sdpMid: sdpMid, sdpMLineIndex: sdpMLineIndex, candidate: candidate))
    }

    func onConnectionState(_ state: LKRTCPeerConnectionState) {
        handler(.connectionState(state))
    }

    func onNegotiationNeeded() {
        handler(.negotiationNeeded)
    }

    func onRemoteVideo(active: Bool) {
        handler(.remoteVideo(active: active))
    }
}

private extension RoomLevel {
    /// Converts 16 kHz mono Int16 PCM chunks into 20 ms (320-sample) RMS dBFS frames for `RoomLevel.addFrame(db:)`.
    func addSamples(pcm16Data: Data) {
        let frameSamples = 320 // 20 ms at 16 kHz -> 50 frames/sec
        let total = pcm16Data.count / 2
        guard total >= frameSamples else { return }
        pcm16Data.withUnsafeBytes { raw in
            guard let ptr = raw.bindMemory(to: Int16.self).baseAddress else { return }
            var offset = 0
            while offset + frameSamples <= total {
                var sumSq: Float = 0
                for i in 0..<frameSamples {
                    let s = Float(ptr[offset + i]) / Float(Int16.max)
                    sumSq += s * s
                }
                let rms = (sumSq / Float(frameSamples)).squareRoot()
                let db: Float = rms > 1e-6 ? 20 * log10f(rms) : -120
                addFrame(db: db)
                offset += frameSamples
            }
        }
    }
}
