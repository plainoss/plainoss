import SpeedometerUi
import UIKit

/// The iOS host for the shared Compose Multiplatform app in the `SpeedometerUi` framework,
/// which the `ui` Gradle module builds. All screens and platform code live in Kotlin.
@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        configurationForConnecting connectingSceneSession: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        let configuration = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
        configuration.delegateClass = SceneDelegate.self
        return configuration
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: windowScene)
        let host = HostViewController()
        let content = MainViewControllerKt.MainViewController { [weak host] hud in
            host?.hudMode = hud.boolValue
        }
        host.setContent(content)
        window.rootViewController = host
        window.makeKeyAndVisible()
        self.window = window
    }
}

/// Root controller around the Compose view so iOS applies dark UI style, light status bar icons,
/// and HUD immersive mode (hidden status bar and auto-hidden home indicator).
private final class HostViewController: UIViewController {
    private var content: UIViewController?

    var hudMode = false {
        didSet {
            guard hudMode != oldValue else { return }
            setNeedsStatusBarAppearanceUpdate()
            setNeedsUpdateOfHomeIndicatorAutoHidden()
        }
    }

    func setContent(_ controller: UIViewController) {
        content = controller
        if isViewLoaded {
            embed(controller)
        }
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        overrideUserInterfaceStyle = .dark
        if let content {
            embed(content)
        }
    }

    private func embed(_ child: UIViewController) {
        addChild(child)
        child.view.frame = view.bounds
        child.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(child.view)
        child.didMove(toParent: self)
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    override var prefersStatusBarHidden: Bool { hudMode }

    override var preferredStatusBarUpdateAnimation: UIStatusBarAnimation { .fade }

    override var prefersHomeIndicatorAutoHidden: Bool { hudMode }
}
