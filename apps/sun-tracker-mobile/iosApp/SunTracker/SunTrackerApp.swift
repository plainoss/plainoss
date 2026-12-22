import PlainOssUI
import SunTrackerCore
import SwiftUI
import UIKit

@main
struct SunTrackerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = SunStore()
    @State private var darkBehindStatusBar = true

    var body: some Scene {
        WindowGroup {
            StatusBarHostedRoot(statusBarStyle: darkBehindStatusBar ? .lightContent : .darkContent) {
                SunRootView(store: store) { darkBehind in
                    darkBehindStatusBar = darkBehind
                }
            }
            .ignoresSafeArea()
            .onChange(of: scenePhase) { _, phase in
                if phase == .active {
                    store.onResume()
                }
            }
        }
    }
}

private final class StatusBarHostingController<Content: View>: UIHostingController<Content> {
    var statusBarStyle: UIStatusBarStyle = .default {
        didSet {
            if statusBarStyle != oldValue {
                setNeedsStatusBarAppearanceUpdate()
            }
        }
    }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        statusBarStyle
    }
}

private struct StatusBarHostedRoot<Content: View>: UIViewControllerRepresentable {
    let statusBarStyle: UIStatusBarStyle
    let content: () -> Content

    func makeUIViewController(context: Context) -> StatusBarHostingController<Content> {
        let controller = StatusBarHostingController(rootView: content())
        controller.statusBarStyle = statusBarStyle
        return controller
    }

    func updateUIViewController(_ uiViewController: StatusBarHostingController<Content>, context: Context) {
        uiViewController.rootView = content()
        uiViewController.statusBarStyle = statusBarStyle
    }
}

struct SunRootView: View {
    let store: SunStore
    var injectedPoses: PoseProviding? = nil
    var injectedInitialCameraAccess: CameraAccess? = nil
    var onStatusBarDarkBehind: ((Bool) -> Void)? = nil

    @State private var selectedTab: SunTab = .sky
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
                        onStatusBarDarkBehind: { skyDarkBehind = $0 }
                    )
                    .tabItem {
                        Label(SunStrings.localized("tab_sky"), systemImage: "sun.max.fill")
                    }
                    .tag(SunTab.sky)

                    MapView(
                        store: store,
                        onOpenSearch: { showingSearch = true },
                        onRequestLocation: { store.requestLocationAndLocate() }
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
