import PlainOssUI
import SunTrackerShared
import SwiftUI
import UIKit

enum SunTab: Hashable {
    case sky
    case map
    case ar
}

@main
struct SunTrackerApp: App {
    private static let isRunningTests = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil

    init() {
        SunStrings.populateFormatLabels()
    }

    var body: some Scene {
        WindowGroup {
            if Self.isRunningTests {
                SunThemeColors.ink.ignoresSafeArea()
            } else {
                SunTrackerLiveScene()
            }
        }
    }
}

private struct SunTrackerLiveScene: View {
    @State private var holder = ControllerHolder()

    var body: some View {
        SunAppRootContainer(holder: holder)
            .tint(SunThemeColors.amberDeep)
    }
}

@MainActor
private final class ControllerHolder: ObservableObject {
    let placeService: PlaceService
    let controller: SunController
    let observer: StoreObserver<SunUiState>

    init() {
        let placeService = PlaceService()
        let controller = IosSun.shared.createController(bridge: placeService)
        self.placeService = placeService
        self.controller = controller
        self.observer = StoreObserver(
            initialState: controller.state.value,
            states: controller.state,
            effects: controller.effects,
            onEffect: { effect in
                if effect is SunUiEffectRequestLocationPermission {
                    placeService.requestPermissionAndLocate(controller: controller)
                }
            }
        )
    }

    deinit {
        controller.close()
    }
}

private struct SunAppRootContainer: View {
    @ObservedObject var holder: ControllerHolder
    @State private var selectedTab: SunTab = .sky
    @State private var searchOpen = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    var body: some View {
        let ui = holder.observer.state

        SunRootView(
            ui: ui,
            controller: holder.controller,
            selectedTab: $selectedTab,
            onOpenSearch: { searchOpen = true },
            onRequestLocation: { holder.placeService.requestPermissionAndLocate(controller: holder.controller) },
            onOpenSettings: openAppSettings
        )
        .sheet(isPresented: $searchOpen) {
            LocationSearchSheet(
                ui: ui,
                controller: holder.controller,
                placeService: holder.placeService,
                onRequestLocation: { holder.placeService.requestPermissionAndLocate(controller: holder.controller) },
                onOpenSettings: openAppSettings
            )
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase == .active {
                holder.placeService.refreshAuthorization()
                holder.controller.dispatch(action: SunUiActionResume())
            }
        }
    }

    private func openAppSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) {
            openURL(url)
        }
    }
}

/// Root tabbed experience using native iOS 26 Liquid Glass `TabView` and adaptive iPad sidebar/tab chrome.
struct SunRootView: View {
    let ui: SunUiState
    let controller: SunController
    @Binding var selectedTab: SunTab
    let onOpenSearch: () -> Void
    let onRequestLocation: () -> Void
    let onOpenSettings: () -> Void

    var poseOverride: CameraPose? = nil
    var cameraAccessOverride: ArCameraAccess? = nil

    var body: some View {
        ZStack(alignment: .bottom) {
            tabContent
            locationStatusOverlay
        }
        .keepScreenOn(selectedTab == .ar)
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
    }

    @ViewBuilder
    private var tabContent: some View {
        if #available(iOS 26.0, *) {
            modernTabView
                .tabBarMinimizeBehavior(.onScrollDown)
                .tabViewStyle(.sidebarAdaptable)
        } else if #available(iOS 18.0, *) {
            modernTabView
                .tabViewStyle(.sidebarAdaptable)
        } else {
            legacyTabView
        }
    }

    @available(iOS 18.0, *)
    private var modernTabView: some View {
        TabView(selection: $selectedTab) {
            Tab(SunStrings.localized("tab_sky"), systemImage: "sun.max.fill", value: .sky) {
                SkyTabView(
                    ui: ui,
                    controller: controller,
                    onOpenSearch: onOpenSearch,
                    onRequestLocation: onRequestLocation
                )
            }

            Tab(SunStrings.localized("tab_map"), systemImage: "map.fill", value: .map) {
                MapTabView(
                    ui: ui,
                    controller: controller,
                    onOpenSearch: onOpenSearch,
                    onRequestLocation: onRequestLocation
                )
            }

            Tab(SunStrings.localized("tab_ar"), systemImage: "camera.viewfinder", value: .ar) {
                ArTabView(
                    ui: ui,
                    controller: controller,
                    onOpenSearch: onOpenSearch,
                    poseOverride: poseOverride,
                    cameraAccessOverride: cameraAccessOverride
                )
            }
        }
    }

    private var legacyTabView: some View {
        TabView(selection: $selectedTab) {
            SkyTabView(
                ui: ui,
                controller: controller,
                onOpenSearch: onOpenSearch,
                onRequestLocation: onRequestLocation
            )
            .tabItem { Label(SunStrings.localized("tab_sky"), systemImage: "sun.max.fill") }
            .tag(SunTab.sky)

            MapTabView(
                ui: ui,
                controller: controller,
                onOpenSearch: onOpenSearch,
                onRequestLocation: onRequestLocation
            )
            .tabItem { Label(SunStrings.localized("tab_map"), systemImage: "map.fill") }
            .tag(SunTab.map)

            ArTabView(
                ui: ui,
                controller: controller,
                onOpenSearch: onOpenSearch,
                poseOverride: poseOverride,
                cameraAccessOverride: cameraAccessOverride
            )
            .tabItem { Label(SunStrings.localized("tab_ar"), systemImage: "camera.viewfinder") }
            .tag(SunTab.ar)
        }
    }

    @ViewBuilder
    private var locationStatusOverlay: some View {
        if let banner = statusBanner(for: ui.locating) {
            HStack(spacing: 10) {
                Image(systemName: banner.icon)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(SunThemeColors.amber)

                Text(banner.text)
                    .font(.caption.weight(.medium))
                    .lineLimit(2)

                Spacer(minLength: 4)

                if banner.showSettings {
                    Button(SunStrings.localized("ar_camera_open_settings"), action: onOpenSettings)
                        .font(.caption.weight(.bold))
                        .foregroundStyle(SunThemeColors.amberDeep)
                }

                Button {
                    controller.dispatch(action: SunUiActionDismissLocatingStatus())
                } label: {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.bold))
                        .frame(width: 24, height: 24)
                }
                .accessibilityLabel(SunStrings.localized("app_cancel"))
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .plainGlassSurface(cornerRadius: 18, interactive: true)
            .padding(.horizontal, 16)
            .padding(.bottom, 74)
            .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }

    private func statusBanner(for status: LocatingStatus) -> (icon: String, text: String, showSettings: Bool)? {
        switch status {
        case .permissionMissing:
            return ("location.slash", SunStrings.localized("place_location_permission_missing"), true)
        case .disabled:
            return ("location.slash", SunStrings.localized("app_location_disabled"), true)
        case .unavailable:
            return ("location.slash", SunStrings.localized("app_location_unavailable"), false)
        default:
            return nil
        }
    }
}
