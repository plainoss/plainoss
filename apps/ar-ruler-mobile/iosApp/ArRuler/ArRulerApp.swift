import SwiftUI

@main
struct ArRulerApp: App {
    @State private var viewModel = RulerViewModel()

    var body: some Scene {
        WindowGroup {
            RulerView(viewModel: viewModel)
                .preferredColorScheme(.dark)
        }
    }
}
