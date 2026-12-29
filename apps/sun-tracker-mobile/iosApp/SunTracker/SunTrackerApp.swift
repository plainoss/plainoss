import PlainOssUI
import SunTrackerCore
import SwiftUI
import UIKit

@main
@MainActor
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        configurationForConnecting connectingSceneSession: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        let config = UISceneConfiguration(name: "Default Configuration", sessionRole: connectingSceneSession.role)
        config.delegateClass = SceneDelegate.self
        return config
    }
}

@MainActor
final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private var store: SunStore?

    func scene(
        _ scene: UIScene,
        willConnectTo session: UISceneSession,
        options connectionOptions: UIScene.ConnectionOptions
    ) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let context = Self.makeLaunchContext()
        self.store = context.store

        let initialDarkBehind: Bool = switch context.initialTab {
        case .sky:
            SkyPalette.forAltitude(context.store.sun.sun.altitude).isDark
        case .map:
            MapStyle.resolve(context.store.mapStyle) == .dark || MapStyle.resolve(context.store.mapStyle) == .satellite
        case .ar:
            true
        }

        let host = StatusBarHostingController(rootView: AnyView(EmptyView()))
        host.statusBarStyle = initialDarkBehind ? .lightContent : .darkContent
        host.rootView = AnyView(
            SunRootView(
                store: context.store,
                injectedPoses: context.injectedPoses,
                injectedInitialCameraAccess: context.injectedInitialCameraAccess,
                initialTab: context.initialTab,
                initialSkyCharts: context.initialSkyCharts,
                initialMapExpanded: context.initialMapExpanded
            ) { [weak host] darkBehind in
                host?.statusBarStyle = darkBehind ? .lightContent : .darkContent
            }
        )

        let window = UIWindow(windowScene: windowScene)
        window.rootViewController = host
        window.makeKeyAndVisible()
        self.window = window
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        store?.onResume()
    }

    private struct LaunchContext {
        let store: SunStore
        let injectedPoses: PoseProviding?
        let injectedInitialCameraAccess: CameraAccess?
        let initialTab: SunTab
        let initialSkyCharts: Bool
        let initialMapExpanded: Bool
    }

    private static func makeLaunchContext() -> LaunchContext {
        #if DEBUG
        if let config = UITestLaunchConfig.fromProcessInfo() {
            let suiteName = "app.plainoss.suntracker.uitest"
            let defaults = UserDefaults(suiteName: suiteName) ?? .standard
            defaults.removePersistentDomain(forName: suiteName)
            let placeStore = UserDefaultsPlaceStore(defaults: defaults)
            if let initialPlace = config.initialPlace {
                _ = placeStore.rememberPlace(initialPlace)
            }
            if let favoritePlace = config.favoritePlace {
                _ = placeStore.toggleFavorite(favoritePlace)
            }
            let lookup = UITestPlaceLookup()
            let clockMillis = config.clockMillis
            let fixedClock: (@Sendable () -> Int64) = { clockMillis ?? Int64(Date().timeIntervalSince1970 * 1000.0) }
            let testStore = SunStore(
                store: placeStore,
                lookup: lookup,
                clock: fixedClock,
                startTicker: config.clockMillis == nil
            )
            return LaunchContext(
                store: testStore,
                injectedPoses: config.injectedPoses,
                injectedInitialCameraAccess: config.injectedCameraAccess,
                initialTab: config.initialTab,
                initialSkyCharts: config.initialSkyCharts,
                initialMapExpanded: config.initialMapExpanded
            )
        }

        // Unit test host process: avoid touching CoreLocation XPC or background clock tickers.
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {
            let suiteName = "app.plainoss.suntracker.testhost"
            let defaults = UserDefaults(suiteName: suiteName) ?? .standard
            defaults.removePersistentDomain(forName: suiteName)
            let testStore = SunStore(
                store: UserDefaultsPlaceStore(defaults: defaults),
                lookup: UITestPlaceLookup(),
                startTicker: false
            )
            return LaunchContext(
                store: testStore,
                injectedPoses: nil,
                injectedInitialCameraAccess: nil,
                initialTab: .sky,
                initialSkyCharts: false,
                initialMapExpanded: false
            )
        }
        #endif

        return LaunchContext(
            store: SunStore(),
            injectedPoses: nil,
            injectedInitialCameraAccess: nil,
            initialTab: .sky,
            initialSkyCharts: false,
            initialMapExpanded: false
        )
    }
}

#if DEBUG
private struct UITestLaunchConfig {
    let initialPlace: Place?
    let favoritePlace: Place?
    let clockMillis: Int64?
    let injectedPoses: PoseProviding?
    let injectedCameraAccess: CameraAccess?
    let initialTab: SunTab
    let initialSkyCharts: Bool
    let initialMapExpanded: Bool

