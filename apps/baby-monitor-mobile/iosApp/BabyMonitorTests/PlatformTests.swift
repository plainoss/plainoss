import AVFoundation
import BabyMonitorShared
import LiveKitWebRTC
import Security
import XCTest
@testable import BabyMonitor

/** Platform-layer tests; they run inside the app on a simulator (`scripts/build-ios.sh --test "iPhone 17"`). */
final class PlatformTests: XCTestCase {
    override func tearDown() {
        let drained = expectation(description: "audio queue drained")
        AudioSessionManager.queue.async { drained.fulfill() }
        wait(for: [drained], timeout: 10)
        super.tearDown()
    }

    // MARK: keys and storage

    private func requireKeychainEntitlement() throws {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "app.plainoss.babymonitor.tests.probe",
            kSecAttrAccount as String: "probe",
        ]
        let status = SecItemCopyMatching(query as CFDictionary, nil)
        if status == errSecMissingEntitlement {
            throw XCTSkip("Simulator test build with CODE_SIGNING_ALLOWED=NO lacks Keychain entitlement (-34018)")
        }
    }

    func testDeviceKeySignaturesVerifyWithThePublishedKey() throws {
        try requireKeychainEntitlement()
        let store = KeychainDeviceKeyStore(tag: "app.plainoss.babymonitor.tests.devicekey")
        store.delete()
        defer { store.delete() }

        let key = store.getOrCreate()
        let raw = try XCTUnwrap(IosKeys.shared.fromB64u(text: key.publicKey) as Data?)
        XCTAssertEqual(raw.count, 65)
        XCTAssertEqual(raw.first, 0x04)
        XCTAssertFalse(key.publicKey.contains("="), "base64url without padding")

        let message = "bm-ws-v1|room|device|1764660000000|nonce"
        let signature = key.sign(message: message)
        let p1363 = try XCTUnwrap(IosKeys.shared.fromB64u(text: signature) as Data?)
        XCTAssertEqual(p1363.count, 64, "IEEE P1363 r‖s")

        let publicKey = try XCTUnwrap(SecKeyCreateWithData(raw as CFData, [
            kSecAttrKeyType: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeyClass: kSecAttrKeyClassPublic,
        ] as CFDictionary, nil))
        var error: Unmanaged<CFError>?
        XCTAssertTrue(SecKeyVerifySignature(publicKey, .ecdsaSignatureMessageX962SHA256, Data(message.utf8) as CFData,
                                            Self.der(fromP1363: p1363) as CFData, &error), "\(String(describing: error))")
        XCTAssertFalse(SecKeyVerifySignature(publicKey, .ecdsaSignatureMessageX962SHA256, Data("other".utf8) as CFData,
                                             Self.der(fromP1363: p1363) as CFData, nil))

        // The key survives a new store instance (it lives in the Keychain), and delete() replaces it.
        let again = KeychainDeviceKeyStore(tag: "app.plainoss.babymonitor.tests.devicekey").getOrCreate()
        XCTAssertEqual(again.publicKey, key.publicKey)
        store.delete()
        XCTAssertNotEqual(KeychainDeviceKeyStore(tag: "app.plainoss.babymonitor.tests.devicekey").getOrCreate().publicKey, key.publicKey)
    }

    func testKeyValueStores() throws {
        try requireKeychainEntitlement()
        let defaults = UserDefaults(suiteName: "app.plainoss.babymonitor.tests")!
        defaults.removePersistentDomain(forName: "app.plainoss.babymonitor.tests")
        let stores: [KeyValueStore] = [
            UserDefaultsStore(defaults: defaults),
            KeychainStore(service: "app.plainoss.babymonitor.tests.secure"),
        ]
        for store in stores {
            store.remove(key: "k")
            XCTAssertNil(store.get(key: "k"))
            store.put(key: "k", value: "one")
            XCTAssertEqual(store.get(key: "k"), "one")
            store.put(key: "k", value: "two ✓ {\"json\":true}")
            XCTAssertEqual(store.get(key: "k"), "two ✓ {\"json\":true}")
            store.remove(key: "k")
            XCTAssertNil(store.get(key: "k"))
        }
    }

    // MARK: WebRTC

    func testLoopbackCallConnectsWithVideoAndTalkBack() throws {
        #if !targetEnvironment(simulator)
        try XCTSkipUnless(AVCaptureDevice.authorizationStatus(for: .video) == .authorized, "Camera not authorised")
        #endif
        let media = WebRtcMedia()
        let parentListener = Listener(name: "parent")
        let nurseryListener = Listener(name: "nursery")
        let parent = media.createPeer(config: PeerConfig(role: .parent, iceServers: []), listener: parentListener)
        let nursery = media.createPeer(config: PeerConfig(role: .nursery, iceServers: []), listener: nurseryListener)
        parentListener.onCandidate = { nursery.addIceCandidate(candidate: $0, sdpMid: $1, sdpMLineIndex: $2) }
        nurseryListener.onCandidate = { parent.addIceCandidate(candidate: $0, sdpMid: $1, sdpMLineIndex: $2) }
        defer {
            parent.close()
            nursery.close()
        }

        let connected = [parentListener.expect(.connected, in: self), nurseryListener.expect(.connected, in: self)]
        try negotiate(parent: parent, nursery: nursery)
        wait(for: connected, timeout: 15)

        // The nursery's camera (the simulator's test pattern) reaches the parent without renegotiation.
        let videoOn = expectation(description: "remote video")
        parentListener.onVideo = { if $0 { videoOn.fulfill() } }
        nursery.setVideoSending(on: true)
        wait(for: [videoOn], timeout: 10)
        XCTAssertNotNil(parent.videoHandle)

        let statsArrived = expectation(description: "stats")
        parent.stats { stats in
            XCTAssertGreaterThan(stats.videoWidth, 0)
            XCTAssertFalse(stats.relayed)
            statsArrived.fulfill()
        }
        wait(for: [statsArrived], timeout: 5)

        let videoOff = expectation(description: "remote video stops")
        parentListener.onVideo = { if !$0 { videoOff.fulfill() } }
        nursery.setVideoSending(on: false)
        wait(for: [videoOff], timeout: 10)

        // Talk-back changes the audio direction, so the parent must offer again; the call stays up.
        let renegotiate = expectation(description: "negotiation needed")
        renegotiate.assertForOverFulfill = false
        parentListener.onNegotiation = { renegotiate.fulfill() }
        parent.setTalking(on: true)
        wait(for: [renegotiate], timeout: 5)
        try negotiate(parent: parent, nursery: nursery)
        XCTAssertTrue(try XCTUnwrap(parentSdp).contains("a=sendrecv"))
        parent.setPlaybackMuted(muted: true)
        XCTAssertEqual(parentListener.state, .connected)
        XCTAssertEqual(nurseryListener.state, .connected)
    }

    private var parentSdp: String?

    private func negotiate(parent: Peer, nursery: Peer) throws {
        let offer = try sdp { parent.createOffer(callback: $0) }
        parentSdp = offer
        let answer = try sdp { nursery.answer(remoteOfferSdp: offer, callback: $0) }
        _ = try sdp { parent.acceptAnswer(sdp: answer, callback: $0) }
    }

    private func sdp(_ call: (SdpCallback) -> Void) throws -> String {
        let done = expectation(description: "sdp")
        let callback = SdpBlock { done.fulfill() }
        call(callback)
        wait(for: [done], timeout: 10)
        if let error = callback.error { throw NSError(domain: "sdp", code: 1, userInfo: [NSLocalizedDescriptionKey: error]) }
        return callback.sdp ?? ""
    }

    // MARK: microphone

    func testNurseryMicDeliversContinuousPcmAcrossACall() throws {
        try XCTSkipUnless(IosPermissions.microphoneGranted,
                          "Grant the microphone first: xcrun simctl privacy <udid> grant microphone app.plainoss.babymonitor")
        // Simulators get their input from the Mac; without a working input device nothing can be captured.
        let probe = EngineMicCapture()
        let probed = SampleCounter()
        try XCTSkipUnless(simulatorHasMicInput(), "This simulator delivers no microphone audio")

        let media = WebRtcMedia()
        let counter = SampleCounter()
        // Called on the main thread by the engines: must return at once, whatever Core Audio does.
        let started = Date()
        XCTAssertTrue(media.startNurseryMic { _, count in counter.add(Int(truncating: count)) })
        XCTAssertLessThan(Date().timeIntervalSince(started), 0.05, "startNurseryMic must not block")

        // One second of 16 kHz audio arrives in about a second.
        XCTAssertTrue(waitUntil(timeout: 6) { counter.total >= 16_000 }, "got \(counter.total) samples")

        // A call starts and ends; the detector keeps hearing the room throughout.
        let listener = Listener(name: "nursery")
        let parentListener = Listener(name: "parent")
        let parent = media.createPeer(config: PeerConfig(role: .parent, iceServers: []), listener: parentListener)
        let nursery = media.createPeer(config: PeerConfig(role: .nursery, iceServers: []), listener: listener)
        parentListener.onCandidate = { nursery.addIceCandidate(candidate: $0, sdpMid: $1, sdpMLineIndex: $2) }
        listener.onCandidate = { parent.addIceCandidate(candidate: $0, sdpMid: $1, sdpMLineIndex: $2) }
        let connected = listener.expect(.connected, in: self)
        try negotiate(parent: parent, nursery: nursery)
        wait(for: [connected], timeout: 15)
        let duringCall = counter.total
        XCTAssertTrue(waitUntil(timeout: 4) { counter.total >= duringCall + 16_000 }, "audio during the call")
        parent.close()
        nursery.close()
        let afterCall = counter.total
        XCTAssertTrue(waitUntil(timeout: 8) { counter.total >= afterCall + 16_000 }, "audio after the call")

        let stopping = Date()
        media.stopNurseryMic()
        XCTAssertLessThan(Date().timeIntervalSince(stopping), 0.05, "stopNurseryMic must not block")
        AudioSessionManager.queue.sync {} // let the queued stop run
        let stopped = counter.total
        _ = waitUntil(timeout: 1) { false }
        XCTAssertLessThan(counter.total - stopped, 3_200, "capture stops")
    }

    /**
     * The real talk-back flow on two separate WebRTC stacks (as on two phones): the nursery records all night
     * before any call, a call comes up (the parent only listens), then the parent talks, which renegotiates the
     * nursery's audio from send-only to send-receive. The nursery must start playing what it now receives.
     */
    func testNurseryPlaysTalkBackThatStartsAfterRecording() throws {
        try XCTSkipUnless(IosPermissions.microphoneGranted,
                          "Grant the microphone first: xcrun simctl privacy <udid> grant microphone app.plainoss.babymonitor")
        let hasInput = simulatorHasMicInput()

        let nurseryMedia = WebRtcMedia()
        let parentMedia = WebRtcMedia()
        let nurseryAdm = nurseryMedia.factory.audioDeviceModule
        let counter = SampleCounter()
        XCTAssertTrue(nurseryMedia.startNurseryMic { _, count in counter.add(Int(truncating: count)) })
        defer {
            nurseryMedia.stopNurseryMic()
            AudioSessionManager.queue.sync {}
        }
        XCTAssertTrue(waitUntil(timeout: 6) { nurseryAdm.isRecording }, "nursery records before any call")
        if hasInput { XCTAssertTrue(waitUntil(timeout: 6) { counter.total >= 16_000 }, "got \(counter.total) samples") }

        let parentListener = Listener(name: "parent")
        let nurseryListener = Listener(name: "nursery")
        let parent = parentMedia.createPeer(config: PeerConfig(role: .parent, iceServers: []), listener: parentListener)
        let nursery = nurseryMedia.createPeer(config: PeerConfig(role: .nursery, iceServers: []), listener: nurseryListener)
        parentListener.onCandidate = { nursery.addIceCandidate(candidate: $0, sdpMid: $1, sdpMLineIndex: $2) }
        nurseryListener.onCandidate = { parent.addIceCandidate(candidate: $0, sdpMid: $1, sdpMLineIndex: $2) }
        defer {
            parent.close()
            nursery.close()
        }
        // Both play silence (the level meters measure before the volume): on a real device the two sides share one
        // speaker and microphone, which would otherwise feed back, and the test should stay quiet.
        parent.setPlaybackMuted(muted: true)
        nursery.setPlaybackMuted(muted: true)
        let connected = [parentListener.expect(.connected, in: self), nurseryListener.expect(.connected, in: self)]
        try negotiate(parent: parent, nursery: nursery)
        wait(for: connected, timeout: 15)
        // The parent hears the nursery.
        XCTAssertTrue(waitUntil(timeout: 5) { self.inboundLevel(parent) != nil }, "parent receives the nursery")
        Log.audio.info("Test: before talk-back nursery ADM playing=\(nurseryAdm.isPlaying) recording=\(nurseryAdm.isRecording)")

        let renegotiate = expectation(description: "negotiation needed")
        renegotiate.assertForOverFulfill = false
        parentListener.onNegotiation = { renegotiate.fulfill() }
        parent.setTalking(on: true)
        wait(for: [renegotiate], timeout: 5)
        try negotiate(parent: parent, nursery: nursery)
        XCTAssertTrue(try XCTUnwrap(parentSdp).contains("a=sendrecv"))

        // The nursery's audio device plays (and keeps recording for the detector)…
        XCTAssertTrue(waitUntil(timeout: 5) { nurseryAdm.isPlaying }, "nursery plays talk-back")
        XCTAssertTrue(nurseryAdm.isRecording, "nursery still records")
        XCTAssertTrue(nurseryAdm.isEngineRunning)
        let rescues = onAudioQueue { nurseryMedia.playoutRescues }
        print("Talk-back playout: WebRTC started it itself: \(rescues == 0) (safety net used \(rescues)×)")
        print("Talk-back audio session: \(AVAudioSession.sharedInstance().category.rawValue) / \(AVAudioSession.sharedInstance().mode.rawValue)")
        // … and its playout actually pulls the parent's audio (the meter sits on the remote track, which only gets
        // audio when the device renders it).
        XCTAssertTrue(waitUntil(timeout: 5) { self.inboundLevel(nursery) != nil }, "nursery renders talk-back")
        if hasInput {
            let before = counter.total
            XCTAssertTrue(waitUntil(timeout: 4) { counter.total >= before + 16_000 }, "the detector still hears the room")
        }

        // Talking stops and starts again: still playing.
        parent.setTalking(on: false)
        try negotiate(parent: parent, nursery: nursery)
        parent.setTalking(on: true)
        try negotiate(parent: parent, nursery: nursery)
        XCTAssertTrue(waitUntil(timeout: 5) { nurseryAdm.isPlaying }, "nursery plays the second talk-back")
        _ = waitUntil(timeout: 2.5) { false } // let the old level expire
        XCTAssertTrue(waitUntil(timeout: 5) { self.inboundLevel(nursery) != nil }, "nursery renders the second talk-back")
    }

    // MARK: cry detection

    /** The bundled YAMNet loads through TensorFlow Lite, scores silence as no cry, and the fed microphone yields windows. */
    func testYamnetLoadsAndHearsNoCryInSilence() throws {
        let classifier = YamnetClassifier()
        let got = expectation(description: "one window classified from fed PCM")
        got.assertForOverFulfill = false
        var fromFeed: ClassifierScores?
        XCTAssertTrue(classifier.start { scores in
            fromFeed = scores
            got.fulfill()
        }, "model loads")
        defer { classifier.stop() }

        let silence = try XCTUnwrap(classifier.classifyNow([Float](repeating: 0, count: YamnetClassifier.window)))
        XCTAssertLessThan(silence.cry, 0.05, "silence is no cry")

        // A second of 16 kHz silence in 100 ms chunks, as the microphone delivers it.
        let chunk = Data(count: 1_600 * 2)
        for _ in 0..<10 { classifier.feed(chunk) }
        wait(for: [got], timeout: 10)
        XCTAssertLessThan(try XCTUnwrap(fromFeed).cry, 0.05)
    }

    /**
     * The alert benchmark (the same as Android's AlertBenchTest, see there and docs/noise-bench.md): cries, child
     * sounds, everyday sounds, voices and music, and cries over 4 minutes of a fan or steady noise, through the app's own
     * resampler, YAMNet a window every half second, [RoomLevel] and the shared [AlertDetector] in each [AlertMode]. Needs the
     * local benchmark sounds (`tools/fetch-bench-sounds.py`, not committed); skipped without them.
     */
    func testAlertModesOnRecordedSounds() throws {
        let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../bench-sounds").standardized
        func wavs(_ sub: String) -> [URL] {
            let dir = root.appendingPathComponent(sub)
            let all = FileManager.default.enumerator(at: dir, includingPropertiesForKeys: nil)?.compactMap { $0 as? URL } ?? []
            return all.filter { $0.pathExtension == "wav" }.sorted { $0.path < $1.path }
        }
        struct Clip { let group: String; let pcm: [Float] }
        func load(_ urls: [URL], _ group: (URL) -> String) throws -> [Clip] {
            try urls.compactMap { url in
                var clip = try Self.pcm16k(url)
                while let last = clip.last, abs(last) <= 2 / 32768 { clip.removeLast() }
                while let first = clip.first, abs(first) <= 2 / 32768 { clip.removeFirst() }
                // FSD50K's speech and music run up to 30 s: every clip is cut at 10 s, as on Android.
                return clip.count >= 8_000 ? Clip(group: group(url), pcm: Array(clip.prefix(160_000))) : nil
            }
        }
        let cries = try load(wavs("esc50/crying_baby") + wavs("donateacry")) { $0.path.contains("/donateacry/") ? "donateacry" : "esc50" }
        try XCTSkipIf(cries.isEmpty, "no bench sounds at \(root.path)")
        let folder: (URL) -> String = { $0.deletingLastPathComponent().lastPathComponent }
        let everyday = try load(wavs("esc50").filter { !$0.path.contains("/crying_baby/") }, folder)
        let childGroups = ["child_speech", "giggle", "sobbing"], voiceGroups = ["woman_speaking", "man_speaking", "conversation", "laughter", "music"]
        let child = try childGroups.flatMap { try load(wavs("fsd50k/\($0)"), folder) }
        let voices = try voiceGroups.flatMap { try load(wavs("fsd50k/\($0)"), folder) }
        var noiseGen = SplitMix64(seed: 7)
        let white = (0..<(30 * 16_000)).map { _ in Float.random(in: -0.3...0.3, using: &noiseGen) }
        var b0 = 0.0, b1 = 0.0, b2 = 0.0
        let pink: [Float] = (0..<(30 * 16_000)).map { _ in
            let w = Double.random(in: -1...1, using: &noiseGen)
            b0 = 0.99765 * b0 + w * 0.0990460; b1 = 0.96300 * b1 + w * 0.2965164; b2 = 0.57000 * b2 + w * 1.0526913
            return Float((b0 + b1 + b2 + w * 0.1848) * 0.1)
        }
        let beds = try load(wavs("fsd50k/fan"), folder) + [Clip(group: "white noise", pcm: white), Clip(group: "pink noise", pcm: pink)]
        let esc50Cries = cries.filter { $0.group == "esc50" }

        enum Kind { case cry, child, everyday, voice, bed }
        struct Job { let kind: Kind; let clip: Clip; let gain: Int; var bed: [Float]? = nil }
        let cryGains = [0, -10, -20], otherGains = [0, -10]
        var jobs = cries.flatMap { c in cryGains.map { Job(kind: .cry, clip: c, gain: $0) } }
        jobs += child.flatMap { c in otherGains.map { Job(kind: .child, clip: c, gain: $0) } }
        jobs += everyday.flatMap { c in otherGains.map { Job(kind: .everyday, clip: c, gain: $0) } }
        jobs += voices.flatMap { c in otherGains.map { Job(kind: .voice, clip: c, gain: $0) } }
        jobs += beds.enumerated().map { i, b in Job(kind: .bed, clip: esc50Cries[i % esc50Cries.count], gain: 0, bed: b.pcm) }

        let classifier = YamnetClassifier()
        XCTAssertTrue(classifier.start { _ in })
        defer { classifier.stop() }
        let rate = 16_000, settleS = 30, trailS = 12
        /** Window k ends (k + 1) half seconds after the settling time; [leadWindow]: the first after the clip starts. */
        struct Scene { let job: Job; let leadWindow: Int; let clipEndWindow: Int; let cry: [Float]; let baby: [Float]; let seconds: [KotlinFloatArray] }
        let windowMs = Int(AlertDetector.companion.WINDOW_MS)
        func at(_ k: Int) -> Int64 { Int64((k + 1) * windowMs) }
        var scenes: [Scene] = []
        var generator = SplitMix64(seed: 1) // the same room noise every run
        for job in jobs {
            let leadS = job.bed == nil ? 3 : 240
            let settle = settleS * rate, lead = settle + leadS * rate
            let room = Float(pow(10, -60.0 / 20) * 3.0.squareRoot())
            var x = (0..<(lead + job.clip.pcm.count + trailS * rate)).map { _ in Float.random(in: -room...room, using: &generator) }
            if let bed = job.bed {
                let g = Float(pow(10, -40.0 / 20) / max(1e-6, Self.activeRms(bed)))
                for i in x.indices { x[i] += bed[i % bed.count] * g }
            }
            let g = Float(pow(10, (-25 + Double(job.gain)) / 20) / max(1e-6, Self.activeRms(job.clip.pcm)))
            for i in job.clip.pcm.indices { x[lead + i] += job.clip.pcm[i] * g }
            for i in x.indices { x[i] = max(-1, min(1, x[i])) }
            // The level side, as the app's LevelMeter (20 ms frames, −70…−10 dBFS) feeds RoomLevel.
            let level = RoomLevel()
            // What the room level handed out at the end of each second (nothing while it warms up), in step with time.
            var aboveBySecond: [[Float]] = []
            for f in 0..<(x.count / 320) {
                var sum: Float = 0
                for v in x[(f * 320)..<((f + 1) * 320)] { sum += v * v }
                let rms = (sum / 320).squareRoot()
                level.addFrame(db: max(-70, min(-10, rms < 1e-6 ? -120 : 20 * log10(rms))))
                if (f + 1) % 50 == 0 {
                    let taken = level.takeSeconds()
                    aboveBySecond.append((0..<taken.size).map { taken.get(index: $0) })
                }
            }
            let windows = (x.count - settle) / YamnetClassifier.hop
            var cry: [Float] = [], baby: [Float] = []
            for k in 0..<windows {
                let end = settle + (k + 1) * YamnetClassifier.hop
                let scores = try XCTUnwrap(classifier.classifyNow(Array(x[(end - YamnetClassifier.window)..<end])))
                cry.append(scores.cry); baby.append(scores.baby)
            }
            // Each window gets the seconds of room level finished since the window before, as the engine takes them.
            func done(_ k: Int) -> Int { min(aboveBySecond.count, (settleS * 1000 + Int(at(k))) / 1000) }
            let seconds: [KotlinFloatArray] = (0..<windows).map { k in
                let part = aboveBySecond[(k == 0 ? 0 : done(k - 1))..<done(k)].flatMap { $0 }
                let array = KotlinFloatArray(size: Int32(part.count))
                for (i, v) in part.enumerated() { array.set(index: Int32(i), value: v) }
                return array
            }
            let clipMs = job.clip.pcm.count * 1000 / rate
            scenes.append(Scene(job: job, leadWindow: leadS * 1000 / windowMs, clipEndWindow: (leadS * 1000 + clipMs + 1000) / windowMs - 1, cry: cry, baby: baby, seconds: seconds))
        }

        /** The windows at which an alert starts. Window k ends at (k + 1) s. */
        func starts(_ s: Scene, _ mode: AlertMode) -> [Int] {
            let d = AlertDetector(mode: mode)
            return s.cry.indices.filter { k in d.add(cry: s.cry[k], baby: s.baby[k], newSeconds: s.seconds[k], nowMs: at(k)) == .started }
        }
        /** An alert runs at some window from the clip's start to 1 s after its end. */
        func found(_ s: Scene, _ mode: AlertMode) -> Bool {
            let d = AlertDetector(mode: mode)
            for k in 0...min(s.clipEndWindow, s.cry.count - 1) {
                _ = d.add(cry: s.cry[k], baby: s.baby[k], newSeconds: s.seconds[k], nowMs: at(k))
                if k >= s.leadWindow && d.alerting { return true }
            }
            return false
        }
        func percent(_ part: Int, _ of: Int) -> String { String(format: "%5.1f %%", Double(part) * 100 / Double(max(of, 1))) }
        func of(_ kind: Kind, _ gain: Int) -> [Scene] { scenes.filter { $0.job.kind == kind && $0.job.gain == gain } }

        print("Alert bench: \(cries.count) cries, \(child.count) child sounds, \(everyday.count) everyday sounds, \(voices.count) voices and music, \(beds.count) beds; \(scenes.reduce(0) { $0 + $1.cry.count }) windows")
        print("mode          cries found 0/−10/−20 dB      child sounds 0/−10      everyday 0/−10        voices, music 0/−10   bed alerts  cry on bed")
        var at0: [AlertMode: [Kind: Double]] = [:]
        for mode in [AlertMode.crying, .babySounds, .anySound] {
            func foundShare(_ s: [Scene]) -> Double { Double(s.filter { found($0, mode) }.count) * 100 / Double(max(s.count, 1)) }
            func alertedShare(_ s: [Scene]) -> Double { Double(s.filter { !starts($0, mode).isEmpty }.count) * 100 / Double(max(s.count, 1)) }
            let bedScenes = of(.bed, 0)
            let bedAlerts = bedScenes.filter { s in starts(s, mode).contains { $0 < s.leadWindow } }.count
            print(mode.name.padding(toLength: 12, withPad: " ", startingAt: 0) + "  "
                + cryGains.map { g in of(.cry, g).let { percent($0.filter { found($0, mode) }.count, $0.count) } }.joined(separator: " / ") + "   "
                + otherGains.map { g in of(.child, g).let { percent($0.filter { found($0, mode) }.count, $0.count) } }.joined(separator: " / ") + "   "
                + otherGains.map { g in of(.everyday, g).let { percent($0.filter { !starts($0, mode).isEmpty }.count, $0.count) } }.joined(separator: " / ") + "   "
                + otherGains.map { g in of(.voice, g).let { percent($0.filter { !starts($0, mode).isEmpty }.count, $0.count) } }.joined(separator: " / ") + "   "
                + percent(bedAlerts, bedScenes.count) + "   " + percent(bedScenes.filter { found($0, mode) }.count, bedScenes.count))
            let childLine = childGroups.map { g in of(.child, 0).filter { $0.job.clip.group == g }.let { "\(g) found \($0.filter { found($0, mode) }.count)/\($0.count)" } }
            let alertedLine = Dictionary(grouping: (of(.everyday, 0) + of(.voice, 0)).filter { !starts($0, mode).isEmpty }, by: { $0.job.clip.group })
                .map { "\($0.key) alerted \($0.value.count)" }.sorted()
            print("  at 0 dB: " + (childLine + alertedLine).joined(separator: ", "))
            at0[mode] = [.cry: foundShare(of(.cry, 0)), .child: foundShare(of(.child, 0)), .everyday: alertedShare(of(.everyday, 0)),
                         .voice: alertedShare(of(.voice, 0)), .bed: Double(bedAlerts) * 100 / Double(max(bedScenes.count, 1))]
        }
        // Floors a little under the numbers measured (docs/noise-bench.md), to catch regressions.
        let crying = try XCTUnwrap(at0[.crying]), baby = try XCTUnwrap(at0[.babySounds]), any = try XCTUnwrap(at0[.anySound])
        XCTAssertGreaterThanOrEqual(crying[.cry]!, 58, "Crying finds near cries")
        XCTAssertLessThanOrEqual(crying[.everyday]!, 3, "Crying rarely alerts for everyday sounds")
        XCTAssertLessThanOrEqual(crying[.voice]!, Self.cryingMaxVoices, "or for voices and music")
        XCTAssertGreaterThanOrEqual(baby[.cry]!, crying[.cry]!, "Baby sounds finds every cry Crying finds")
        XCTAssertGreaterThanOrEqual(baby[.child]!, Self.babyMinChild, "and child sounds")
        XCTAssertLessThanOrEqual(baby[.everyday]!, 3, "and rarely everyday sounds")
        XCTAssertLessThanOrEqual(baby[.voice]!, Self.babyMaxVoices, "and few adult voices and music")
        XCTAssertGreaterThanOrEqual(any[.cry]!, 95, "Any sound finds near cries")
        XCTAssertLessThanOrEqual(any[.bed]!, 15, "and rarely alerts for a fan or steady noise (some fan recordings switch on or pulse, and are looped)")
        XCTAssertLessThanOrEqual(max(crying[.bed]!, baby[.bed]!), 3, "the model modes don't alert for a fan or steady noise")
    }

    /** Bounds in % at 0 dB, a little beyond what was measured (docs/noise-bench.md). */
    private static let cryingMaxVoices = 3.0, babyMinChild = 15.0, babyMaxVoices = 3.0

    /** A seeded random number generator, so the benchmark's room noise is the same every run. */
    private struct SplitMix64: RandomNumberGenerator {
        var seed: UInt64
        mutating func next() -> UInt64 {
            seed &+= 0x9E37_79B9_7F4A_7C15
            var z = seed
            z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
            z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
            return z ^ (z >> 31)
        }
    }

    /** Level of a clip's sounding part: the power mean of its loudest half of 20 ms frames. */
    private static func activeRms(_ x: [Float]) -> Double {
        let frame = 320
        let powers = (0..<(x.count / frame)).map { f in x[(f * frame)..<((f + 1) * frame)].reduce(0.0) { $0 + Double($1 * $1) } / Double(frame) }
            .sorted(by: >)
        let top = powers.prefix(max(1, powers.count / 2))
        return (top.reduce(0, +) / Double(top.count)).squareRoot()
    }

    /** A WAV file as 16 kHz mono floats in −1..1, converted like the nursery microphone ([PcmResampler]). */
    private static func pcm16k(_ url: URL) throws -> [Float] {
        let file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatFloat32, interleaved: false)
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)))
        try file.read(into: buffer)
        let data = try XCTUnwrap(PcmResampler().convert(buffer))
        return data.withUnsafeBytes { raw in raw.bindMemory(to: Int16.self).map { Float(Int16(littleEndian: $0)) / 32768 } }
    }

    // MARK: camera

    /** Flipping between the front and back camera while capturing keeps frames coming (and must not throw). */
    func testCameraFlipsWhileRunning() throws {
        #if !targetEnvironment(simulator)
        try XCTSkipUnless(AVCaptureDevice.authorizationStatus(for: .video) == .authorized, "Camera not authorised")
        #endif
        let media = WebRtcMedia()
        XCTAssertTrue(media.cameras.canFlip)
        let camera = media.camera
        let frames = FrameCounter()
        let track = camera.makeTrack()
        track.add(frames)
        camera.acquire()
        defer {
            camera.release()
            track.remove(frames)
        }
        XCTAssertTrue(waitUntil(timeout: 5) { frames.total > 5 }, "camera frames")
        for front in [true, false, true, false, true, false] {
            media.setCameraFacing(front: front)
            _ = waitUntil(timeout: 0.6) { false }
        }
        let afterFlips = frames.total
        XCTAssertTrue(waitUntil(timeout: 5) { frames.total > afterFlips + 5 }, "frames after flipping")
        // Flipping while stopped only changes the choice; the next start uses it.
        camera.release()
        media.setCameraFacing(front: true)
        camera.acquire()
        let restarted = frames.total
        XCTAssertTrue(waitUntil(timeout: 5) { frames.total > restarted + 5 }, "frames after restarting on the front camera")
    }

    /**
     * Quick Watch on/off taps (and a flip in between) while starts and stops are still completing: the camera must
     * settle on the last wish, filming when wanted and stopped when not.
     */
    func testCameraSurvivesRapidOnOff() throws {
        #if !targetEnvironment(simulator)
        try XCTSkipUnless(AVCaptureDevice.authorizationStatus(for: .video) == .authorized, "Camera not authorised")
        #endif
        let media = WebRtcMedia()
        let camera = media.camera
        let frames = FrameCounter()
        let track = camera.makeTrack()
        track.add(frames)
        defer { track.remove(frames) }

        let gaps: [TimeInterval] = [0.05, 0.12, 0.08, 0.15, 0.05, 0.1, 0.07, 0.13, 0.06, 0.09]
        for (i, gap) in gaps.enumerated() {
            camera.acquire()
            if i == 4 { media.setCameraFacing(front: true) }
            if i == 7 { media.setCameraFacing(front: false) }
            _ = waitUntil(timeout: gap) { false }
            camera.release()
            _ = waitUntil(timeout: gap) { false }
        }
        camera.acquire()
        let wanted = frames.total
        XCTAssertTrue(waitUntil(timeout: 6) { frames.total > wanted + 10 }, "frames keep arriving once the taps settle")
        XCTAssertEqual(camera.users, 1)

        camera.release()
        _ = waitUntil(timeout: 3) { false } // let any start or stop under way finish
        let stopped = frames.total
        _ = waitUntil(timeout: 1.5) { false }
        XCTAssertLessThanOrEqual(frames.total - stopped, 2, "capture stopped after the last release")
    }

    func testSessionHostNeverBlocksTheMainThread() {
        let audioQueueEntered = DispatchSemaphore(value: 0)
        let releaseAudioQueue = DispatchSemaphore(value: 0)
        let stateLock = NSLock()
        var audioQueueTimedOut = false

        AudioSessionManager.queue.async {
            audioQueueEntered.signal()
            if releaseAudioQueue.wait(timeout: .now() + 5) == .timedOut {
                stateLock.lock()
                audioQueueTimedOut = true
                stateLock.unlock()
            }
        }
        defer {
            releaseAudioQueue.signal()
        }
        guard audioQueueEntered.wait(timeout: .now() + 5) == .success else {
            XCTFail("audio queue must start")
            return
        }

        let started = Date()
        let host = IosSessionHost()
        for _ in 0..<5 {
            host.startNursery(babyName: "Test")
            host.updateNursery(cameraOn: true)
            host.setBedsideKeepAwake(true)
            host.stop()
            host.startParent(babyName: "Test")
            host.stop()
        }
        let elapsed = Date().timeIntervalSince(started)

        stateLock.lock()
        let timedOut = audioQueueTimedOut
        stateLock.unlock()
        XCTAssertLessThan(elapsed, 3.0, "SessionHost calls must return at once without blocking main thread")
        XCTAssertFalse(timedOut, "SessionHost calls must return without waiting for AudioSessionManager.queue")
    }

    // MARK: sound

    func testAlarmAndChimePlayWithoutErrors() {
        let sound = SoundPlayer(haptics: Haptics())
        sound.startAlarm(kind: .connectionLost)
        _ = waitUntil(timeout: 0.5) { false }
        sound.stopAlarm()
        sound.chime(kind: .cry)
        _ = waitUntil(timeout: 0.3) { false }
        let drained = expectation(description: "sound drained")
        sound.stopAndDrain { drained.fulfill() }
        wait(for: [drained], timeout: 5)
    }

    // MARK: helpers

    /** Runs [body] on the audio queue (really off the main thread) and waits for it, keeping the run loop going. */
    private func onAudioQueue<T>(_ body: @escaping () -> T) -> T {
        var result: T?
        let done = expectation(description: "audio queue")
        AudioSessionManager.queue.async {
            result = body()
            done.fulfill()
        }
        wait(for: [done], timeout: 15)
        return result!
    }

    /** Simulators get their input from the Mac; without a working input device nothing can be captured. */
    private func simulatorHasMicInput() -> Bool {
        let probe = EngineMicCapture()
        let probed = SampleCounter()
        let started = onAudioQueue {
            AudioSessionManager.shared.acquireNow(.nursery) && probe.start { probed.add($0.count / 2) }
        }
        XCTAssertTrue(started)
        let hasInput = waitUntil(timeout: 4) { probed.total >= 8_000 }
        onAudioQueue {
            probe.stop()
            AudioSessionManager.shared.releaseNow(.nursery)
        }
        return hasInput
    }

    private func inboundLevel(_ peer: Peer) -> Float? {
        var level: Float?
        let done = expectation(description: "stats")
        peer.stats { stats in
            level = stats.inboundAudioLevel?.floatValue
            done.fulfill()
        }
        wait(for: [done], timeout: 5)
        return level
    }

    private func waitUntil(timeout: TimeInterval, _ condition: () -> Bool) -> Bool {
        let end = Date().addingTimeInterval(timeout)
        while Date() < end {
            if condition() { return true }
            RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        }
        return condition()
    }

    /** P1363 r‖s → DER SEQUENCE { INTEGER r, INTEGER s } for SecKeyVerifySignature. */
    static func der(fromP1363 sig: Data) -> Data {
        func integer(_ bytes: Data) -> Data {
            var v = Data(bytes.drop { $0 == 0 })
            if v.isEmpty { v = Data([0]) }
            if v.first! & 0x80 != 0 { v.insert(0, at: 0) }
            return Data([0x02, UInt8(v.count)]) + v
        }
        let body = integer(sig.prefix(32)) + integer(sig.suffix(32))
        return Data([0x30, UInt8(body.count)]) + body
    }
}

