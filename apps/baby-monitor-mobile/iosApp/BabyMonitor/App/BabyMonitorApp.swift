import BabyMonitorShared
import PlainOssUI
import SwiftUI
import UIKit

enum AppConfig {
    static let serverURL: String = {
        let raw = Bundle.main.object(forInfoDictionaryKey: "BMServerURL") as? String ?? ""
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "https://signal.babymonitor.plainoss.app" : trimmed
    }()
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    weak var runtime: AppRuntime?

    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        runtime?.platform.notifierPlugin.handleRemoteDeviceToken(deviceToken)
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        Log.app.error("APNs registration failed: \(error.localizedDescription)")
    }
}

@MainActor
final class AppRuntime: ObservableObject {
    let platform = IosPlatform()
    let host: IosControllerHost
    let liveActivity = LiveActivityManager()

    var controller: AppController { host.controller }

    init() {
        let alertStrings = IosAlertStrings()
        self.host = IosControllerHost(platform: platform, serverUrl: AppConfig.serverURL, strings: alertStrings)

        let notifier = platform.notifierPlugin
        notifier.configureCategories(
            going: L10n.string("alert_going"),
            pause: L10n.string("alert_snooze"),
            allow: L10n.string("approve_allow"),
            deny: L10n.string("approve_deny")
        )
        notifier.install()
        notifier.onNotificationAction = { [weak self] action in
            self?.host.onNotificationAction(action: action)
        }
        notifier.onPushToken = { [weak self] token, sandbox in
            self?.host.setPushToken(token: token, sandbox: sandbox)
        }
        platform.permissionsPlugin.onNotificationsGranted = {
            notifier.registerForRemoteNotificationsIfAuthorized()
        }
        notifier.registerForRemoteNotificationsIfAuthorized()
    }
}

@main
struct BabyMonitorApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    private static let isRunningTests = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil

    var body: some Scene {
        WindowGroup {
            if Self.isRunningTests {
                Color(hex: 0x14152E).ignoresSafeArea()
            } else {
                BabyMonitorRootScene(appDelegate: appDelegate)
            }
        }
    }
}

private struct BabyMonitorRootScene: View {
    let appDelegate: AppDelegate
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var runtime = AppRuntime()

    var body: some View {
        RootRouterView(runtime: runtime)
            .onAppear { appDelegate.runtime = runtime }
            .onOpenURL { url in
                runtime.host.openUrl(url: url.absoluteString)
            }
            .onChange(of: scenePhase) { _, phase in
                switch phase {
                case .active:
                    runtime.host.setInBackground(background: false)
                    runtime.platform.permissionsPlugin.refreshNotifications()
                case .background:
                    runtime.host.setInBackground(background: true)
                case .inactive:
                    break
                @unknown default:
                    break
                }
            }
    }
}

enum RouteKind: Hashable {
    case nurserySetup
    case nurseryPair
    case nurseryPaired(parentName: String)
    case nurseryHome
    case nurserySession
    case parentScan
    case parentCode
    case parentPaired(pairing: ParentPairing)
    case parentHome
    case parentSession
    case settings
}

struct RootRouterView: View {
    @ObservedObject var runtime: AppRuntime
    @StateObject private var appObs: FlowObserver<AppState>
    @StateObject private var linkObs = FlowObserver<String?>(initial: nil)
    @State private var path: [RouteKind] = []
    @State private var nowMs: Int64

    init(runtime: AppRuntime) {
        self.runtime = runtime
        let controller = runtime.controller
        self._appObs = StateObject(wrappedValue: FlowObserver(initial: controller.state.value as! AppState))
        self._nowMs = State(initialValue: runtime.platform.device.nowMs())
    }

