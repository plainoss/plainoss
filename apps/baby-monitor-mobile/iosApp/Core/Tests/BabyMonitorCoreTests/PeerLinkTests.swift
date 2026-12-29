import Foundation
import Testing
@testable import BabyMonitorCore

struct PeerLinkTests {
    private let pairKey = Data((0..<32).map { UInt8($0) })
    private let wrongKey = Data((0..<32).map { UInt8(0xFF &- $0) })

    private func makeLinks(babyId: String = "baby-1", parentId: String = "parent-1") -> (PeerLink, PeerLink) {
        let key = pairKey
        let baby = PeerLink(role: .baby) { $0 == parentId ? key : nil }
        let parent = PeerLink(role: .parent) { $0 == babyId ? key : nil }
        return (baby, parent)
    }

    private func completeHandshake(
        baby: PeerLink,
        parent: PeerLink,
        babyId: String = "baby-1",
        parentId: String = "parent-1"
    ) throws -> (babyOpened: Bool, parentOpened: Bool) {
        let h1 = try #require(baby.startPeer(id: parentId))
        let h2 = try #require(parent.startPeer(id: babyId))

        var babyOpened = false
        var parentOpened = false

        // Parent receives baby's initial hello (no ack) -> replies with hello acknowledging baby's rx
        var queue: [(toBaby: Bool, from: String, frame: PeerLink.SealedFrame)] = [
            (false, babyId, h1),
            (true, parentId, h2),
        ]
        var guardCount = 0
        while !queue.isEmpty && guardCount < 16 {
            guardCount += 1
            let item = queue.removeFirst()
            let receiver = item.toBaby ? baby : parent
            let res = receiver.receive(type: item.frame.type, from: item.from, box: item.frame.box)
            switch res {
            case .hello(let reply, let didOpen):
                if item.toBaby && didOpen { babyOpened = true }
                if !item.toBaby && didOpen { parentOpened = true }
                if let reply {
                    queue.append((!item.toBaby, item.toBaby ? babyId : parentId, reply))
                }
            default:
                Issue.record("Expected hello during handshake, got \(res)")
            }
        }
        return (babyOpened, parentOpened)
    }

    @Test func wireEnumsMatchAndroidLowercaseStrings() throws {
        #expect(SessionState.quiet.rawValue == "quiet")
        #expect(SessionState.stirring.rawValue == "stirring")
        #expect(SessionState.alert.rawValue == "alert")

        #expect(AlertMode.crying.rawValue == "crying")
        #expect(AlertMode.babySounds.rawValue == "baby")
        #expect(AlertMode.anySound.rawValue == "sound")

        #expect(NurseryProblem.microphone.rawValue == "microphone")
        #expect(NurseryProblem.detection.rawValue == "detection")

        #expect(Heard.quiet.rawValue == "quiet")
        #expect(Heard.crying.rawValue == "crying")
        #expect(Heard.baby.rawValue == "baby")
        #expect(Heard.talking.rawValue == "talking")
        #expect(Heard.music.rawValue == "music")
        #expect(Heard.breathing.rawValue == "breathing")
        #expect(Heard.coughing.rawValue == "coughing")
        #expect(Heard.noise.rawValue == "noise")
        #expect(HeardSound.topCount == 3)
    }

    @Test func wirePayloadsRoundTripWithExactFieldNames() throws {
        let status = StatusMsg(
            level: 0.42,
            state: .stirring,
            battery: 78,
            charging: true,
            camera: true,
            talk: false,
            since: 1_765_000_000_000,
            glowLevel: 0.3,
            torch: false,
            front: true,
            canFlip: true,
            hasTorch: true,
            torchLeftS: 120,
            problem: .detection,
            hears: .baby,
            top: [HeardSound(i: 20, s: 0.6)]
        )
        let statusData = try PeerMessage.status(status).encode()
        let statusJson = try #require(JSONSerialization.jsonObject(with: statusData) as? [String: Any])
        #expect(statusJson["t"] as? String == "status")
        #expect(statusJson["state"] as? String == "stirring")
        #expect(statusJson["problem"] as? String == "detection")
        #expect(statusJson["hears"] as? String == "baby")
        #expect(statusJson["glowLevel"] != nil)
        #expect(statusJson["torchLeftS"] as? Int == 120)
        #expect(PeerMessage.decode(type: "status", data: statusData) == .status(status))

        let alert = AlertMsg(mode: .babySounds, test: true, level: 0.9, startedAt: 1234)
        let alertData = try PeerMessage.alert(alert).encode()
        let alertJson = try #require(JSONSerialization.jsonObject(with: alertData) as? [String: Any])
        #expect(alertJson["t"] as? String == "alert")
        #expect(alertJson["mode"] as? String == "baby")
        #expect(alertJson["test"] as? Bool == true)
        #expect(PeerMessage.decode(type: "alert", data: alertData) == .alert(alert))

        let end = AlertEndMsg(startedAt: 1234, endedAt: 5678, mode: .anySound, test: false, held: true, missed: false)
        let endData = try PeerMessage.alertEnd(end).encode()
        let endJson = try #require(JSONSerialization.jsonObject(with: endData) as? [String: Any])
        #expect(endJson["t"] as? String == "alert_end")
        #expect(endJson["mode"] as? String == "sound")
        #expect(PeerMessage.decode(type: "alert_end", data: endData) == .alertEnd(end))

        let cmd = CommandMsg(name: CommandMsg.glow, on: true, level: 0.5, torch: false, front: nil, detail: nil)
        let cmdData = try PeerMessage.cmd(cmd).encode()
        #expect(PeerMessage.decode(type: "cmd", data: cmdData) == .cmd(cmd))

        let settings = SettingsMsg(alertMode: .anySound)
        let settingsData = try PeerMessage.settings(settings).encode()
        let settingsJson = try #require(JSONSerialization.jsonObject(with: settingsData) as? [String: Any])
        #expect(settingsJson["t"] as? String == "settings")
        #expect(settingsJson["alertMode"] as? String == "sound")
        #expect(PeerMessage.decode(type: "settings", data: settingsData) == .settings(settings))

        let bye = ByeMsg()
        let byeData = try PeerMessage.bye(bye).encode()
        #expect(PeerMessage.decode(type: "bye", data: byeData) == .bye(bye))
    }

