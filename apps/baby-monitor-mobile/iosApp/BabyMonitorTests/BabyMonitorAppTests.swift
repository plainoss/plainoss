import BabyMonitorCore
import CryptoKit
import XCTest
@testable import BabyMonitor

@MainActor
final class BabyMonitorAppTests: XCTestCase {
    func testApnsTokenHexFormatting() {
        let raw = Data([0x0A, 0xBC, 0x00, 0xFF, 0x12, 0x34])
        XCTAssertEqual(PushNotificationManager.hexToken(from: raw), "0abc00ff1234")
    }

    func testDeviceKeyStoreProducesValidP1363Signature() throws {
        let store = DeviceKeyStore()
        let pubData = try XCTUnwrap(Base64Url.decode(store.publicKey))
        XCTAssertEqual(pubData.count, 65)
        let msg = "bm-test-v1|hello"
        let sigB64 = try store.sign(msg)
        let sigData = try XCTUnwrap(Base64Url.decode(sigB64))
        XCTAssertEqual(sigData.count, 64)
        let pub = try P256.Signing.PublicKey(x963Representation: pubData)
        let sig = try P256.Signing.ECDSASignature(rawRepresentation: sigData)
        XCTAssertTrue(pub.isValidSignature(sig, for: Data(msg.utf8)))
    }

    func testYamnetLoadsCanonicalModelAndClassifiesSilence() throws {
        let classifier = YamnetClassifier(bundle: .main)
        try classifier.load()
        XCTAssertTrue(classifier.isLoaded)
        let silence = [Float](repeating: 0, count: YamnetClassifier.windowSize)
        let scores = try XCTUnwrap(classifier.classify(silence))
        XCTAssertEqual(scores.scores.count, SoundCategories.classes)
        XCTAssertEqual(scores.heard, .quiet)
        classifier.close()
    }

    func testAppModelPairingAndAlertLifecycle() {
        let model = AppModel(preview: true)
        XCTAssertNil(model.role)
        let invite = PairingInvite.create(roomId: Base64Url.encode(Data(repeating: 0xAB, count: 16)))
        XCTAssertTrue(model.applyPairingPayload(invite.payload))
        XCTAssertEqual(model.activeRoomId, invite.roomId)
        model.startListening()
        XCTAssertTrue(model.isListening)
        model.triggerTestAlert()
        XCTAssertEqual(model.sessionState, .alert)
        model.snoozeAlerts(minutes: 5)
        XCTAssertEqual(model.sessionState, .quiet)
        XCTAssertTrue(model.isSnoozed)
        model.handleSignalEvent(SignalEvent(type: "alert", rawText: #"{"t":"alert"}"#))
        XCTAssertEqual(model.sessionState, .quiet, "Snoozed parent must suppress incoming alerts")
        model.cancelSnooze()
        XCTAssertFalse(model.isSnoozed)
        model.triggerTestAlert()
        XCTAssertEqual(model.sessionState, .alert)
        model.acknowledgeAlert()
        XCTAssertEqual(model.sessionState, .quiet)
    }

    func testParentMediaControlsGatedUntilMonitoringStarts() {
        let model = AppModel(preview: true)
        model.role = .parent
        model.isMonitoring = false
        model.setVideo(enabled: true)
        model.setTalking(enabled: true)
        XCTAssertFalse(model.isVideoActive)
        XCTAssertFalse(model.isTalking)

        model.isMonitoring = true
        model.setVideo(enabled: true)
        model.setTalking(enabled: true)
        XCTAssertTrue(model.isVideoActive)
        XCTAssertTrue(model.isTalking)
        model.setTalking(enabled: false)
        XCTAssertFalse(model.isTalking)
    }

    func testLegacyAppSettingsDefaultsNightModeToAuto() throws {
        let json = #"{"alertMode":"CRYING","gentleChime":false,"linkAlarmEnabled":true,"lowBatteryAlert":true,"hearEverything":false,"nightLightOn":false,"dimNurseryScreen":true}"#
        let decoded = try JSONDecoder().decode(AppSettings.self, from: Data(json.utf8))
        XCTAssertEqual(decoded.nightMode, .auto)
    }

    func testL10nResolvesAllAppKeys() {
        let keys = [
            "app_name", "mode_baby", "mode_parent", "mode_back",
            "cancel", "back", "settings", "done",
            "am_crying", "am_baby", "am_sound",
            "alert_me_for", "alert_test", "alert_going", "alert_snooze", "alert_body",
            "nursery_listening", "nursery_connecting", "nursery_no_parent", "nursery_hold_to_stop",
            "picker_add", "baby_default", "night_colours",
            "hears_quiet", "hears_crying", "hears_baby", "hears_talking",
            "hears_music", "hears_breathing", "hears_coughing", "hears_noise",
        ]
        for key in keys {
            let value = L10n.tr(key)
            XCTAssertFalse(value.isEmpty, "Empty value for \(key)")
            XCTAssertNotEqual(value, key, "Missing localization for \(key)")
        }
    }
}
