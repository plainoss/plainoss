import BabyMonitorShared
import UIKit
import UserNotifications

/**
 * Local alerts + lock-screen notification categories + APNs device token forwarding.
 *
 * Keeps alert sounds deduplicated when `SoundPlayer` is already ringing in foreground, omits
 * `.default` notification sound on `.warning` (fixes duplicate warning chime), and maps lock-screen
 * button actions (`"going"`, `"pause"`) back into `IosControllerHost`.
 */
final class LocalNotifier: NSObject, Notifier, UNUserNotificationCenterDelegate {
    private let center = UNUserNotificationCenter.current()
    private static let alertCategoryId = "alert"
    private static let alertIdentifier = "bm-alert"
    private static let pairingIdentifier = "bm-pairing-request"

    var onNotificationAction: ((String) -> Void)?
    var onPushToken: ((String, Bool) -> Void)?

    private var actionAllow = "Allow"
    private var actionDeny = "Deny"
    private var actionGoing = "I'm going"
    private var actionPause = "Pause 5 min"

    func configureCategories(going: String, pause: String, allow: String = "Allow", deny: String = "Deny") {
        actionGoing = going
        actionPause = pause
        actionAllow = allow
        actionDeny = deny
        let goingAction = UNNotificationAction(identifier: "going", title: actionGoing, options: [])
        let pauseAction = UNNotificationAction(identifier: "pause", title: actionPause, options: [])
        let alertCat = UNNotificationCategory(
            identifier: Self.alertCategoryId,
            actions: [goingAction, pauseAction],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )
        let pairingCat = UNNotificationCategory(
            identifier: "pairing",
            actions: [
                UNNotificationAction(identifier: "allow_pairing", title: actionAllow, options: [.foreground]),
                UNNotificationAction(identifier: "deny_pairing", title: actionDeny, options: [.destructive]),
            ],
            intentIdentifiers: [],
            options: []
        )
        center.setNotificationCategories([alertCat, pairingCat])
    }

    func install() {
        center.delegate = self
        configureCategories(going: actionGoing, pause: actionPause)
    }

    func registerForRemoteNotificationsIfAuthorized() {
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else {
                return
            }
            DispatchQueue.main.async {
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
    }

    func handleRemoteDeviceToken(_ deviceToken: Data) {
        let hex = deviceToken.map { String(format: "%02x", $0) }.joined()
        onPushToken?(hex, Self.isSandboxEntitlement)
    }

    private static var isSandboxEntitlement: Bool {
        #if DEBUG
        return true
        #else
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url),
              let text = String(data: data, encoding: .isoLatin1)
        else { return false }
        return text.contains("<key>aps-environment</key>\n\t\t<string>development</string>") ||
               text.contains("<key>aps-environment</key><string>development</string>")
        #endif
    }

    // MARK: Notifier

    func showAlert(title: String, body: String, kind: AlarmKind) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.categoryIdentifier = Self.alertCategoryId
        content.interruptionLevel = (kind == .warning) ? .active : .timeSensitive
        // When foregrounded, SoundPlayer already handles chimes/alarms. Even in background,
        // AlarmKind.warning must not attach a duplicate `.default` sound alongside SoundPlayer.chime.
        if kind == .warning {
            content.sound = nil
        } else if UIApplication.shared.applicationState != .active {
            content.sound = UNNotificationSound(named: UNNotificationSoundName("alarm.caf"))
        } else {
            content.sound = nil
        }
        let req = UNNotificationRequest(identifier: Self.alertIdentifier, content: content, trigger: nil)
        center.add(req) { error in
            if let error { Log.app.error("Alert notification failed: \(error.localizedDescription)") }
        }
    }

    func clearAlert() {
        center.removeDeliveredNotifications(withIdentifiers: [Self.alertIdentifier])
        center.removePendingNotificationRequests(withIdentifiers: [Self.alertIdentifier])
    }

    func showPairingRequest(title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.categoryIdentifier = "pairing"
        content.interruptionLevel = .timeSensitive
        content.sound = .default
        let req = UNNotificationRequest(identifier: Self.pairingIdentifier, content: content, trigger: nil)
        center.add(req) { error in
            if let error { Log.app.error("Pairing notification failed: \(error.localizedDescription)") }
        }
    }

    func clearPairingRequest() {
        center.removeDeliveredNotifications(withIdentifiers: [Self.pairingIdentifier])
        center.removePendingNotificationRequests(withIdentifiers: [Self.pairingIdentifier])
    }

    // MARK: UNUserNotificationCenterDelegate

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        // Sound is driven by SoundPlayer while in foreground.
        [.banner, .list]
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let action = response.actionIdentifier
        if action == "going" || action == "pause" {
            await MainActor.run {
                self.onNotificationAction?(action)
            }
        }
    }
}
