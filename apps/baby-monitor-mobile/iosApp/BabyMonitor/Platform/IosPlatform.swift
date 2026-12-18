import BabyMonitorShared
import Foundation

/**
 * Ties every iOS platform service into `:shared`'s [Platform] protocol.
 * Native SwiftUI reads `media`, `notifier`, `permissions`, and `session` directly as needed.
 */
final class IosPlatform: NSObject, Platform {
    let storage: KeyValueStore = UserDefaultsStore()
    let secure: KeyValueStore = KeychainStore()
    let keys: DeviceKeyStore = KeychainDeviceKeyStore()
    let haptics = Haptics()

    lazy var device: DevicePlatform = IosDevicePlatform { [haptics] array in
        haptics.vibrate((0..<array.size).map { array.get(index: $0) })
    }

    let permissionsPlugin = IosPermissions()
    var permissions: Permissions { permissionsPlugin }

    lazy var soundPlugin = SoundPlayer(haptics: haptics)
    var sound: SoundPlatform { soundPlugin }

    let notifierPlugin = LocalNotifier()
    var notifier: Notifier { notifierPlugin }

    let sessionPlugin = IosSessionHost()
    var session: SessionHost { sessionPlugin }

    let mediaPlugin = WebRtcMedia()
    var media: MediaPlatform { mediaPlugin }

    let classifier: SoundClassifier = YamnetClassifier()
}