    @MainActor
    static func fromProcessInfo() -> UITestLaunchConfig? {
        let args = ProcessInfo.processInfo.arguments
        guard args.contains("--uitest") else { return nil }
        let munich = Place(name: "Munich", detail: "Marienplatz, Bavaria, Germany", point: GeoPoint(latitude: 48.1374, longitude: 11.5755), zoneId: "Europe/Berlin")
        let tromso = Place(name: "Tromsø", detail: "Troms, Norway", point: GeoPoint(latitude: 69.6492, longitude: 18.9553), zoneId: "Europe/Oslo")
        let sydney = Place(name: "Sydney", detail: "New South Wales, Australia", point: GeoPoint(latitude: -33.8568, longitude: 151.2153), zoneId: "Australia/Sydney")

        let placeArg = args.first(where: { $0.hasPrefix("--uitest-place=") })?.split(separator: "=", maxSplits: 1).last.map(String.init)
        let initialPlace: Place? = switch placeArg {
        case "munich": munich
        case "tromso": tromso
        case "sydney": sydney
        default: nil
        }

        let tabArg = args.first(where: { $0.hasPrefix("--uitest-tab=") })?.split(separator: "=", maxSplits: 1).last.map(String.init)
        let initialTab: SunTab = switch tabArg {
        case "map": .map
        case "ar": .ar
        default: .sky
        }

        let clockArg = args.first(where: { $0.hasPrefix("--uitest-clock=") })?.split(separator: "=", maxSplits: 1).last.flatMap { Int64($0) }
        let headingArg = args.first(where: { $0.hasPrefix("--uitest-pose-heading=") })?.split(separator: "=", maxSplits: 1).last.flatMap { Double($0) } ?? 185.0
        let pitchArg = args.first(where: { $0.hasPrefix("--uitest-pose-pitch=") })?.split(separator: "=", maxSplits: 1).last.flatMap { Double($0) } ?? 18.0
        let fav = args.contains("--uitest-with-favorite") ? sydney : nil
        let arNeedsExplanation = args.contains("--uitest-ar-needs-explanation")
        let arDeclined = args.contains("--uitest-ar-declined")
        let cameraAccess: CameraAccess? = arNeedsExplanation ? .needsExplanation : (arDeclined ? .declined : nil)
        let poses = StaticPoseSource(pose: CameraPose.fromHeadingPitch(heading: headingArg, pitch: pitchArg), compassUnreliable: args.contains("--uitest-compass-unreliable"))
        return UITestLaunchConfig(
            initialPlace: initialPlace,
            favoritePlace: fav,
            clockMillis: clockArg,
            injectedPoses: poses,
            injectedCameraAccess: cameraAccess,
            initialTab: initialTab,
            initialSkyCharts: args.contains("--uitest-sky-charts"),
            initialMapExpanded: args.contains("--uitest-map-expanded")
        )
    }
}

@MainActor
private final class UITestPlaceLookup: PlaceLookingUp {
    var canSearchAddresses: Bool { true }
    private let catalog: [Place] = [
        Place(name: "Munich", detail: "Marienplatz, Bavaria, Germany", point: GeoPoint(latitude: 48.1374, longitude: 11.5755), zoneId: "Europe/Berlin"),
        Place(name: "Tromsø", detail: "Troms, Norway", point: GeoPoint(latitude: 69.6492, longitude: 18.9553), zoneId: "Europe/Oslo"),
        Place(name: "Sydney", detail: "New South Wales, Australia", point: GeoPoint(latitude: -33.8568, longitude: 151.2153), zoneId: "Australia/Sydney"),
        Place(name: "Tokyo", detail: "Shibuya, Tokyo, Japan", point: GeoPoint(latitude: 35.6762, longitude: 139.6503), zoneId: "Asia/Tokyo"),
    ]

    func hasLocationPermission() -> Bool { false }
    func requestLocationPermission() async {}
    func currentPlace() async -> LocationResult { .permissionMissing }

    func search(query: String) async throws -> [Place] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.caseInsensitiveCompare("offline") == .orderedSame {
            throw URLError(.notConnectedToInternet)
        }
        if let pt = GeoPoint.parse(trimmed) {
            return [await placeAt(point: pt)]
        }
        return catalog.filter {
            $0.name.localizedCaseInsensitiveContains(trimmed) || $0.detail.localizedCaseInsensitiveContains(trimmed)
        }
    }

    func placeAt(point: GeoPoint) async -> Place {
        let zone = TimeZoneResolver.resolve(point)
        return Place(name: SunStrings.localized("place_dropped_pin"), detail: SunFormat.coordinates(latitude: point.latitude, longitude: point.longitude, labels: SunStrings.formatLabels), point: point, zoneId: zone)
    }
}
#endif

