import Foundation
import UserNotifications

/// Local time-sensitive alert and foreground banner helper layered alongside `PushNotificationManager`.
@MainActor
final class Notifier {
    static let shared = Notifier()

    private let center = UNUserNotificationCenter.current()
    private let alertIdentifier = "bm-alert"
    private let warningIdentifier = "bm-warning"

    func postAlert(title: String, body: String, sound: Bool = true) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = sound ? .default : nil
        content.interruptionLevel = .timeSensitive
        content.threadIdentifier = "baby-monitor-alert"
        let request = UNNotificationRequest(identifier: alertIdentifier, content: content, trigger: nil)
        center.add(request)
    }

    func clearAlert() {
        center.removePendingNotificationRequests(withIdentifiers: [alertIdentifier])
        center.removeDeliveredNotifications(withIdentifiers: [alertIdentifier])
    }

    func postWarning(title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        content.threadIdentifier = "baby-monitor-warning"
        let request = UNNotificationRequest(identifier: warningIdentifier, content: content, trigger: nil)
        center.add(request)
    }

    func clearWarning() {
        center.removePendingNotificationRequests(withIdentifiers: [warningIdentifier])
        center.removeDeliveredNotifications(withIdentifiers: [warningIdentifier])
    }
}
