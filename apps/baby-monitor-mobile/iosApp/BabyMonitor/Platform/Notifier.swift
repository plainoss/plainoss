import BabyMonitorKit
import UIKit
import UserNotifications

/**
 * Alert notifications. Time Sensitive so they break through Focus and show on the lock screen; the loud part is
 * the alarm the app itself plays (the background audio session keeps it running).
 */
final class LocalNotifier: NSObject, Notifier {
    static let alertId = "bm.alert"
    /** Warnings (low battery, a missed cry, a problem): their own notification, so they never replace an alarm's. */
    static let warningId = "bm.warning"
    /** Button ids, handled in AppDelegate (IosApp.onNotificationAction). */
    static let goingAction = "going"
    static let pauseAction = "pause"
    private static let cryCategory = "bm.alert.cry"
    private static let lostCategory = "bm.alert.lost"
    private let center = UNUserNotificationCenter.current()

    /** The buttons' titles in the app's language ("I'm going", "Pause alerts 5 min"); set once the app exists. */
    var actionTitles: (() -> (going: String, pause: String))?
    private var registeredTitles: [String] = []

    func showAlert(title: String, body: String, kind: AlarmKind) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.threadIdentifier = "bm.alerts"
        content.interruptionLevel = .timeSensitive
        content.relevanceScore = 1
        content.userInfo = ["kind": kind.name]
        // Answer from the lock screen: "I'm going" / "Pause alerts 5 min" for a cry, pause for a lost connection.
        if kind == .cry {
            content.categoryIdentifier = Self.cryCategory
        } else if kind == .connectionLost {
            content.categoryIdentifier = Self.lostCategory
        }
        registerCategories()
        // Same id: a new alert replaces the previous one instead of stacking up overnight; warnings apart.
        let request = UNNotificationRequest(identifier: kind == .warning ? Self.warningId : Self.alertId, content: content, trigger: nil)
        center.add(request) { error in
            if let error { Log.app.error("Notification failed: \(error.localizedDescription)") }
        }
    }

    /** Registers the alert buttons, again whenever their language changed. */
    private func registerCategories() {
        guard let titles = actionTitles?() else { return }
        let key = [titles.going, titles.pause]
        guard key != registeredTitles else { return }
        registeredTitles = key
        // No .foreground option: the app is already running (background audio) and handles them without opening.
        let going = UNNotificationAction(identifier: Self.goingAction, title: titles.going, options: [])
        let pause = UNNotificationAction(identifier: Self.pauseAction, title: titles.pause, options: [])
        center.setNotificationCategories([
            UNNotificationCategory(identifier: Self.cryCategory, actions: [going, pause], intentIdentifiers: []),
            UNNotificationCategory(identifier: Self.lostCategory, actions: [pause], intentIdentifiers: []),
        ])
    }

    static let pairingId = "bm.pairing"

    /** A parent phone asks to listen while this baby phone listens; the app shows Allow and Deny when opened. */
    func showPairingRequest(title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        let request = UNNotificationRequest(identifier: Self.pairingId, content: content, trigger: nil)
        center.add(request) { error in
            if let error { Log.app.error("Notification failed: \(error.localizedDescription)") }
        }
    }

    func clearPairingRequest() {
        center.removePendingNotificationRequests(withIdentifiers: [Self.pairingId])
        center.removeDeliveredNotifications(withIdentifiers: [Self.pairingId])
    }

    func clearAlert() {
        center.removePendingNotificationRequests(withIdentifiers: [Self.alertId])
        center.removeDeliveredNotifications(withIdentifiers: [Self.alertId])
    }
}
