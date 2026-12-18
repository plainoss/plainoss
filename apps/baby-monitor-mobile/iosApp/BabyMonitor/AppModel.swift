import BabyMonitorCore
import Foundation
import Observation
import UIKit

@MainActor
@Observable
final class AppModel {
    static let defaultServerURL = URL(string: "https://babymonitor.plainoss.app")!

    var role: AppRole?
    var settings: AppSettings = AppSettings()
    var sessionState: SessionState = .quiet
    var heard: Heard = .quiet
    var isListening = false
    var isDimmed = false
    var isTalking = false
    var isVideoActive = false
    var howlCutDb: Float = 0
    var batteryPercent: Int = 100
    var isCharging = false
    var pendingPairingCheck: String?
    var pendingPairingName: String?
    var pairingCode: String = ""
    var enteredCode: String = ""
    var activeInvite: PairingInvite?
    var nightLog: NightLog = NightLog()
    var babyPhones: [BabyPhoneEntry] = []
    var activeRoomId: String?
    var lastAlertText: String?
    var apnsTokenHex: String?
    var showSettings = false
    var showPairing = false
    var showTonight = false
    var showHearsSheet = false

    let keyStore: DeviceKeyStore
    let deviceId: String
    let serverURL: URL
    let apiClient: SignalApiClient
    let signalClient: SignalWebSocketClient
    let alertDetector = AlertDetector()
    let heardTracker = HeardTracker()
    let howlGuard = HowlGuard()

    init(serverURL: URL? = nil, preview: Bool = false) {
        let configuredURL: URL
        if let serverURL {
            configuredURL = serverURL
        } else if let plist = Bundle.main.object(forInfoDictionaryKey: "BMServerURL") as? String,
                  let parsed = URL(string: plist),
                  !plist.isEmpty {
            configuredURL = parsed
        } else {
            configuredURL = Self.defaultServerURL
        }
        self.serverURL = configuredURL
        self.apiClient = SignalApiClient(baseURL: configuredURL)
        self.signalClient = SignalWebSocketClient(baseURL: configuredURL)
        if preview {
            self.keyStore = DeviceKeyStore()
            self.deviceId = "preview-device-id"
            self.babyPhones = [
                BabyPhoneEntry(roomId: "room-1", name: "Nursery iPhone", status: .listening, pairKey: Data(repeating: 1, count: 32)),
            ]
            self.activeRoomId = "room-1"
            self.batteryPercent = 86
            self.isCharging = true
        } else {
            self.keyStore = DeviceKeyStore()
            self.deviceId = keyStore.deviceId()
            UIDevice.current.isBatteryMonitoringEnabled = true
            refreshBattery()
        }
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
        if newRole == .parent {
            Task {
                _ = await PushNotificationManager.shared.requestAuthorization()
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
    }

    func returnToRoleChoice() {
        stopSession()
        role = nil
    }

    func startListening() {
        isListening = true
        sessionState = .quiet
        nightLog.append(NightEvent(kind: .sessionStart, atMs: nowMs()), nowMs: nowMs())
    }

    func stopSession() {
        isListening = false
        isDimmed = false
        isTalking = false
        isVideoActive = false
        sessionState = .quiet
        heard = .quiet
        Task {
            await signalClient.sendLeave()
            await signalClient.disconnect()
        }
    }

    func triggerTestAlert() {
        sessionState = .alert
        heard = .crying
        let name = activeBabyName
        let title = L10n.tr("alert_test")
        let body = L10n.tr("alert_body")
        lastAlertText = title
        nightLog.append(NightEvent(kind: .alert, atMs: nowMs(), note: name), nowMs: nowMs())
        PushNotificationManager.shared.postLocalAlert(title: title, body: body)
    }

    func acknowledgeAlert() {
        sessionState = .quiet
        heard = .quiet
        lastAlertText = nil
        nightLog.append(NightEvent(kind: .alertEnd, atMs: nowMs()), nowMs: nowMs())
    }

    func restoreHowlVolume() {
        howlGuard.restore()
        howlCutDb = 0
    }

    func handleApnsToken(hex: String, sandbox: Bool) {
        apnsTokenHex = hex
        guard let roomId = activeRoomId, role == .parent else { return }
        Task {
            do {
                try await apiClient.registerPushToken(
                    roomId: roomId,
                    deviceId: deviceId,
                    key: keyStore,
                    tokenHex: hex,
                    sandbox: sandbox
                )
            } catch {
                AppLog.push.error("Failed to sync APNs token: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    func approvePendingPairing() {
        pendingPairingCheck = nil
        pendingPairingName = nil
    }

    func denyPendingPairing() {
        pendingPairingCheck = nil
        pendingPairingName = nil
    }

    func applyPairingPayload(_ raw: String) -> Bool {
        guard let invite = PairingInvite.parse(raw),
              let pairKey = Pairing.pairKey(roomId: invite.roomId, secret: invite.secret) else {
            return false
        }
        let entry = BabyPhoneEntry(roomId: invite.roomId, name: L10n.tr("mode_baby"), status: .checking, pairKey: pairKey)
        if let idx = babyPhones.firstIndex(where: { $0.roomId == invite.roomId }) {
            babyPhones[idx] = entry
        } else {
            babyPhones.append(entry)
        }
        activeRoomId = invite.roomId
        showPairing = false
        return true
    }

    var activeBabyName: String {
        babyPhones.first(where: { $0.roomId == activeRoomId })?.name ?? L10n.tr("baby_default")
    }

    var formattedPairingCode: String {
        if pairingCode.isEmpty {
            return Pairing.formatCode(Self.generateSixDigitCode())
        }
        return Pairing.formatCode(Pairing.normaliseCode(pairingCode))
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

    func refreshInvite() {
        let room = Base64Url.encode(DeviceCrypto.randomBytes(PairingInvite.roomIdBytes))
        activeInvite = PairingInvite.create(roomId: room)
        pairingCode = Self.generateSixDigitCode()
    }

    private static func generateSixDigitCode() -> String {
        let bytes = DeviceCrypto.randomBytes(4)
        let n = bytes.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        return String(format: "%06u", n % 1_000_000)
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
