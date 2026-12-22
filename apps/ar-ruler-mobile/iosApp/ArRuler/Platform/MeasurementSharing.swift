import UIKit
import ArRulerCore

@MainActor
public enum MeasurementSharing {
    public static func copyText(_ text: String) {
        UIPasteboard.general.string = text
    }

    public static func shareItems(_ items: [Any]) {
        guard !items.isEmpty else { return }
        guard let scene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first(where: { $0.activationState == .foregroundActive }),
              let root = scene.keyWindow?.rootViewController else {
            return
        }
        var presenter = root
        while let presented = presenter.presentedViewController {
            presenter = presented
        }
        let activity = UIActivityViewController(activityItems: items, applicationActivities: nil)
        if let popover = activity.popoverPresentationController {
            popover.sourceView = presenter.view
            popover.sourceRect = CGRect(
                x: presenter.view.bounds.midX,
                y: presenter.view.bounds.midY,
                width: 1,
                height: 1
            )
            popover.permittedArrowDirections = []
        }
        presenter.present(activity, animated: true)
    }

    public static func shareText(_ text: String) {
        shareItems([text])
    }

    public static func sharePhoto(image: UIImage, caption: String) {
        shareItems([image, caption])
    }
}
