import BabyMonitorKit
import Foundation

/** Everything the shared engines need from the phone, for iOS. Create on the main thread. */
final class IosPlatform: NSObject, Platform {
    let haptics: Haptics
    let webrtc: WebRtcMedia
    let sessionHost: IosSessionHost
    let lifecycle: AppLifecycle

    let media: MediaPlatform
    let sound: SoundPlatform
    let device: DevicePlatform
    let storage: KeyValueStore
    let secure: KeyValueStore
    let keys: DeviceKeyStore
    let session: SessionHost
    let notifier: Notifier
    let permissions: Permissions
    /** YAMNet, the nursery's cry detection; the model loads when a nursery session starts. */
    let classifier: SoundClassifier

    override init() {
        let haptics = Haptics()
        self.haptics = haptics
        webrtc = WebRtcMedia()
        sessionHost = IosSessionHost()
        lifecycle = AppLifecycle(media: webrtc, session: sessionHost)
        media = webrtc
        sound = SoundPlayer(haptics: haptics)
        device = IosDevicePlatform(vibrator: { pattern in
            haptics.vibrate((0..<pattern.size).map { pattern.get(index: $0) })
        })
        storage = UserDefaultsStore()
        secure = KeychainStore()
        keys = KeychainDeviceKeyStore()
        session = sessionHost
        notifier = LocalNotifier()
        permissions = IosPermissions()
        classifier = YamnetClassifier()
        super.init()
    }
}

/** Foreground/background transitions the platform layer cares about (the camera and the parent keep-alive). */
final class AppLifecycle {
    private let media: WebRtcMedia
    private let session: IosSessionHost
    private(set) var inBackground = false

    init(media: WebRtcMedia, session: IosSessionHost) {
        self.media = media
        self.session = session
    }

    func setBackground(_ background: Bool) {
        guard background != inBackground else { return }
        inBackground = background
        media.setInBackground(background)
        session.setInBackground(background)
    }
}
