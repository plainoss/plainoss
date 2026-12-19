import BabyMonitorCore
import Foundation
import Observation
import UIKit

enum SetupStep: Equatable {
    case nurserySetup
    case nurseryPair
    case nurseryPaired(parentName: String)
    case parentScan
    case parentCode
    case parentWaiting(checkNumber: String)
    case parentPaired(roomId: String)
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

    static let stopOfferDurationMs: Int64 = 15_000

    private let preview: Bool
    private var isRestoring = false
    private let soundPlayer = SoundPlayer()
    private let previewKeyStore: DeviceKeyStore?
    private var snoozeTask: Task<Void, Never>?
    private var stopOfferTask: Task<Void, Never>?

    init(
        serverURL: URL? = nil,
        preview: Bool = false,
        apiClient: (any SignalApiServing)? = nil,
        signalClient: (any SignalSocketServing)? = nil,
        sessionStore: PersistedSessionStore? = nil,
        keyStore: (any DeviceKey)? = nil,
        deviceId: String? = nil,
        deviceName: String? = nil
    ) {
        self.preview = preview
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

    func requestNotificationPermissionIfNeeded() {
        guard !preview, !notificationPrompted else { return }
        notificationPrompted = true
        Task {
            _ = await PushNotificationManager.shared.requestAuthorization()
            UIApplication.shared.registerForRemoteNotifications()
        }
    }

    func finishNurseryPaired(startListening: Bool) {
        setupStep = nil
        if startListening {
            self.startListening()
        }
    }

    func finishParentPaired(roomId: String, babyName: String) {
        let trimmed = babyName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty, let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
            babyPhones[idx].name = String(trimmed.prefix(40))
        }
        activeRoomId = roomId
        setupStep = nil
        requestNotificationPermissionIfNeeded()
    }

    func cancelParentJoin() {
        waitingForApprovalCheck = nil
        enteredCode = ""
        pairingError = nil
        if case .parentWaiting = setupStep {
            setupStep = .parentScan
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
            let ok = self.isConnected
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
            return
        }
        if torch {
            settings.nightLightTorch = true
            settings.nightLightOn = true
            return
        }
        let clamped = max(0.05, min(1.0, level ?? settings.nightLightLevel))
        settings.nightLightTorch = false
        settings.nightLightLevel = clamped
        settings.nightLightOn = true
    }