private final class SampleCounter {
    private let lock = NSLock()
    private var count = 0
    func add(_ n: Int) { lock.lock(); count += n; lock.unlock() }
    var total: Int { lock.lock(); defer { lock.unlock() }; return count }
}

private final class FrameCounter: NSObject, LKRTCVideoRenderer {
    private let lock = NSLock()
    private var count = 0
    func setSize(_ size: CGSize) {}
    func renderFrame(_ frame: LKRTCVideoFrame?) { lock.lock(); count += 1; lock.unlock() }
    var total: Int { lock.lock(); defer { lock.unlock() }; return count }
}

private final class SdpBlock: NSObject, SdpCallback {
    var sdp: String?
    var error: String?
    private let done: () -> Void
    init(done: @escaping () -> Void) { self.done = done }
    func onSuccess(sdp: String) { self.sdp = sdp; done() }
    func onError(message: String) { error = message; done() }
}

private final class Listener: NSObject, PeerListener {
    let name: String
    var state: PeerState = .theNew
    var onCandidate: ((String, String?, Int32) -> Void)?
    var onVideo: ((Bool) -> Void)?
    var onNegotiation: (() -> Void)?
    private var waiting: [(PeerState, XCTestExpectation)] = []

    init(name: String) { self.name = name }

    func expect(_ state: PeerState, in test: XCTestCase) -> XCTestExpectation {
        let e = test.expectation(description: "\(name) \(state.name)")
        waiting.append((state, e))
        return e
    }

    func onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int32) { onCandidate?(candidate, sdpMid, sdpMLineIndex) }
    func onState(state: PeerState) {
        self.state = state
        waiting.removeAll { wanted, e in
            guard wanted == state else { return false }
            e.fulfill()
            return true
        }
    }
    func onRemoteVideo(active: Bool) { onVideo?(active) }
    func onNegotiationNeeded() { onNegotiation?() }
}

private extension Array {
    /** Runs [body] on the array, for a value inside a longer expression. */
    func `let`<R>(_ body: ([Element]) -> R) -> R { body(self) }
}
