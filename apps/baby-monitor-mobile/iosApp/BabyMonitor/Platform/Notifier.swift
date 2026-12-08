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
    private static let pairingCategory = "bm.pairing"
    private let center = UNUserNotificationCenter.current()

    /** The buttons' titles in the app's language ("I'm going", "Pause alerts 5 min"); set once the app exists. */
    var actionTitles: (() -> (going: String, pause: String))?
    private var registeredTitles: [String] = []
    private var appVisible = false
    private var pendingAlert: (title: String, body: String, kind: AlarmKind)?
    private var alertPosted = false

    /** Gates alarm notifications while the app is visible (matching Android's AlertGate). */
    func setAppVisible(_ visible: Bool) {
        guard visible != appVisible else { return }
        appVisible = visible
        guard let alert = pendingAlert else { return }
        if visible {
            withdrawAlert()
        } else if !alertPosted {
            postAlert(title: alert.title, body: alert.body, kind: alert.kind)
            alertPosted = true
        }
    }

    func showAlert(title: String, body: String, kind: AlarmKind) {
        if kind == .warning {
            postAlert(title: title, body: body, kind: kind)
            return
        }
        pendingAlert = (title, body, kind)
        if appVisible {
            withdrawAlert()
        } else {
            postAlert(title: title, body: body, kind: kind)
            alertPosted = true
        }
    }

    private func postAlert(title: String, body: String, kind: AlarmKind) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        // SoundPlayer plays alarm audio in the background audio session; don't stack a second system sound.
        if kind == .warning { content.sound = .default }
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

    /** Registers the alert and pairing categories, again whenever their language changed. */
    private func registerCategories() {
        let titles = actionTitles?()
        let key = titles.map { [$0.going, $0.pause] } ?? []
        guard key != registeredTitles || registeredTitles.isEmpty else { return }
        registeredTitles = key
        let cryActions: [UNNotificationAction]
        let lostActions: [UNNotificationAction]
        if let titles {
            // No .foreground option: the app is already running (background audio) and handles them without opening.
            let going = UNNotificationAction(identifier: Self.goingAction, title: titles.going, options: [])
            let pause = UNNotificationAction(identifier: Self.pauseAction, title: titles.pause, options: [])
            cryActions = [going, pause]
            lostActions = [pause]
        } else {
            cryActions = []
            lostActions = []
        }
        center.setNotificationCategories([
            UNNotificationCategory(
                identifier: Self.cryCategory, actions: cryActions, intentIdentifiers: [],
                options: [.hiddenPreviewsShowTitle, .hiddenPreviewsShowSubtitle]
            ),
            UNNotificationCategory(
                identifier: Self.lostCategory, actions: lostActions, intentIdentifiers: [],
                options: [.hiddenPreviewsShowTitle, .hiddenPreviewsShowSubtitle]
            ),
            // Private lock-screen visibility for pairing requests: no preview details while locked.
            UNNotificationCategory(identifier: Self.pairingCategory, actions: [], intentIdentifiers: [], options: []),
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
        content.categoryIdentifier = Self.pairingCategory
        registerCategories()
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
        pendingAlert = nil
        withdrawAlert()
    }

    private func withdrawAlert() {
        alertPosted = false
        center.removePendingNotificationRequests(withIdentifiers: [Self.alertId])
        center.removeDeliveredNotifications(withIdentifiers: [Self.alertId])
    }
}
