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
        let localNotifier = LocalNotifier()
        lifecycle = AppLifecycle(media: webrtc, session: sessionHost, notifier: localNotifier)
        media = webrtc
        sound = SoundPlayer(haptics: haptics)
        device = IosDevicePlatform(vibrator: { pattern in
            haptics.vibrate((0..<pattern.size).map { pattern.get(index: $0) })
        })
        storage = UserDefaultsStore()
        secure = KeychainStore()
        keys = KeychainDeviceKeyStore()
        session = sessionHost
        notifier = localNotifier
        permissions = IosPermissions()
        classifier = YamnetClassifier()
        super.init()
    }
}

/** Foreground/background transitions the platform layer cares about (the camera, parent keep-alive, and alert gating). */
final class AppLifecycle {
    private let media: WebRtcMedia
    private let session: IosSessionHost
    private let notifier: LocalNotifier
    private(set) var inBackground = false

    init(media: WebRtcMedia, session: IosSessionHost, notifier: LocalNotifier) {
        self.media = media
        self.session = session
        self.notifier = notifier
    }

    func setBackground(_ background: Bool) {
        notifier.setAppVisible(!background)
        guard background != inBackground else { return }
        inBackground = background
        media.setInBackground(background)
        session.setInBackground(background)
    }
}
