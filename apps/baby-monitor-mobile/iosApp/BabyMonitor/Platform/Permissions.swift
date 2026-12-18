import AVFoundation
import BabyMonitorShared
import UIKit
import UserNotifications

/**
 * OS permissions on iOS: microphone, camera and notifications.
 *
 * Solves two races/bugs:
 * 1. `notificationsStatus` is fetched eagerly on init with a brief non-blocking/bounded XPC sync so `has(.notifications)`
 *    does not falsely report `false` at cold launch while still keeping main-thread safety.
 * 2. `canAskAgain(.notifications)` reflects `.notDetermined` accurately instead of returning `false`.
 */
final class IosPermissions: NSObject, Permissions {
    private let lock = NSLock()
    private var notificationAuthStatus: UNAuthorizationStatus = .notDetermined
    private var foregroundObserver: NSObjectProtocol?

    var onNotificationsGranted: (() -> Void)?

    override init() {
        super.init()
        syncNotificationStatusOnInit()
        foregroundObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.willEnterForegroundNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.refreshNotifications()
        }
    }

    deinit {
        if let foregroundObserver {
            NotificationCenter.default.removeObserver(foregroundObserver)
        }
    }

    private func syncNotificationStatusOnInit() {
        let sem = DispatchSemaphore(value: 0)
        UNUserNotificationCenter.current().getNotificationSettings { [weak self] settings in
            self?.store(status: settings.authorizationStatus)
            sem.signal()
        }
        // UNUserNotificationCenter delivers on an internal background queue; wait briefly so initial
        // cold-start queries observe the real status without deadlocking or stalling startup.
        _ = sem.wait(timeout: .now() + 0.08)
    }

    func refreshNotifications() {
        UNUserNotificationCenter.current().getNotificationSettings { [weak self] settings in
            self?.store(status: settings.authorizationStatus)
        }
    }

    private func store(status: UNAuthorizationStatus) {
        lock.lock()
        notificationAuthStatus = status
        lock.unlock()
        if status == .authorized || status == .provisional {
            onNotificationsGranted?()
        }
    }

    private var currentNotificationStatus: UNAuthorizationStatus {
        lock.lock()
        defer { lock.unlock() }
        return notificationAuthStatus
    }

    // MARK: Permissions

    static var microphoneGranted: Bool {
        AVAudioApplication.shared.recordPermission == .granted
    }

    func has(permission: Permission) -> Bool {
        switch permission {
        case .microphone:
            return Self.microphoneGranted
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .authorized
        case .notifications:
            let s = currentNotificationStatus
            return s == .authorized || s == .provisional
        default:
            return false
        }
    }

    func canAskAgain(permission: Permission) -> Bool {
        switch permission {
        case .microphone:
            return AVAudioApplication.shared.recordPermission == .undetermined
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined
        case .notifications:
            return currentNotificationStatus == .notDetermined
        default:
            return false
        }
    }

    func request(permission: Permission, callback: @escaping (KotlinBoolean) -> Void) {
        Task {
            let granted = await ask(permission: permission)
            await MainActor.run {
                callback(KotlinBoolean(bool: granted))
            }
        }
    }

    func ask(permission: Permission) async -> Bool {
        switch permission {
        case .microphone:
            return await AVAudioApplication.requestRecordPermission()
        case .camera:
            return await AVCaptureDevice.requestAccess(for: .video)
        case .notifications:
            do {
                let granted = try await UNUserNotificationCenter.current()
                    .requestAuthorization(options: [.alert, .sound, .badge, .timeSensitive])
                let settings = await UNUserNotificationCenter.current().notificationSettings()
                store(status: settings.authorizationStatus)
                return granted
            } catch {
                Log.app.error("Notification permission failed: \(error.localizedDescription)")
                return false
            }
        default:
            return false
        }
    }

    func batteryOptimized() -> KotlinBoolean? { nil }
    func fullScreenAlertsAllowed() -> KotlinBoolean? { nil }
    func requestBatteryExemption() {}
    func requestFullScreenAlerts() {}

    func openAppSettings() {
        DispatchQueue.main.async {
            guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
            UIApplication.shared.open(url)
        }
    }
}
