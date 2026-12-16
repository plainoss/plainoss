import LiveKitWebRTC
import SwiftUI
import UIKit

/**
 * SwiftUI wrapper for a live WebRTC `LKRTCVideoTrack` with pinch-to-zoom, pan, and double-tap reset.
 * Pan offsets are strictly clamped to the aspect-fitted video texture dimensions inside the viewport
 * so zooming never pans off into black letterbox/pillarbox bars.
 */
struct TrackVideoView: UIViewRepresentable {
    let handle: Any?
    var allowsZoom: Bool = true
    var fillMode: UIView.ContentMode = .scaleAspectFit

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> ZoomableVideoContainer {
        let view = ZoomableVideoContainer()
        view.coordinator = context.coordinator
        view.allowsZoom = allowsZoom
        view.videoView.videoContentMode = fillMode
        view.videoView.delegate = context.coordinator
        context.coordinator.container = view
        return view
    }

    func updateUIView(_ uiView: ZoomableVideoContainer, context: Context) {
        uiView.allowsZoom = allowsZoom
        if uiView.videoView.videoContentMode != fillMode {
            uiView.videoView.videoContentMode = fillMode
            uiView.resetZoom()
        }
        let nextTrack = handle as? LKRTCVideoTrack
        context.coordinator.bind(track: nextTrack, to: uiView.videoView)
    }

    static func dismantleUIView(_ uiView: ZoomableVideoContainer, coordinator: Coordinator) {
        coordinator.bind(track: nil, to: uiView.videoView)
    }

    final class Coordinator: NSObject, LKRTCVideoViewDelegate {
        weak var container: ZoomableVideoContainer?
        private weak var boundTrack: LKRTCVideoTrack?
        private weak var boundRenderer: LKRTCVideoRenderer?

        func bind(track: LKRTCVideoTrack?, to view: LKRTCMTLVideoView) {
            guard boundTrack !== track else { return }
            if let old = boundTrack, let r = boundRenderer {
                old.remove(r)
            }
            boundTrack = track
            boundRenderer = track == nil ? nil : view
            if let track {
                track.add(view)
            } else {
                container?.updateVideoSize(.zero)
            }
        }

        func videoView(_ videoView: LKRTCVideoRenderer, didChangeVideoSize size: CGSize) {
            DispatchQueue.main.async { [weak self] in
                self?.container?.updateVideoSize(size)
            }
        }
    }
}

final class ZoomableVideoContainer: UIView, UIGestureRecognizerDelegate {
    let videoView = LKRTCMTLVideoView(frame: .zero)
    weak var coordinator: TrackVideoView.Coordinator?

    var allowsZoom = true {
        didSet {
            if !allowsZoom { resetZoom() }
            pinch.isEnabled = allowsZoom
            pan.isEnabled = allowsZoom
            doubleTap.isEnabled = allowsZoom
        }
    }

    private var videoSize: CGSize = .zero
    private var zoom: CGFloat = 1
    private var startZoom: CGFloat = 1
    private var offset: CGPoint = .zero
    private var startOffset: CGPoint = .zero

    private lazy var pinch = UIPinchGestureRecognizer(target: self, action: #selector(onPinch(_:)))
    private lazy var pan = UIPanGestureRecognizer(target: self, action: #selector(onPan(_:)))
    private lazy var doubleTap: UITapGestureRecognizer = {
        let g = UITapGestureRecognizer(target: self, action: #selector(onDoubleTap))
        g.numberOfTapsRequired = 2
        return g
    }()

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        clipsToBounds = true
        videoView.frame = bounds
        videoView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(videoView)

        pinch.delegate = self
        pan.delegate = self
        addGestureRecognizer(pinch)
        addGestureRecognizer(pan)
        addGestureRecognizer(doubleTap)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        applyTransform()
    }

    func updateVideoSize(_ size: CGSize) {
        videoSize = size
        applyTransform()
    }

    func resetZoom() {
        zoom = 1
        offset = .zero
        applyTransform()
    }

    @objc private func onPinch(_ g: UIPinchGestureRecognizer) {
        switch g.state {
        case .began:
            startZoom = zoom
        case .changed:
            zoom = min(max(startZoom * g.scale, 1), 4)
            applyTransform()
        case .ended, .cancelled:
            if zoom < 1.05 { resetZoom() }
        default:
            break
        }
    }

    @objc private func onPan(_ g: UIPanGestureRecognizer) {
        guard zoom > 1.01 else { return }
        switch g.state {
        case .began:
            startOffset = offset
        case .changed:
            let delta = g.translation(in: self)
            offset = CGPoint(x: startOffset.x + delta.x, y: startOffset.y + delta.y)
            applyTransform()
        default:
            break
        }
    }

    @objc private func onDoubleTap() {
        UIView.animate(withDuration: 0.25) { self.resetZoom() }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }

    private func applyTransform() {
        let fitted = aspectFittedSize()
        let scaledW = fitted.width * zoom
        let scaledH = fitted.height * zoom
        let maxX = max(0, (scaledW - bounds.width) / 2)
        let maxY = max(0, (scaledH - bounds.height) / 2)
        offset.x = min(max(offset.x, -maxX), maxX)
        offset.y = min(max(offset.y, -maxY), maxY)
        videoView.transform = CGAffineTransform(translationX: offset.x, y: offset.y).scaledBy(x: zoom, y: zoom)
    }

    private func aspectFittedSize() -> CGSize {
        guard bounds.width > 0, bounds.height > 0 else { return .zero }
        guard videoSize.width > 0, videoSize.height > 0 else { return bounds.size }
        if videoView.videoContentMode == .scaleAspectFill {
            let scale = max(bounds.width / videoSize.width, bounds.height / videoSize.height)
            return CGSize(width: videoSize.width * scale, height: videoSize.height * scale)
        }
        let scale = min(bounds.width / videoSize.width, bounds.height / videoSize.height)
        return CGSize(width: videoSize.width * scale, height: videoSize.height * scale)
    }
}
