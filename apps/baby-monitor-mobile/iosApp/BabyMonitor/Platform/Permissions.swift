import AVFoundation
import UIKit
import UserNotifications

enum AppPermission: Sendable {
    case microphone
    case camera
    case notifications
}

/// Microphone, camera, and notification permission helpers for iOS 17+.
@MainActor
final class IosPermissions {
    static let shared = IosPermissions()

    private(set) var notificationsAllowed = false
    private(set) var notificationAuthorizationStatus: UNAuthorizationStatus = .notDetermined
#if DEBUG
    private let isUiTest = ProcessInfo.processInfo.arguments.contains("--uitest")
    private var uiTestGrants: Set<AppPermission> = []
    private var uiTestDenied: Set<AppPermission> = []
#endif

    init() {
#if DEBUG
        let args = ProcessInfo.processInfo.arguments
        if args.contains("--uitest-mic-granted") { uiTestGrants.insert(.microphone) }
        if args.contains("--uitest-camera-granted") { uiTestGrants.insert(.camera) }
        if args.contains("--uitest-mic-denied") { uiTestDenied.insert(.microphone) }
        if args.contains("--uitest-camera-denied") { uiTestDenied.insert(.camera) }
        if !isUiTest {
            refreshNotifications()
        }
#else
        refreshNotifications()
#endif
    }

    func refreshNotifications(_ completion: (@Sendable (Bool) -> Void)? = nil) {
#if DEBUG
        if isUiTest {
            let allowed = uiTestGrants.contains(.notifications)
            notificationsAllowed = allowed
            completion?(allowed)
            return
        }
#endif
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let status = settings.authorizationStatus
            let allowed = status == .authorized
                || status == .provisional
                || status == .ephemeral
            Task { @MainActor in
                self.notificationAuthorizationStatus = status
                self.notificationsAllowed = allowed
                completion?(allowed)
            }
        }
    }

    func has(_ permission: AppPermission) -> Bool {
#if DEBUG
        if isUiTest {
            return uiTestGrants.contains(permission)
        }
#endif
        switch permission {
        case .microphone:
            return Self.microphoneGranted
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .authorized
        case .notifications:
            return notificationsAllowed
        }
    }

    func request(_ permission: AppPermission) async -> Bool {
#if DEBUG
        if isUiTest {
            if uiTestDenied.contains(permission) {
                return false
            }
            uiTestGrants.insert(permission)
            if permission == .notifications {
                notificationsAllowed = true
                notificationAuthorizationStatus = .authorized
            }
            return true
        }
#endif
        switch permission {
        case .microphone:
            return await withCheckedContinuation { continuation in
                AVAudioApplication.requestRecordPermission { granted in
                    continuation.resume(returning: granted)
                }
            }
        case .camera:
            return await withCheckedContinuation { continuation in
                AVCaptureDevice.requestAccess(for: .video) { granted in
                    continuation.resume(returning: granted)
                }
            }
        case .notifications:
            let granted = await PushNotificationManager.shared.requestAuthorization()
            notificationsAllowed = granted
            refreshNotifications()
            return granted
        }
    }

    func canAskAgain(_ permission: AppPermission) -> Bool {
#if DEBUG
        if isUiTest {
            return !uiTestGrants.contains(permission) && !uiTestDenied.contains(permission)
        }
#endif
        switch permission {
        case .microphone:
            return AVAudioApplication.shared.recordPermission == .undetermined
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined
        case .notifications:
            return notificationAuthorizationStatus == .notDetermined
        }
    }

    func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    static var microphoneGranted: Bool {
        AVAudioApplication.shared.recordPermission == .granted
    }
}
