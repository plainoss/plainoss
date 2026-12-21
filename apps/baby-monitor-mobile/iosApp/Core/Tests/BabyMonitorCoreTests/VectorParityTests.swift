import Foundation
import Testing
@testable import BabyMonitorCore

struct VectorParityTests {
    private func loadJSON(_ filename: String) throws -> [String: Any] {
        let thisFile = URL(fileURLWithPath: #filePath)
        let repoRoot = thisFile
            .deletingLastPathComponent() // BabyMonitorCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // Core
            .deletingLastPathComponent() // iosApp
            .deletingLastPathComponent() // baby-monitor-mobile
            .deletingLastPathComponent() // apps
            .deletingLastPathComponent() // repo root
        let url = repoRoot.appendingPathComponent("specs/baby-monitor/vectors/\(filename)")
        let data = try Data(contentsOf: url)
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    @Test func cryptoPairingVectors() throws {
        let json = try loadJSON("crypto_pairing.json")

        let cc = try #require(json["chacha20"] as? [String: Any])
        let ct = ChaCha20.xor(
            key: try #require(Base64Url.decode(cc["key"] as! String)),
            nonce: try #require(Base64Url.decode(cc["nonce"] as! String)),
            data: try #require(Base64Url.decode(cc["plaintext"] as! String)),
            counter: UInt32(cc["counter"] as! Int)
        )
        #expect(Base64Url.encode(ct) == cc["ciphertext"] as! String)

        let p = try #require(json["pairing"] as? [String: Any])
        let roomId = p["roomId"] as! String
        let secret = try #require(Base64Url.decode(p["secret"] as! String))
        let deviceId = p["deviceId"] as! String
        let pub = p["pub"] as! String
        let invite = try #require(PairingInvite(roomId: roomId, secret: secret))
        #expect(invite.payload == p["payload"] as! String)
        #expect(invite.link == p["link"] as! String)
        #expect(PairingInvite.parse(invite.payload) == invite)
        #expect(PairingInvite.parse(invite.link) == invite)
        #expect(invite.claimToken == p["claimToken"] as! String)

        let pairKey = try #require(Pairing.pairKey(roomId: roomId, secret: secret))
        #expect(Base64Url.encode(pairKey) == p["pairKey"] as! String)
        let proof = Pairing.joinProof(pairKey: pairKey, roomId: roomId, deviceId: deviceId, pub: pub)
        #expect(proof == p["joinProof"] as! String)
        #expect(Pairing.verifyJoinProof(pairKey: pairKey, roomId: roomId, deviceId: deviceId, pub: pub, proof: proof))
        #expect(Pairing.checkNumber(proof: proof) == p["checkNumber"] as! String)

        let codes = p["codeNormalization"] as! [[String: String]]
        for row in codes {
            let norm = Pairing.normaliseCode(row["input"]!)
            #expect(norm == row["normalized"]!)
            #expect(Pairing.formatCode(norm) == row["formatted"]!)
        }

        let b = try #require(json["box"] as? [String: Any])
        let boxPairKey = try #require(Base64Url.decode(b["pairKey"] as! String))
        let b2p = BoxKeys.derive(pairKey: boxPairKey, direction: .babyToParent)
        #expect(Base64Url.encode(b2p.enc) == b["encKey"] as! String)
        #expect(Base64Url.encode(b2p.mac) == b["macKey"] as! String)
        let p2b = BoxKeys.derive(pairKey: boxPairKey, direction: .parentToBaby)
        #expect(Base64Url.encode(p2b.enc) == b["p2bEncKey"] as! String)
        #expect(Base64Url.encode(p2b.mac) == b["p2bMacKey"] as! String)

        let msgType = b["type"] as! String
        let sealed = Box.seal(
            keys: b2p,
            type: msgType,
            rx: try #require(Base64Url.decode(b["rx"] as! String)),
            epoch: try #require(Base64Url.decode(b["epoch"] as! String)),
            counter: UInt32(b["counter"] as! Int),
            plaintext: Data((b["plaintextUtf8"] as! String).utf8)
        )
        #expect(sealed == b["sealed"] as! String)
        let parsed = try #require(Box.parse(sealed))
        let opened = try #require(Box.open(keys: b2p, type: msgType, parsed: parsed))
        #expect(String(data: opened, encoding: .utf8) == b["plaintextUtf8"] as? String)

        let s = try #require(json["signingStrings"] as? [String: Any])
        let ts = Int64(s["ts"] as! Int)
        let nonce = s["nonce"] as! String
        let targetId = s["targetId"] as! String
        let targetPub = s["targetPub"] as! String
        #expect(Pairing.createString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce, claimToken: invite.claimToken) == s["create"] as! String)
        #expect(Pairing.codeString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce, secret: p["secret"] as! String) == s["code"] as! String)
        #expect(Pairing.joinString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce, claimToken: invite.claimToken, proof: proof) == s["join"] as! String)
        #expect(Pairing.approveString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce, targetId: targetId, targetPub: targetPub) == s["approve"] as! String)
        #expect(Pairing.deleteString(roomId: roomId, signerId: deviceId, ts: ts, nonce: nonce, targetId: targetId) == s["delete"] as! String)
        #expect(Pairing.devicesString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce) == s["devices"] as! String)
        #expect(Pairing.wsString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce, listening: true) == s["wsListening"] as! String)
        #expect(Pairing.wsString(roomId: roomId, deviceId: deviceId, ts: ts, nonce: nonce, listening: false) == s["wsIdle"] as! String)
    }

    @Test func alertDetectorVectors() throws {
        let json = try loadJSON("alert_detector.json")
        let scenarios = json["scenarios"] as! [[String: Any]]
        for sc in scenarios {
            let modeRaw = sc["mode"] as! String
            let mode = try #require(Self.alertModeFromVector(modeRaw))
            let detector = AlertDetector(mode: mode)
            let steps = sc["steps"] as! [[String: Any]]
            for st in steps {
                let seconds = (st["newSeconds"] as! [NSNumber]).map { $0.floatValue }
                let change = detector.add(
                    cry: (st["cry"] as! NSNumber).floatValue,
                    baby: (st["baby"] as! NSNumber).floatValue,
                    newSeconds: seconds,
                    nowMs: (st["atMs"] as! NSNumber).int64Value
                )
                let expectedChange = (st["expectedChange"] as? String).flatMap(AlertDetector.Change.init(rawValue:))
                #expect(change == expectedChange)
                #expect(detector.state == Self.sessionStateFromVector(st["expectedState"] as! String))
            }
        }
    }

    @Test func howlGuardVectors() throws {
        let json = try loadJSON("howl_detector.json")
        let dc = json["detectorConstants"] as! [String: NSNumber]
        #expect(HowlDetector.sampleRate == dc["sampleRate"]!.intValue)
        #expect(HowlDetector.pnprDb == dc["pnprDb"]!.floatValue)
        #expect(HowlDetector.harmonicDb == dc["harmonicDb"]!.floatValue)
        #expect(HowlDetector.maxMisses == dc["maxMisses"]!.intValue)
        #expect(HowlDetector.minHeldMs == dc["minHeldMs"]!.int64Value)
        #expect(HowlDetector.riseWindowMs == dc["riseWindowMs"]!.int64Value)
        #expect(HowlDetector.riseDb == dc["riseDb"]!.floatValue)
        #expect(HowlDetector.steadyMs == dc["steadyMs"]!.int64Value)
        #expect(HowlDetector.steadyPnprDb == dc["steadyPnprDb"]!.floatValue)
        #expect(HowlDetector.risePnprDb == dc["risePnprDb"]!.floatValue)
        #expect(HowlDetector.repeatMs == dc["repeatMs"]!.int64Value)

        let guardObj = HowlGuard()
        let steps = json["guardSteps"] as! [[String: Any]]
        for st in steps {
            let nowMs = (st["nowMs"] as! NSNumber).int64Value
            let changed: Bool
            switch st["op"] as! String {
            case "onHowl":
                changed = guardObj.onHowl(nowMs: nowMs)
            case "tick":
                changed = guardObj.tick(nowMs: nowMs)
            default:
                Issue.record("Unknown op")
                return
            }
            #expect(changed == st["expectedChanged"] as! Bool)
            #expect(abs(guardObj.cutDb - (st["expectedCutDb"] as! NSNumber).floatValue) < 1e-3)
            #expect(abs(guardObj.apply(gain: 1) - (st["expectedGain"] as! NSNumber).floatValue) < 1e-4)
        }
    }

    @Test func signalWebSocketURLMatchesServerContract() throws {
        let base = URL(string: "https://babymonitor.plainoss.app")!
        let wsURL = try SignalWebSocketClient.buildWebSocketURL(
            baseURL: base,
            roomId: "room-abc",
            deviceId: "dev-123",
            ts: 1_700_000_000_000,
            nonce: "nonce-xyz",
            sig: "sig-999",
            listening: true
        )
        let components = try #require(URLComponents(url: wsURL, resolvingAgainstBaseURL: false))
        #expect(components.scheme == "wss")
        #expect(components.path == "/v1/rooms/room-abc/ws")
        let items = Dictionary(uniqueKeysWithValues: (components.queryItems ?? []).map { ($0.name, $0.value ?? "") })
        #expect(items["device"] == "dev-123")
        #expect(items["deviceId"] == nil)
        #expect(items["ts"] == "1700000000000")
        #expect(items["nonce"] == "nonce-xyz")
        #expect(items["sig"] == "sig-999")
        #expect(items["listening"] == "1")
    }

    @Test func soundCategoriesVectors() throws {
        let json = try loadJSON("sound_categories.json")
        #expect(SoundCategories.classes == json["classes"] as! Int)
        let cases = json["cases"] as! [[String: Any]]
        for c in cases {
            var arr = [Float](repeating: 0, count: SoundCategories.classes)
            let scoresDict = c["scores"] as! [String: NSNumber]
            for (k, v) in scoresDict {
                arr[Int(k)!] = v.floatValue
            }
            let cs = ClassifierScores(scores: arr)
            #expect(cs.heard == Self.heardFromVector(c["expectedHeard"] as! String))
            #expect(abs(cs.cry - (c["expectedCry"] as! NSNumber).floatValue) < 1e-4)
            #expect(abs(cs.baby - (c["expectedBaby"] as! NSNumber).floatValue) < 1e-4)
        }
        let rounds = json["roundScore"] as! [[String: NSNumber]]
        for r in rounds {
            #expect(abs(SoundCategories.roundScore(r["input"]!.floatValue) - r["expected"]!.floatValue) < 1e-4)
        }
    }
    private static func alertModeFromVector(_ raw: String) -> AlertMode? {
        switch raw {
        case "CRYING", "crying": return .crying
        case "BABY_SOUNDS", "baby": return .babySounds
        case "ANY_SOUND", "sound": return .anySound
        default: return nil
        }
    }

    private static func sessionStateFromVector(_ raw: String) -> SessionState? {
        switch raw {
        case "QUIET", "quiet": return .quiet
        case "STIRRING", "stirring": return .stirring
        case "ALERT", "alert": return .alert
        default: return nil
        }
    }

    private static func heardFromVector(_ raw: String) -> Heard? {
        Heard(rawValue: raw.lowercased())
    }
}
