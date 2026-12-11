import AVFoundation
import BabyMonitorKit
import UIKit
import UserNotifications

/** Microphone, camera and notification permissions; callbacks arrive on the main thread. */
final class IosPermissions: NSObject, Permissions {
    /** Notification authorisation is only available asynchronously; kept fresh on launch and foreground. */
    private var notificationsAllowed = false
    private var observer: NSObjectProtocol?

    override init() {
        super.init()
        refreshNotifications()
        observer = NotificationCenter.default.addObserver(
            forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main
        ) { [weak self] _ in self?.refreshNotifications() }
    }

    deinit {
        if let observer { NotificationCenter.default.removeObserver(observer) }
    }

    private func refreshNotifications(_ done: ((Bool) -> Void)? = nil) {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let allowed = settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
                || settings.authorizationStatus == .ephemeral
            DispatchQueue.main.async {
                self.notificationsAllowed = allowed
                done?(allowed)
            }
        }
    }

    func has(permission: Permission) -> Bool {
        switch permission {
        case .microphone: return Self.microphoneGranted
        case .camera: return AVCaptureDevice.authorizationStatus(for: .video) == .authorized
        default: return notificationsAllowed
        }
    }

    func request(permission: Permission, callback: @escaping (KotlinBoolean) -> Void) {
        let reply: (Bool) -> Void = { granted in
            DispatchQueue.main.async { callback(KotlinBoolean(bool: granted)) }
        }
        switch permission {
        case .microphone:
            if #available(iOS 17.0, *) {
                AVAudioApplication.requestRecordPermission(completionHandler: reply)
            } else {
                AVAudioSession.sharedInstance().requestRecordPermission(reply)
            }
        case .camera:
            AVCaptureDevice.requestAccess(for: .video, completionHandler: reply)
        default:
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { granted, _ in
                self.refreshNotifications { reply($0 || granted) }
            }
        }
    }

    func canAskAgain(permission: Permission) -> Bool {
        switch permission {
        case .microphone:
            if #available(iOS 17.0, *) { return AVAudioApplication.shared.recordPermission == .undetermined }
            return AVAudioSession.sharedInstance().recordPermission == .undetermined
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined
        default:
            return false
        }
    }

    func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    func batteryOptimized() -> KotlinBoolean? { nil }

    func requestBatteryExemption() {}

    func fullScreenAlertsAllowed() -> KotlinBoolean? { nil }

    func requestFullScreenAlerts() {}

    static var microphoneGranted: Bool {
        if #available(iOS 17.0, *) {
            return AVAudioApplication.shared.recordPermission == .granted
        }
        return AVAudioSession.sharedInstance().recordPermission == .granted
    }
}
