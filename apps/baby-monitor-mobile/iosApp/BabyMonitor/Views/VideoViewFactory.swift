import BabyMonitorKit
import LiveKitWebRTC
import UIKit

/** The native views the shared Compose UI embeds. */
final class VideoViewFactory: NSObject, IosViewFactory {
    func makeVideoView(handle: Any?) -> UIView {
        let view = TrackVideoView()
        view.setHandle(handle)
        return view
    }

    func updateVideoView(view: UIView, handle: Any?) {
        (view as? TrackVideoView)?.setHandle(handle)
    }

    func makeScannerView(onCode: @escaping (String) -> Void) -> UIView {
        QrScannerView(onCode: onCode)
    }

    func disposeScannerView(view: UIView) {
        (view as? QrScannerView)?.dispose()
    }
}

/**
 * Renders a video handle: the remote nursery video (an RTCVideoTrack) or the local camera preview. Aspect fit, so
 * the whole cot stays visible; black bars blend into the dark UI. Pinch to zoom, drag to look around while zoomed,
 * double-tap to zoom in or back out. The local camera runs only while the view is on screen.
 */
final class TrackVideoView: UIView, UIGestureRecognizerDelegate {
    private let renderer = LKRTCMTLVideoView(frame: .zero)
    private var track: LKRTCVideoTrack?
    private var preview: CameraPreviewHandle?
    private var previewActive = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        renderer.videoContentMode = .scaleAspectFit
        backgroundColor = .black
        clipsToBounds = true
        addSubview(renderer)
        addGestureRecognizer(UIPinchGestureRecognizer(target: self, action: #selector(onPinch(_:))))
        let pan = UIPanGestureRecognizer(target: self, action: #selector(onPan(_:)))
        pan.maximumNumberOfTouches = 2
        pan.delegate = self
        addGestureRecognizer(pan)
        let doubleTap = UITapGestureRecognizer(target: self, action: #selector(onDoubleTap(_:)))
        doubleTap.numberOfTapsRequired = 2
        addGestureRecognizer(doubleTap)
    }

    // The renderer is transformed for zoom, so size it through bounds and centre rather than its frame.
    override func layoutSubviews() {
        super.layoutSubviews()
        renderer.bounds = CGRect(origin: .zero, size: bounds.size)
        renderer.center = CGPoint(x: bounds.midX, y: bounds.midY)
        apply()
    }

    /** Dragging only pans while zoomed in; otherwise the screen around the video scrolls as usual. */
    override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer is UIPanGestureRecognizer { return zoom > 1 }
        return true
    }

    // MARK: zoom

    private static let maxZoom: CGFloat = 5
    private var zoom: CGFloat = 1
    private var offset = CGPoint.zero

    @objc private func onPinch(_ g: UIPinchGestureRecognizer) {
        let focus = g.location(in: self)
        setZoom(zoom * g.scale, around: focus)
        g.scale = 1
    }

    @objc private func onPan(_ g: UIPanGestureRecognizer) {
        guard zoom > 1 else { return }
        let t = g.translation(in: self)
        offset.x += t.x
        offset.y += t.y
        g.setTranslation(.zero, in: self)
        apply()
    }

    @objc private func onDoubleTap(_ g: UITapGestureRecognizer) {
        let target: CGFloat = zoom > 1 ? 1 : 2.5
        UIView.animate(withDuration: 0.2) { self.setZoom(target, around: g.location(in: self)) }
    }

    /** Zooms around [focus], keeping that point under the fingers. */
    private func setZoom(_ target: CGFloat, around focus: CGPoint) {
        let z = min(max(target, 1), Self.maxZoom)
        let factor = z / zoom
        let center = CGPoint(x: bounds.midX, y: bounds.midY)
        offset.x = (offset.x - (focus.x - center.x)) * factor + (focus.x - center.x)
        offset.y = (offset.y - (focus.y - center.y)) * factor + (focus.y - center.y)
        zoom = z
        apply()
    }

    /** Clamps the pan so the picture never slides off-screen, then transforms the renderer. */
    private func apply() {
        if zoom <= 1 { offset = .zero }
        let maxX = bounds.width * (zoom - 1) / 2
        let maxY = bounds.height * (zoom - 1) / 2
        offset.x = min(max(offset.x, -maxX), maxX)
        offset.y = min(max(offset.y, -maxY), maxY)
        renderer.transform = CGAffineTransform(translationX: offset.x, y: offset.y).scaledBy(x: zoom, y: zoom)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    func setHandle(_ handle: Any?) {
        let newPreview = handle as? CameraPreviewHandle
        let newTrack = (handle as? LKRTCVideoTrack) ?? newPreview?.track
        if newTrack === track { return }
        track?.remove(renderer)
        setPreviewActive(false)
        track = newTrack
        preview = newPreview
        track?.add(renderer)
        if window != nil { setPreviewActive(true) }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        setPreviewActive(window != nil)
    }

    private func setPreviewActive(_ active: Bool) {
        guard let preview, active != previewActive else { return }
        previewActive = active
        if active { preview.camera.acquire() } else { preview.camera.release() }
    }

    deinit {
        track?.remove(renderer)
        if previewActive { preview?.camera.release() }
    }
}