    @Test func handshakeAndSealedRoundTrip() throws {
        let (baby, parent) = makeLinks()
        // Before handshake, sealing returns nil.
        #expect(baby.seal(.status(StatusMsg()), to: "parent-1") == nil)
        #expect(parent.seal(.settings(SettingsMsg()), to: "baby-1") == nil)

        let opened = try completeHandshake(baby: baby, parent: parent)
        #expect(opened.babyOpened)
        #expect(opened.parentOpened)
        #expect(baby.isReady(peerId: "parent-1"))
        #expect(parent.isReady(peerId: "baby-1"))

        let alert = AlertMsg(mode: .crying, test: false, level: 0.8, startedAt: 999)
        let sealed = try #require(baby.seal(.alert(alert), to: "parent-1"))
        guard case .message(let type, let plaintext) = parent.receive(type: sealed.type, from: "baby-1", box: sealed.box) else {
            Issue.record("Expected opened alert message")
            return
        }
        #expect(type == "alert")
        #expect(PeerMessage.decode(type: type, data: plaintext) == .alert(alert))

        // Replay of the exact same frame is dropped.
        if case .dropped = parent.receive(type: sealed.type, from: "baby-1", box: sealed.box) {
            // expected
        } else {
            Issue.record("Expected replay to be dropped")
        }
    }

    @Test func rejectsWrongKeyAndTamperedBox() throws {
        let key = pairKey
        let bad = wrongKey
        let baby = PeerLink(role: .baby) { $0 == "parent-1" ? key : nil }
        let intruder = PeerLink(role: .parent) { $0 == "baby-1" ? bad : nil }
        let hello = try #require(baby.startPeer(id: "parent-1"))
        if case .rejected(let from) = intruder.receive(type: hello.type, from: "baby-1", box: hello.box) {
            #expect(from == "baby-1")
        } else {
            Issue.record("Expected wrong-key hello to be rejected")
        }

        let (b, p) = makeLinks()
        _ = try completeHandshake(baby: b, parent: p)
        let frame = try #require(b.seal(.bye(ByeMsg()), to: "parent-1"))
        var raw = try #require(Base64Url.decode(frame.box))
        raw[raw.count - 1] ^= 0x01
        let tampered = Base64Url.encode(raw)
        if case .rejected(let from) = p.receive(type: frame.type, from: "baby-1", box: tampered) {
            #expect(from == "baby-1")
        } else {
            Issue.record("Expected tampered box to be rejected")
        }
    }

    @Test func reconnectWithNewMyRxInvalidatesOldMessages() throws {
        let (baby, parent) = makeLinks()
        _ = try completeHandshake(baby: baby, parent: parent)
        let oldMsg = try #require(baby.seal(.status(StatusMsg(battery: 50)), to: "parent-1"))

        // Parent reconnects with a fresh myRx.
        let newHello = try #require(parent.startPeer(id: "baby-1"))
        #expect(!parent.isReady(peerId: "baby-1"))

        // Old message bound to previous rx is dropped.
        if case .dropped = parent.receive(type: oldMsg.type, from: "baby-1", box: oldMsg.box) {
            // expected
        } else {
            Issue.record("Expected stale message to be dropped after reconnect")
        }

        // Complete handshake again using the new hello.
        if case .hello(let reply, _) = baby.receive(type: newHello.type, from: "parent-1", box: newHello.box),
           let reply {
            if case .hello(let ackReply, let didOpen) = parent.receive(type: reply.type, from: "baby-1", box: reply.box) {
                #expect(didOpen)
                if let ackReply {
                    _ = baby.receive(type: ackReply.type, from: "parent-1", box: ackReply.box)
                }
            }
        }
        #expect(parent.isReady(peerId: "baby-1"))
        let freshMsg = try #require(baby.seal(.status(StatusMsg(battery: 99)), to: "parent-1"))
        if case .message(let type, let plaintext) = parent.receive(type: freshMsg.type, from: "baby-1", box: freshMsg.box) {
            #expect(PeerMessage.decode(type: type, data: plaintext) != nil)
        } else {
            Issue.record("Expected fresh message after reconnect handshake")
        }
    }
}
