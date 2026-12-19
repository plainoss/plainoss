import Foundation
import os
import UserNotifications

enum AppLog {
    static let app = Logger(subsystem: "app.plainoss.babymonitor", category: "app")
    static let audio = Logger(subsystem: "app.plainoss.babymonitor", category: "audio")
    static let push = Logger(subsystem: "app.plainoss.babymonitor", category: "push")
}

/// Manages notification permissions, local time-sensitive alerts, and APNs device token conversion.
@MainActor
final class PushNotificationManager: NSObject, UNUserNotificationCenterDelegate {
    static let shared = PushNotificationManager()

    var onDeviceToken: ((String, Bool) -> Void)?
    var onNotificationTapped: (() -> Void)?
    private(set) var lastTokenHex: String?

    func configureDelegate() {
        UNUserNotificationCenter.current().delegate = self
    }

    static func hexToken(from data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }

    static var isSandboxBuild: Bool {
        #if DEBUG
        return true
        #else
        return false
        #endif
    }

    func requestAuthorization() async -> Bool {
        do {
            let center = UNUserNotificationCenter.current()
            center.delegate = self
            return try await center.requestAuthorization(options: [.alert, .sound, .badge])
        } catch {
            AppLog.push.error("Notification permission error: \(error.localizedDescription, privacy: .public)")
            return false
        }
    }

    func handleRegisteredToken(_ deviceToken: Data) {
        let hex = Self.hexToken(from: deviceToken)
        lastTokenHex = hex
        AppLog.push.info("APNs registered (\(hex.count, privacy: .public) hex chars, sandbox=\(Self.isSandboxBuild, privacy: .public))")
        onDeviceToken?(hex, Self.isSandboxBuild)
    }

    func postLocalAlert(title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        content.threadIdentifier = "baby-monitor-alert"
        let request = UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound, .list]
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        await MainActor.run {
            self.onNotificationTapped?()
        }
    }
}
