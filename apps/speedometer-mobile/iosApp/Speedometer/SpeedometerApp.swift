import SwiftUI

@main
struct SpeedometerApp: App {
    @State private var store = SpeedStore.forLaunchArguments()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            LiveView(store: store)
                .environment(\.speedPalette, store.prefs.trueBlack ? .trueBlack : .darkGrey)
                .onChange(of: scenePhase, initial: true) { _, newPhase in
                    switch newPhase {
                    case .active:
                        store.onForeground()
                    case .background:
                        store.onBackground()
                    default:
                        break
                    }
                }
        }
    }
}
