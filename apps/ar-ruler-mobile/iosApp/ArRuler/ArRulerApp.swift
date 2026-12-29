import SwiftUI

@main
struct ArRulerApp: App {
    @State private var viewModel = RulerViewModel.fromLaunchArguments()
    private let uiTestDynamicType: DynamicTypeSize? = {
        #if DEBUG
        let args = CommandLine.arguments
        guard args.contains("--uitest"),
              let arg = args.first(where: { $0.hasPrefix("--uitest-dynamic-type=") }) else {
            return nil
        }
        switch arg.dropFirst("--uitest-dynamic-type=".count) {
        case "xxl": return .xxLarge
        case "ax1": return .accessibility1
        case "ax2": return .accessibility2
        case "ax3": return .accessibility3
        default: return nil
        }
        #else
        return nil
        #endif
    }()

    var body: some Scene {
        WindowGroup {
            Group {
                if let uiTestDynamicType {
                    RulerView(viewModel: viewModel)
                        .environment(\.dynamicTypeSize, uiTestDynamicType)
                } else {
                    RulerView(viewModel: viewModel)
                }
            }
            .preferredColorScheme(.dark)
        }
    }
}