private final class StatusBarHostingController<Content: View>: UIHostingController<Content> {
    var statusBarStyle: UIStatusBarStyle = .default {
        didSet {
            if statusBarStyle != oldValue {
                setNeedsStatusBarAppearanceUpdate()
            }
        }
    }

    override var childForStatusBarStyle: UIViewController? { nil }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        statusBarStyle
    }
}

struct SunRootView: View {
    let store: SunStore
    var injectedPoses: PoseProviding? = nil
    var injectedInitialCameraAccess: CameraAccess? = nil
    var initialTab: SunTab = .sky
    var initialSkyCharts: Bool = false
    var initialMapExpanded: Bool = false
    var onStatusBarDarkBehind: ((Bool) -> Void)? = nil

    @State private var selectedTab: SunTab = .sky
    @State private var initializedTab = false
    @State private var showingSearch = false
    @State private var toastMessage: String?
    @State private var toastAction: (title: String, handler: () -> Void)?
    @State private var skyDarkBehind = true

    @Environment(\.colorScheme) private var colorScheme

    private var activeStatusBarDarkBehind: Bool {
        guard store.ready else { return colorScheme == .dark }
        switch selectedTab {
        case .sky:
            return skyDarkBehind
        case .map:
            let style = MapStyle.resolve(store.mapStyle)
            return style == .dark || style == .satellite
        case .ar:
            return true
        }
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            if !store.ready {
                Color(.systemBackground).ignoresSafeArea()
            } else {
                TabView(selection: $selectedTab) {
                    SkyView(
                        store: store,
                        onOpenSearch: { showingSearch = true },
                        onRequestLocation: { store.requestLocationAndLocate() },
                        onStatusBarDarkBehind: { skyDarkBehind = $0 },
                        scrollToChartsOnAppear: initialSkyCharts
                    )
                    .tabItem {
                        Label(SunStrings.localized("tab_sky"), systemImage: "sun.max.fill")
                    }
                    .tag(SunTab.sky)

                    MapView(
                        store: store,
                        onOpenSearch: { showingSearch = true },
                        onRequestLocation: { store.requestLocationAndLocate() },
                        initialExpanded: initialMapExpanded
                    )
                    .tabItem {
                        Label(SunStrings.localized("tab_map"), systemImage: "map.fill")
                    }
                    .tag(SunTab.map)

                    ArView(
                        store: store,
                        injectedPoses: injectedPoses,
                        injectedInitialAccess: injectedInitialCameraAccess
                    )
                    .tabItem {
                        Label(SunStrings.localized("tab_ar"), systemImage: "camera.viewfinder")
                    }
                    .tag(SunTab.ar)
                }
                .tint(SunPaletteColors.primary(for: colorScheme))
            }

            if let toastMessage {
                HStack(spacing: 12) {
                    Text(toastMessage)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.white)
                    if let action = toastAction {
                        Button(action.title) {
                            withAnimation {
                                self.toastMessage = nil
                                self.toastAction = nil
                            }
                            action.handler()
                        }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(SunPaletteColors.amber)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, toastAction == nil ? 10 : 4)
                .background(SunPaletteColors.ink.opacity(0.92), in: Capsule(style: .continuous))
                .shadow(radius: 6)
                .padding(.horizontal, 16)
                .padding(.bottom, 76)
                .transition(.opacity)
            }
        }
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
        .onAppear {
            if !initializedTab {
                selectedTab = initialTab
                initializedTab = true
            }
            onStatusBarDarkBehind?(activeStatusBarDarkBehind)
        }
        .onChange(of: activeStatusBarDarkBehind) { _, newValue in
            onStatusBarDarkBehind?(newValue)
        }
        .sheet(isPresented: $showingSearch) {
            LocationSearchSheetView(
                store: store,
                onRequestLocation: { store.requestLocationAndLocate() },
                onDismiss: { showingSearch = false }
            )
            .presentationDetents([.large])
        }
        .onChange(of: store.locating) { _, status in
            let toast: (message: String, action: (title: String, handler: () -> Void)?)? = switch status {
            case .permissionMissing:
                (
                    SunStrings.localized("place_location_permission_missing"),
                    (SunStrings.localized("ar_camera_open_settings"), { IosCamera.openAppSettings() })
                )
            case .disabled:
                (SunStrings.localized("app_location_disabled"), nil)
            case .unavailable:
                (SunStrings.localized("app_location_unavailable"), nil)
            case .idle, .locating:
                nil
            }
            guard let toast else { return }
            withAnimation {
                toastMessage = toast.message
                toastAction = toast.action
            }
            store.dismissLocatingStatus()
            let duration: Duration = toast.action == nil ? .seconds(3) : .seconds(5)
            Task { @MainActor in
                try? await Task.sleep(for: duration)
                if toastMessage == toast.message {
                    withAnimation {
                        toastMessage = nil
                        toastAction = nil
                    }
                }
            }
        }
    }
}