    var body: some View {
        let app = appObs.value
        let palette = activePalette(app: app)
        let running = app.nursery != nil || app.parent != nil

        NavigationStack(path: $path) {
            ModeView(
                interrupted: app.interrupted,
                nowMs: nowMs,
                onBaby: { chooseMode(.baby) },
                onParent: { chooseMode(.parent) },
                onStartAgain: { restartInterrupted(app.interrupted) },
                onDismissInterrupted: { runtime.controller.dismissInterrupted() }
            )
            .navigationBarBackButtonHidden(true)
            .enableInteractivePopGesture(true)
            .navigationDestination(for: RouteKind.self) { route in
                destination(for: route, app: app)
                    .navigationBarBackButtonHidden(true)
                    .enableInteractivePopGesture(route != .nurserySession && route != .parentSession)
            }
        }
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
        .environment(\.bmColors, palette)
        .preferredColorScheme(.dark)
        .onAppear {
            let c = runtime.controller
            appObs.bind {
                for await val in c.state {
                    let s = val as AppState
                    await MainActor.run {
                        appObs.value = s
                        syncLiveActivity(app: s)
                    }
                }
            }
            linkObs.bind {
                for await val in c.pairingLink {
                    await MainActor.run { linkObs.value = val }
                }
            }
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                nowMs = runtime.platform.device.nowMs()
            }
        }
        .onChange(of: running) { _, isRunning in
            if isRunning, let mode = app.mode {
                applyStack(for: mode, app: app)
            } else if !isRunning, let mode = app.mode, path.last == .nurserySession || path.last == .parentSession {
                applyStack(for: mode, app: app)
            }
        }
        .onChange(of: app.pairings.nursery == nil) { _, _ in
            if app.mode == .baby, path.last == .nurseryHome {
                applyStack(for: .baby, app: app)
            }
        }
        .onChange(of: app.pairings.parents.isEmpty) { _, _ in
            if app.mode == .parent, path.last == .parentHome {
                applyStack(for: .parent, app: app)
            }
        }
        .onChange(of: linkObs.value) { _, link in
            if link != nil && !running {
                runtime.controller.setMode(mode: .parent)
                path = [.parentScan]
            }
        }
    }

    @ViewBuilder
    private func destination(for route: RouteKind, app: AppState) -> some View {
        switch route {
        case .nurserySetup, .nurseryPair, .nurseryPaired, .nurseryHome, .nurserySession:
            nurseryDestination(for: route, app: app)
        case .parentScan, .parentCode, .parentPaired, .parentHome, .parentSession:
            parentDestination(for: route, app: app)
        case .settings:
            SettingsView(
                controller: runtime.controller,
                app: app,
                onAddBabyPhone: { path = [.parentScan] },
                onBack: { if !path.isEmpty { path.removeLast() } }
            )
        }
    }

    @ViewBuilder
    private func nurseryDestination(for route: RouteKind, app: AppState) -> some View {
        switch route {
        case .nurserySetup:
            NurseryPairView(
                controller: runtime.controller,
                onPaired: { parentName in
                    path = [.nurseryPaired(parentName: parentName)]
                },
                onBack: {
                    if path.count > 1 { path.removeLast() } else { path = [] }
                }
            )
        case .nurseryPair:
            NurseryPairView(
                controller: runtime.controller,
                onPaired: { parentName in
                    path = [.nurseryPaired(parentName: parentName)]
                },
                onBack: {
                    if path.count > 1 { path.removeLast() } else { path = [] }
                }
            )
        case .nurseryPaired(let parentName):
            NurseryPairedView(
                controller: runtime.controller,
                nurseryRoomId: app.pairings.nursery?.roomId ?? "",
                parentName: parentName,
                onStartListening: {
                    startNurseryWithMicPermission()
                },
                onDone: { path = [.nurseryHome] }
            )
        case .nurseryHome:
            NurseryHomeView(
                controller: runtime.controller,
                app: app,
                onStart: {
                    startNurseryWithMicPermission()
                },
                onAddParent: { path.append(.nurseryPair) },
                onSettings: { path.append(.settings) },
                onChangeMode: {
                    runtime.controller.setMode(mode: nil)
                    path = []
                }
            )
        case .nurserySession:
            if let nursery = app.nursery {
                NurserySessionView(
                    controller: runtime.controller,
                    engine: nursery,
                    sessionHost: runtime.platform.sessionPlugin
                )
            } else {
                ProgressView()
            }
        default:
            EmptyView()
        }
    }

    @ViewBuilder
    private func parentDestination(for route: RouteKind, app: AppState) -> some View {
        switch route {
        case .parentScan:
            ParentScanView(
                controller: runtime.controller,
                onPaired: { pairing in path = [.parentPaired(pairing: pairing)] },
                onTypeCode: { path.append(.parentCode) },
                onBack: {
                    if path.count > 1 { path.removeLast() } else { path = [] }
                }
            )
        case .parentCode:
            ParentCodeView(
                controller: runtime.controller,
                onPaired: { pairing in path = [.parentPaired(pairing: pairing)] },
                onScanInstead: { if !path.isEmpty { path.removeLast() } },
                onBack: { if !path.isEmpty { path.removeLast() } }
            )
        case .parentPaired(let pairing):
            ParentPairedView(
                controller: runtime.controller,
                pairing: pairing,
                onStartMonitoring: {
                    promptNotificationsIfNeeded()
                    runtime.controller.startParent(roomId: pairing.roomId)
                    path = [.parentSession]
                },
                onDone: { path = [.parentHome] }
            )
        case .parentHome:
            ParentHomeView(
                controller: runtime.controller,
                app: app,
                nowMs: nowMs,
                onStart: { roomId in
                    promptNotificationsIfNeeded()
                    runtime.controller.startParent(roomId: roomId)
                    path = [.parentSession]
                },
                onAddBaby: { path.append(.parentScan) },
                onSettings: { path.append(.settings) },
                onChangeMode: {
                    runtime.controller.setMode(mode: nil)
                    path = []
                }
            )
        case .parentSession:
            if let parent = app.parent {
                ParentSessionView(
                    controller: runtime.controller,
                    engine: parent,
                    app: app,
                    nowMs: nowMs,
                    onSettings: { path.append(.settings) },
                    onPairAgain: {
                        runtime.controller.stopSession()
                        path = [.parentScan]
                    }
                )
            } else {
                ProgressView()
            }
        default:
            EmptyView()
        }
    }

    private func chooseMode(_ mode: PhoneMode) {
        runtime.controller.setMode(mode: mode)
        applyStack(for: mode, app: appObs.value)
    }

    private func applyStack(for mode: PhoneMode, app: AppState) {
        if app.nursery != nil {
            path = [.nurseryHome, .nurserySession]
            return
        }
        if app.parent != nil {
            path = [.parentHome, .parentSession]
            return
        }
        let sharedStack = AppRouteKt.modeStack(mode: mode, app: app)
        path = sharedStack.compactMap { route -> RouteKind? in
            switch onEnum(of: route) {
            case .mode: return nil
            case .nurserySetup: return .nurseryPair
            case .nurseryPair: return .nurseryPair
            case .nurseryHome: return .nurseryHome
            case .parentScan: return .parentScan
            case .parentHome: return .parentHome
            default: return nil
            }
        }
    }

    private func startNurseryWithMicPermission() {
        let perms = runtime.platform.permissions
        if perms.has(permission: .microphone) {
            runtime.controller.startNursery()
            path = [.nurserySession]
        } else {
            perms.request(permission: .microphone) { _ in
                runtime.controller.startNursery()
                path = [.nurserySession]
            }
        }
    }

    private func restartInterrupted(_ session: RunningSession?) {
        guard let session else { return }
        runtime.controller.dismissInterrupted()
        runtime.controller.setMode(mode: session.mode)
        if session.mode == .baby {
            startNurseryWithMicPermission()
        } else {
            promptNotificationsIfNeeded()
            runtime.controller.startParent(roomId: session.roomId)
            path = [.parentSession]
        }
    }

    private func promptNotificationsIfNeeded() {
        let perms = runtime.platform.permissions
        if !perms.has(permission: .notifications) && perms.canAskAgain(permission: .notifications) {
            perms.request(permission: .notifications) { _ in }
        }
    }

    private func activePalette(app: AppState) -> BmColors {
        let clock = runtime.platform.device.nowMs()
        let isParent = app.parent != nil
        let isNight: Bool
        if isParent && clock < app.settings.nightOverrideUntil {
            isNight = app.settings.nightOverride
        } else if app.settings.nightMode == "on" {
            isNight = isParent
        } else if app.settings.nightMode == "off" {
            isNight = false
        } else {
            isNight = isParent && BmFormat.isNightHour(nowMs)
        }
        return isNight ? .horizon : .moonlight
    }

    private func syncLiveActivity(app: AppState) {
        if let parent = app.parent {
            let name = L10n.babyDisplayName(parent.pairing.babyName)
            let status = (parent.ui.value as? ParentUi)?.alert != nil
                ? L10n.format("alert_crying", name)
                : L10n.string("state_monitoring")
            let hasAlert = (parent.ui.value as? ParentUi)?.alert != nil
            runtime.liveActivity.sync(
                active: true,
                babyName: name,
                roleLabel: L10n.string("mode_parent"),
                statusText: status,
                isAlert: hasAlert
            )
        } else if let _ = app.nursery {
            let name = runtime.platform.device.deviceName
            runtime.liveActivity.sync(
                active: true,
                babyName: name,
                roleLabel: L10n.string("mode_baby"),
                statusText: L10n.string("nursery_listening"),
                isAlert: false
            )
        } else {
            runtime.liveActivity.sync(active: false, babyName: "", roleLabel: "", statusText: "", isAlert: false)
        }
    }
}
