import SwiftUI
import UIKit

/// Preserves UIKit's native leading-edge interactive pop gesture on `NavigationStack` /
/// `UINavigationController` destinations that hide the system navigation bar or back button.
public struct EnableInteractivePopGestureModifier: ViewModifier {
    private let enabled: Bool

    public init(enabled: Bool = true) {
        self.enabled = enabled
    }

    public func body(content: Content) -> some View {
        content.background(
            InteractivePopGestureRepresentable(enabled: enabled)
                .frame(width: 0, height: 0)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        )
    }
}

private struct InteractivePopGestureRepresentable: UIViewControllerRepresentable {
    let enabled: Bool

    func makeUIViewController(context: Context) -> InteractivePopGestureViewController {
        let controller = InteractivePopGestureViewController()
        controller.isPopGestureEnabled = enabled
        return controller
    }

    func updateUIViewController(_ uiViewController: InteractivePopGestureViewController, context: Context) {
        uiViewController.isPopGestureEnabled = enabled
        uiViewController.applyPopGestureConfiguration()
    }
}

private final class InteractivePopGestureViewController: UIViewController {
    var isPopGestureEnabled: Bool = true

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        view.isUserInteractionEnabled = false
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        applyPopGestureConfiguration()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        applyPopGestureConfiguration()
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        applyPopGestureConfiguration()
    }

    func applyPopGestureConfiguration() {
        guard let navigationController else { return }
        guard let recognizer = navigationController.interactivePopGestureRecognizer else { return }
        recognizer.isEnabled = isPopGestureEnabled
        if isPopGestureEnabled {
            recognizer.delegate = nil
        }
    }
}

public extension View {
    /// Re-enables `UINavigationController.interactivePopGestureRecognizer` when hosted inside a
    /// `UINavigationController` (no-op when presented outside a navigation controller).
    func enableInteractivePopGesture(_ enabled: Bool = true) -> some View {
        modifier(EnableInteractivePopGestureModifier(enabled: enabled))
    }
}
