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

    init() {
        refreshNotifications()
    }

    func refreshNotifications(_ completion: (@Sendable (Bool) -> Void)? = nil) {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let allowed = settings.authorizationStatus == .authorized
                || settings.authorizationStatus == .provisional
                || settings.authorizationStatus == .ephemeral
            Task { @MainActor in
                self.notificationsAllowed = allowed
                completion?(allowed)
            }
        }
    }

    func has(_ permission: AppPermission) -> Bool {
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
            return granted
        }
    }

    func canAskAgain(_ permission: AppPermission) -> Bool {
        switch permission {
        case .microphone:
            return AVAudioApplication.shared.recordPermission == .undetermined
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined
        case .notifications:
            return false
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
