import PlainOssUI
import SunTrackerCore
import SwiftUI

@main
struct SunTrackerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = SunStore()

    var body: some Scene {
        WindowGroup {
            SunRootView(store: store)
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        store.onResume()
                    }
                }
        }
    }
}

struct SunRootView: View {
    let store: SunStore
    var injectedPoses: PoseProviding? = nil
    var injectedInitialCameraAccess: CameraAccess? = nil

    @State private var selectedTab: SunTab = .sky
    @State private var showingSearch = false
    @State private var toastMessage: String?

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        ZStack(alignment: .bottom) {
            if !store.ready {
                Color(.systemBackground).ignoresSafeArea()
            } else {
                TabView(selection: $selectedTab) {
                    SkyView(
                        store: store,
                        onOpenSearch: { showingSearch = true },
                        onRequestLocation: { store.requestLocationAndLocate() }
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
                Text(toastMessage)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(SunPaletteColors.ink.opacity(0.92), in: Capsule(style: .continuous))
                    .shadow(radius: 6)
                    .padding(.bottom, 76)
                    .transition(.opacity)
            }
        }
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
        .sheet(isPresented: $showingSearch) {
            LocationSearchSheetView(
                store: store,
                onRequestLocation: { store.requestLocationAndLocate() },
                onDismiss: { showingSearch = false }
            )
            .presentationDetents([.large])
        }
        .onChange(of: store.locating) { _, status in
            let message: String? = switch status {
            case .disabled: SunStrings.localized("app_location_disabled")
            case .unavailable: SunStrings.localized("app_location_unavailable")
            case .idle, .locating, .permissionMissing: nil
            }
            guard let message else { return }
            withAnimation { toastMessage = message }
            store.dismissLocatingStatus()
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(3))
                if toastMessage == message {
                    withAnimation { toastMessage = nil }
                }
            }
        }
    }
}
