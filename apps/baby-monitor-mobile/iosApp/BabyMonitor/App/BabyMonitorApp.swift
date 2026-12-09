import BabyMonitorKit
import SwiftUI
import UserNotifications

@main
struct BabyMonitorApp: SwiftUI.App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            Group {
                // Unit tests run inside the app: keep the UI and the engines out of their way.
                if AppConfig.isRunningTests { Color("LaunchBackground") } else { ComposeRoot(app: appDelegate.app) }
            }
            .ignoresSafeArea()
            .background(Color("LaunchBackground"))
            .preferredColorScheme(.dark)
            // https://babymonitor.plainoss.app/p#bm1:… opened from the camera app (needs Associated Domains).
            .onOpenURL { url in
                guard !AppConfig.isRunningTests else { return }
                appDelegate.app.openUrl(url: url.absoluteString)
            }
        }
        .onChange(of: scenePhase) { phase in
            guard !AppConfig.isRunningTests else { return }
            // .inactive (Control Center, a call banner) keeps the app on screen; only .background counts.
            let background = phase == .background
            appDelegate.platform.lifecycle.setBackground(background)
            appDelegate.app.setInBackground(background: background)
        }
    }
}

/** Hosts the shared Compose UI. */
private struct ComposeRoot: UIViewControllerRepresentable {
    let app: IosApp

    func makeUIViewController(context: Context) -> UIViewController {
        let vc = app.viewController()
        vc.view.backgroundColor = UIColor(named: "LaunchBackground")
        return vc
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    private(set) lazy var platform = IosPlatform()
    private(set) lazy var app = IosApp(platform: platform, views: VideoViewFactory(), serverUrl: AppConfig.serverURL)

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        Log.app.info("Launch, server \(AppConfig.serverURL, privacy: .public)")
        if AppConfig.isRunningTests { return true }
        _ = app // Initialises the controller (loads interrupted-session state; nothing auto-resumes at launch).
        platform.lifecycle.setBackground(application.applicationState == .background)
        if let notifier = platform.notifier as? LocalNotifier {
            let app = self.app
            notifier.actionTitles = { (app.goingActionTitle, app.pauseActionTitle) }
        }
        return true
    }

    /**
     * While the app is open, an alarm (crying, connection lost, a test) goes only to the notification list: the
     * in-app alarm screen has its buttons, and a banner over it would catch the taps meant for Stop. The app plays
     * the alarm itself. Other notices (low battery, a missed cry) still show as a banner.
     */
    func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let kind = notification.request.content.userInfo["kind"] as? String
        let alarm = notification.request.identifier == LocalNotifier.alertId && kind != nil && kind != AlarmKind.warning.name
        completionHandler(alarm ? [.list] : [.banner, .list, .sound])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        // Tapping the alert just opens the app, which shows the alert screen; its buttons go to the session.
        let action = response.actionIdentifier
        DispatchQueue.main.async {
            if action == LocalNotifier.goingAction || action == LocalNotifier.pauseAction {
                self.app.onNotificationAction(action: action)
            }
            completionHandler()
        }
    }
}

enum AppConfig {
    /** BMServerURL from Info.plist (set per configuration in project.yml). */
    static let serverURL: String = {
        let value = (Bundle.main.object(forInfoDictionaryKey: "BMServerURL") as? String)?
            .trimmingCharacters(in: .whitespaces) ?? ""
        if value.isEmpty || value.hasPrefix("$(") {
            #if DEBUG
            return "http://localhost:8787"
            #else
            return "https://babymonitor.plainoss.app"
            #endif
        }
        return value
    }()

    static let isRunningTests = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
}