    func renameBabyPhone(roomId: String, name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) else { return }
        babyPhones[idx].name = trimmed.isEmpty ? L10n.tr("mode_baby") : String(trimmed.prefix(40))
    }

    func unpairParentPhone(at index: Int) {
        guard pairedParentNames.indices.contains(index) else { return }
        pairedParentNames.remove(at: index)
    }

    func unpairAllParentPhones() {
        pairedParentNames = []
        activeInvite = nil
        pairingCode = ""
        inviteExpiresAt = nil
        isCodeVisible = false
        codeError = nil
        setupStep = .nurserySetup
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
        isCodeVisible = false
        codeError = nil
        pairingError = nil
        waitingForApprovalCheck = nil
        role = nil
    }

    func startListening() {
        isListening = true
        sessionState = .quiet
        let now = nowMs()
        nightLog.append(NightEvent(kind: .sessionStart, atMs: now), nowMs: now)
        if activeRoomId == nil {
            activeRoomId = Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
        }
        connectSignal(listening: true)
    }

    func stopSession() {
        isListening = false
        isMonitoring = false
        isDimmed = false
        isTalking = false
        isVideoActive = false
        sessionState = .quiet
        heard = .quiet
        lastAlertText = nil
        alertStartedAtMs = nil
        isTestAlert = false
        cancelSnooze()
        soundPlayer.stopAlarm()
        Notifier.shared.clearAlert()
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
        cancelSnooze()
        let until = nowMs() + Int64(minutes) * 60_000
        snoozedUntilMs = until
        sessionState = .quiet
        lastAlertText = nil
        soundPlayer.stopAlarm()
        Notifier.shared.clearAlert()
        snoozeTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(minutes * 60))
            guard !Task.isCancelled else { return }
            await MainActor.run {
                if self?.snoozedUntilMs == until {
                    self?.snoozedUntilMs = nil
                }
            }
        }
    }

    func cancelSnooze() {
        snoozeTask?.cancel()
        snoozeTask = nil
        snoozedUntilMs = nil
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
                            self?.isConnected = connected
                        }
                    }
                )
            } catch {
                AppLog.app.error("Signal connect failed: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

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
            if let rawDevices = json["devices"] as? [[String: Any]],
               let devData = try? JSONSerialization.data(withJSONObject: rawDevices),
               let devices = try? JSONDecoder().decode([RoomDevice].self, from: devData) {
                applyRoomDevices(devices)
            }
            if event.type == "welcome", let rawPending = json["pending"] as? [[String: Any]] {
                applyPendingDevices(rawPending)
            }
        case "presence":
            if let online = json["online"] as? Bool,
               let roomId = activeRoomId,
               let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
                let listening = (json["listening"] as? Bool) ?? false
                if online && listening {
                    babyPhones[idx].status = .listening
                } else if online {
                    babyPhones[idx].status = .notListening
                } else {
                    babyPhones[idx].status = .offline
                }
            }
        case "alert":
            guard !isSnoozed else { return }
            let now = nowMs()
            sessionState = .alert
            heard = .crying
            alertStartedAtMs = now
            isTestAlert = false
            let title = L10n.tr("alert_crying", activeBabyName)
            let body = L10n.tr("alert_body")
            lastAlertText = title
            nightLog.append(NightEvent(kind: .alert, atMs: now, note: activeBabyName), nowMs: now)
            Notifier.shared.postAlert(title: title, body: body)
            soundPlayer.startAlarm(kind: .cry)
        case "alert_end":
            acknowledgeAlert()
        case "bye", "leave":
            if let roomId = activeRoomId,
               let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
                babyPhones[idx].status = .offline
            }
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
        if role == .parent,
           waitingForApprovalCheck != nil,
           devices.contains(where: { $0.id == deviceId }) {
            waitingForApprovalCheck = nil
            showPairing = false
            if let roomId = activeRoomId {
                switch setupStep {
                case .parentWaiting, .parentScan, .parentCode:
                    setupStep = .parentPaired(roomId: roomId)
                default:
                    break
                }
            }
        }
        guard let roomId = activeRoomId,
              let baby = devices.first(where: { $0.role == .baby }) else { return }
        if let idx = babyPhones.firstIndex(where: { $0.roomId == roomId }) {
            babyPhones[idx].name = baby.name
            babyPhones[idx].lastSeenMs = baby.lastSeen
            if baby.online && (baby.listening ?? false) {
                babyPhones[idx].status = .listening
            } else if baby.online {
                babyPhones[idx].status = .notListening
            } else {
                babyPhones[idx].status = .offline
            }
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
            activeInvite = invite
        }

        do {
            _ = try await apiClient.createRoom(
                roomId: roomId,
                deviceId: deviceId,
                deviceName: deviceName,
                key: keyStore,
                claimToken: invite.claimToken
            )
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
        connectSignal(listening: false)
        syncApnsToken()
        return true
    }

    func dismissPairingSheet() {
        showPairing = false
        waitingForApprovalCheck = nil
    }

    func approvePendingPairing() {
        let pending = pendingPairingDevice
        let approvedName = pendingPairingName ?? pending?.name ?? ""
        let roomId = activeRoomId
        pendingPairingCheck = nil
        pendingPairingName = nil
        pendingPairingDevice = nil
        if let pending {
            let label = approvedName.isEmpty ? pending.id : approvedName
            if !pairedParentNames.contains(label) {
                pairedParentNames.append(label)
            }
        }
        if setupStep == .nurseryPair {
            isCodeVisible = false
            setupStep = .nurseryPaired(parentName: approvedName)
        }
        guard let pending, let roomId else { return }
        let client = apiClient
        let id = deviceId
        let key = keyStore
        Task {
            do {
                _ = try await client.approveDevice(
                    roomId: roomId,
                    deviceId: id,
                    key: key,
                    targetId: pending.id,
                    targetPub: pending.pub
                )
            } catch {
                pairingError = Self.describeError(error)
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
