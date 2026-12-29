import BabyMonitorCore
import SwiftUI
import UIKit

final class AppDelegate: NSObject, UIApplicationDelegate {
    weak var model: AppModel?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        PushNotificationManager.shared.configureDelegate()
        PushNotificationManager.shared.onDeviceToken = { [weak self] hex, sandbox in
            Task { @MainActor in
                self?.model?.handleApnsToken(hex: hex, sandbox: sandbox)
            }
        }
        PushNotificationManager.shared.onNotificationTapped = { [weak self] in
            Task { @MainActor in
                self?.model?.handleAlertNotificationTap()
            }
        }
        return true
    }

    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        Task { @MainActor in
            PushNotificationManager.shared.handleRegisteredToken(deviceToken)
        }
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        AppLog.push.error("APNs registration failed: \(error.localizedDescription, privacy: .public)")
    }
}

@main
struct BabyMonitorApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var model = AppModel.makeForLaunch()

    var body: some Scene {
        WindowGroup {
            Group {
                switch model.role {
                case nil:
                    RoleChoiceView(model: model)
                case .baby:
                    switch model.setupStep {
                    case .nurserySetup:
                        NurserySetupView(model: model)
                    case .nurseryPair:
                        NurseryPairScreen(model: model)
                    default:
                        NurseryView(model: model)
                    }
                case .parent:
                    switch model.setupStep {
                    case .parentScan:
                        ParentScanView(model: model)
                    case .parentCode:
                        ParentCodeView(model: model)
                    case let .parentWaiting(checkNumber):
                        WaitingForApprovalView(model: model, checkNumber: checkNumber)
                    default:
                        ParentView(model: model)
                    }
                }
            }
            .sheet(isPresented: $model.showPairing, onDismiss: {
                if model.waitingForApprovalCheck != nil {
                    model.cancelParentJoin()
                }
            }) {
                PairingView(model: model)
                    .interactiveDismissDisabled(model.waitingForApprovalCheck != nil)
            }
            .sheet(isPresented: $model.showSettings) {
                SettingsView(model: model)
            }
            .onAppear {
                appDelegate.model = model
            }
            .preferredColorScheme(.dark)
        }
    }
}
