import BabyMonitorCore
import CryptoKit
import XCTest
@testable import BabyMonitor

private final class MockDeviceKey: DeviceKey, @unchecked Sendable {
    private let key = P256.Signing.PrivateKey()
    var publicKey: String { Base64Url.encode(key.publicKey.x963Representation) }

    func sign(_ message: String) throws -> String {
        let sig = try key.signature(for: Data(message.utf8))
        return Base64Url.encode(sig.rawRepresentation)
    }
}

private final class MockSignalApiClient: SignalApiServing, @unchecked Sendable {
    private let lock = NSLock()
    var calls: [String] = []
    var issuedCode = "654321"
    var issuedExpiresAt: Int64 = 1_750_000_600_000
    var claimResult: Result<ClaimCodeResponse, Error> = .success(
        ClaimCodeResponse(
            roomId: Base64Url.encode(Data(repeating: 0x55, count: 16)),
            secret: Base64Url.encode(Data(repeating: 0x66, count: 32))
        )
    )
    var joinResult: Result<JoinResponse, Error>?
    var listDevicesResponses: [Result<DevicesResponse, Error>] = []
    var lastApprovedTarget: String?
    var lastRemovedTarget: String?
    var lastRemovedRoomId: String?
    var lastCreatedRoomId: String?
    var lastPushToken: String?

    private func record(_ name: String) {
        lock.withLock { calls.append(name) }
    }

    func createRoom(roomId: String, deviceId: String, deviceName: String, key: DeviceKey, claimToken: String, nowMs: Int64) async throws -> CreateRoomResponse {
        lock.withLock {
            calls.append("createRoom")
            lastCreatedRoomId = roomId
        }
        return CreateRoomResponse(roomId: roomId, expiresAt: issuedExpiresAt)
    }

    func issueCode(roomId: String, deviceId: String, key: DeviceKey, secret: String, nowMs: Int64) async throws -> IssueCodeResponse {
        record("issueCode")
        return IssueCodeResponse(code: issuedCode, expiresAt: issuedExpiresAt)
    }

    func claimCode(code: String) async throws -> ClaimCodeResponse {
        record("claimCode:\(code)")
        return try claimResult.get()
    }

    func joinRoom(roomId: String, claimToken: String, deviceId: String, deviceName: String, key: DeviceKey, proof: String, nowMs: Int64) async throws -> JoinResponse {
        record("joinRoom:\(roomId)")
        if let joinResult {
            return try joinResult.get()
        }
        return JoinResponse(pending: true, expiresAt: issuedExpiresAt)
    }

    func approveDevice(roomId: String, deviceId: String, key: DeviceKey, targetId: String, targetPub: String, nowMs: Int64) async throws -> DevicesResponse {
        lock.withLock {
            calls.append("approveDevice:\(targetId)")
            lastApprovedTarget = targetId
        }
        return DevicesResponse(devices: [])
    }

    func removeDevice(roomId: String, deviceId: String, key: DeviceKey, targetId: String, nowMs: Int64) async throws {
        lock.withLock {
            calls.append("removeDevice:\(targetId)")
            lastRemovedTarget = targetId
            lastRemovedRoomId = roomId
        }
    }

    func listDevices(roomId: String, deviceId: String, key: DeviceKey, nowMs: Int64) async throws -> DevicesResponse {
        let next: Result<DevicesResponse, Error>? = lock.withLock {
            calls.append("listDevices")
            guard !listDevicesResponses.isEmpty else { return nil }
            return listDevicesResponses.removeFirst()
        }
        if let next {
            return try next.get()
        }
        return DevicesResponse(devices: [])
    }

    func registerPushToken(roomId: String, deviceId: String, key: DeviceKey, tokenHex: String, sandbox: Bool, nowMs: Int64) async throws {
        lock.withLock {
            calls.append("registerPushToken:\(tokenHex)")
            lastPushToken = tokenHex
        }
    }

    func clearPushToken(roomId: String, deviceId: String, key: DeviceKey, nowMs: Int64) async throws {
        record("clearPushToken")
    }
}

private actor MockSignalSocket: SignalSocketServing {
    private(set) var isConnected = false
    private(set) var connectCount = 0
    private(set) var disconnectCount = 0
    private(set) var sentSealed: [(type: String, to: String, box: String)] = []

    func connect(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        listening: Bool,
        onEvent: @escaping @Sendable (SignalEvent) -> Void,
        onStateChange: @escaping @Sendable (Bool) -> Void
    ) throws {
        isConnected = true
        connectCount += 1
        onStateChange(true)
    }

    func sendSealed(type: String, to peerId: String, box: String) async throws {
        sentSealed.append((type: type, to: peerId, box: box))
    }

    func drainSealed() -> [(type: String, to: String, box: String)] {
        let copy = sentSealed
        sentSealed.removeAll()
        return copy
    }

    func sendCheck() async {}
    func sendLeave() async {}

    func disconnect() {
        isConnected = false
        disconnectCount += 1
    }
}

@MainActor
final class PersistenceAndPairingTests: XCTestCase {
    func testPersistedSessionStoreRoundTripAndCleanup() {
        let store = PersistedSessionStore.inMemory()
        let roomId = Base64Url.encode(Data(repeating: 0xAA, count: 16))
        let invite = PairingInvite.create(roomId: roomId)
        let pairKey = Data(repeating: 0xBB, count: 32)
        let settings = AppSettings(
            alertMode: .babySounds,
            gentleChime: true,
            linkAlarmEnabled: false,
            lowBatteryAlert: true,
            hearEverything: true,
            nightLightOn: true,
            dimNurseryScreen: false,
            nightMode: .on
        )

        store.saveRole(.parent)
        store.saveSettings(settings)
        store.saveActiveRoomId(roomId)
        store.saveActiveInvite(invite)
        store.savePairingCode("482910")
        store.saveInviteExpiresAt(1_750_000_999_000)
        store.saveApnsTokenHex("deadbeef00112233")
        store.saveBabyPhones([
            BabyPhoneEntry(roomId: roomId, name: "Crib", status: .listening, lastSeenMs: 42, pairKey: pairKey)
        ])

        XCTAssertEqual(store.loadRole(), .parent)
        XCTAssertEqual(store.loadSettings(), settings)
        XCTAssertEqual(store.loadActiveRoomId(), roomId)
        XCTAssertEqual(store.loadActiveInvite(), invite)
        XCTAssertEqual(store.loadPairingCode(), "482910")
        XCTAssertEqual(store.loadInviteExpiresAt(), 1_750_000_999_000)
        XCTAssertEqual(store.loadApnsTokenHex(), "deadbeef00112233")
        XCTAssertEqual(store.loadBabyPhones().count, 1)
        XCTAssertEqual(store.loadBabyPhones().first?.pairKey, pairKey)

        store.saveBabyPhones([])
        XCTAssertTrue(store.loadBabyPhones().isEmpty)
    }

    func testBabyPrepareInviteCallsCreateRoomAndIssueCode() async {
        let api = MockSignalApiClient()
        let socket = MockSignalSocket()
        let store = PersistedSessionStore.inMemory()
        let model = AppModel(
            apiClient: api,
            signalClient: socket,
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x01, count: 16)),
            deviceName: "Nursery Test"
        )
        model.role = .baby
        await model.prepareInvite()

        XCTAssertEqual(model.pairingCode, "654321")
        XCTAssertEqual(model.formattedPairingCode, "654 321")
        XCTAssertEqual(model.inviteExpiresAt, 1_750_000_600_000)
        XCTAssertNil(model.pairingError)
        XCTAssertFalse(model.isPairingBusy)
        XCTAssertTrue(api.calls.contains("createRoom"))
        XCTAssertTrue(api.calls.contains("issueCode"))
        try? await Task.sleep(for: .milliseconds(50))
        let connected = await socket.connectCount
        XCTAssertEqual(connected, 1, "Baby phone must open signaling socket when preparing invite so it can receive pending approvals")

        // Rotating the invite keeps the existing roomId so already-paired parents are not orphaned.
        let originalRoomId = model.activeRoomId
        let originalSecret = model.activeInvite?.secret
        await model.prepareInvite(forceNew: true)
        XCTAssertEqual(model.activeRoomId, originalRoomId)
        XCTAssertNotEqual(model.activeInvite?.secret, originalSecret)
    }

    func testParentSubmitPairingCodeSuccessAndPersistenceAcrossRelaunch() async {
        let roomId = Base64Url.encode(Data(repeating: 0x55, count: 16))
        let secret = Data(repeating: 0x66, count: 32)
        let api = MockSignalApiClient()
        api.claimResult = .success(ClaimCodeResponse(roomId: roomId, secret: Base64Url.encode(secret)))
        let socket = MockSignalSocket()
        let store = PersistedSessionStore.inMemory()

        let model = AppModel(
            apiClient: api,
            signalClient: socket,
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x02, count: 16)),
            deviceName: "Parent Test"
        )
        model.role = .parent
        model.apnsTokenHex = "0123456789abcdef"
        model.enteredCode = "654 321"

        let ok = await model.submitPairingCode()
        XCTAssertTrue(ok)
        XCTAssertEqual(model.activeRoomId, roomId)
        XCTAssertEqual(model.babyPhones.count, 1)
        XCTAssertEqual(model.enteredCode, "")
        XCTAssertNil(model.pairingError)
        XCTAssertTrue(api.calls.contains("claimCode:654321"))
        XCTAssertTrue(api.calls.contains("joinRoom:\(roomId)"))

        // Relaunch always starts on role choice while preserving persisted paired state.
        let relaunched = AppModel(
            apiClient: api,
            signalClient: MockSignalSocket(),
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x02, count: 16)),
            deviceName: "Parent Test"
        )
        XCTAssertNil(relaunched.role)
        XCTAssertEqual(relaunched.activeRoomId, roomId)
        XCTAssertEqual(relaunched.babyPhones.count, 1)
        XCTAssertEqual(relaunched.apnsTokenHex, "0123456789abcdef")

        // Choosing parent does not silently auto-connect; Start gate requires explicit startMonitoring().
        let gateSocket = MockSignalSocket()
        let gatedModel = AppModel(
            apiClient: api,
            signalClient: gateSocket,
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x02, count: 16)),
            deviceName: "Parent Test"
        )
        gatedModel.chooseRole(.parent)
        XCTAssertFalse(gatedModel.isMonitoring)
        try? await Task.sleep(for: .milliseconds(30))
        let countBeforeStart = await gateSocket.connectCount
        XCTAssertEqual(countBeforeStart, 0)
        gatedModel.startMonitoring()
        XCTAssertTrue(gatedModel.isMonitoring)
        try? await Task.sleep(for: .milliseconds(30))
        let countAfterStart = await gateSocket.connectCount
        XCTAssertEqual(countAfterStart, 1)
    }

    func testParentSubmitPairingCodeRejectsShortCodeAndSurfacesServerErrors() async {
        let api = MockSignalApiClient()
        let store = PersistedSessionStore.inMemory()
        let model = AppModel(
            apiClient: api,
            signalClient: MockSignalSocket(),
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x03, count: 16)),
            deviceName: "Parent Test"
        )
        model.role = .parent
        model.enteredCode = "123"
        let shortOk = await model.submitPairingCode()
        XCTAssertFalse(shortOk)
        XCTAssertEqual(model.pairingError, L10n.tr("err_code_wrong"))
        XCTAssertTrue(api.calls.isEmpty)

        api.claimResult = .failure(SignalApiError.httpStatus(410, "expired"))
        model.enteredCode = "111222"
        let expiredOk = await model.submitPairingCode()
        XCTAssertFalse(expiredOk)
        XCTAssertEqual(model.pairingError, L10n.tr("err_code_expired"))
        XCTAssertFalse(model.isPairingBusy)
    }

    func testBabyPendingApprovalAndDenialFlow() async throws {
        let roomId = Base64Url.encode(Data(repeating: 0x77, count: 16))
        let invite = PairingInvite.create(roomId: roomId)
        let pairKey = try XCTUnwrap(Pairing.pairKey(roomId: roomId, secret: invite.secret))
        let parentKey = MockDeviceKey()
        let parentId = Base64Url.encode(Data(repeating: 0x88, count: 16))
        let proof = Pairing.joinProof(pairKey: pairKey, roomId: roomId, deviceId: parentId, pub: parentKey.publicKey)

        let api = MockSignalApiClient()
        let model = AppModel(
            apiClient: api,
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x04, count: 16)),
            deviceName: "Nursery Test"
        )
        model.role = .baby
        model.activeRoomId = roomId
        model.activeInvite = invite

        let raw = """
        {"t":"pending","devices":[{"id":"\(parentId)","name":"Parent iPhone","pub":"\(parentKey.publicKey)","proof":"\(proof)","expiresAt":1750000600000}]}
        """
        model.showPairing = true
        model.handleSignalEvent(SignalEvent(type: "pending", rawText: raw))
        XCTAssertEqual(model.pendingPairingName, "Parent iPhone")
        XCTAssertEqual(model.pendingPairingCheck, Pairing.checkNumber(proof: proof))
        XCTAssertFalse(model.showPairing, "Incoming pairing approval must dismiss QR sheet so approvalCard is never hidden")

        model.approvePendingPairing()
        XCTAssertNil(model.pendingPairingCheck)
        try? await Task.sleep(for: .milliseconds(50))
        XCTAssertEqual(api.lastApprovedTarget, parentId)

        // welcome.pending restores a waiting parent on reconnect, and empty pending clears it.
        let welcomeRaw = """
        {"t":"welcome","devices":[],"pending":[{"id":"\(parentId)","name":"Parent iPad","pub":"\(parentKey.publicKey)","proof":"\(proof)","expiresAt":1750000600000}]}
        """
        model.handleSignalEvent(SignalEvent(type: "welcome", rawText: welcomeRaw))
        XCTAssertEqual(model.pendingPairingName, "Parent iPad")
        model.handleSignalEvent(SignalEvent(type: "pending", rawText: #"{"t":"pending","devices":[]}"#))
        XCTAssertNil(model.pendingPairingDevice)
        XCTAssertNil(model.pendingPairingName)
        XCTAssertNil(model.pendingPairingCheck)

        // Denying removes the pending device.
        model.handleSignalEvent(SignalEvent(type: "pending", rawText: raw))
        model.denyPendingPairing()
        try? await Task.sleep(for: .milliseconds(50))
        XCTAssertEqual(api.lastRemovedTarget, parentId)
    }

    func testParentPresenceUpdatesAndQrJoinFailureDoesNotLeavePhantomRoom() async {
        let roomId = Base64Url.encode(Data(repeating: 0x99, count: 16))
        let invite = PairingInvite.create(roomId: roomId)
        let api = MockSignalApiClient()
        api.joinResult = .failure(SignalApiError.httpStatus(410, "expired"))
        let model = AppModel(
            apiClient: api,
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x05, count: 16)),
            deviceName: "Parent Test"
        )
        model.role = .parent
        model.showPairing = true

        let ok = await model.submitPairingPayload(invite.payload)
        XCTAssertFalse(ok)
        XCTAssertEqual(model.pairingError, L10n.tr("err_code_expired"))
        XCTAssertTrue(model.babyPhones.isEmpty)
        XCTAssertTrue(model.showPairing)
        XCTAssertNil(model.waitingForApprovalCheck)

        // Presence updates adjust baby phone status live.
        let pairKey = Pairing.pairKey(roomId: roomId, secret: invite.secret)!
        model.babyPhones = [BabyPhoneEntry(roomId: roomId, name: "Crib", status: .offline, pairKey: pairKey)]
        model.activeRoomId = roomId
        model.handleSignalEvent(SignalEvent(type: "presence", rawText: #"{"t":"presence","id":"baby","online":true,"listening":true}"#))
        XCTAssertEqual(model.babyPhones.first?.status, .listening)
        model.handleSignalEvent(SignalEvent(type: "presence", rawText: #"{"t":"presence","id":"baby","online":true,"listening":false}"#))
        XCTAssertEqual(model.babyPhones.first?.status, .notListening)
        model.handleSignalEvent(SignalEvent(type: "presence", rawText: #"{"t":"presence","id":"baby","online":false,"listening":false}"#))
        XCTAssertEqual(model.babyPhones.first?.status, .offline)
    }

    func testSetupStepStateMachineMatchesAndroidFlow() async {
        let api = MockSignalApiClient()
        let socket = MockSignalSocket()
        let store = PersistedSessionStore.inMemory()
        let model = AppModel(
            apiClient: api,
            signalClient: socket,
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x11, count: 16)),
            deviceName: "Test Phone"
        )

        // Fresh baby phone routes to .nurserySetup
        model.chooseRole(.baby)
        XCTAssertEqual(model.setupStep, .nurserySetup)

        // ensureRoomInvite must NOT eagerly call /v1/codes
        model.setupStep = .nurseryPair
        await model.ensureRoomInvite()
        XCTAssertTrue(api.calls.contains("createRoom"))
        XCTAssertFalse(api.calls.contains("issueCode"), "QR pairing must not eagerly call /v1/codes on appear")

        // Only tapping "Show a code instead" calls /v1/codes
        await model.requestPairingCode()
        XCTAssertTrue(model.isCodeVisible)
        XCTAssertTrue(api.calls.contains("issueCode"))
        XCTAssertEqual(model.pairingCode, "654321")

        // Check number formatting inserts space between 2nd and 3rd digit
        XCTAssertEqual(AppModel.formatCheckNumber("4721"), "47 21")
        XCTAssertEqual(AppModel.formatCheckNumber("0903"), "09 03")

        // Fresh parent phone routes to .parentScan and does not mark notifications prompted immediately
        model.returnToRoleChoice()
        XCTAssertNil(model.setupStep)
        model.chooseRole(.parent)
        XCTAssertEqual(model.setupStep, .parentScan)
        XCTAssertFalse(model.notificationPrompted)

        // Unpairing last baby phone routes back to .parentScan
        let roomId = Base64Url.encode(Data(repeating: 0xAA, count: 16))
        model.babyPhones = [BabyPhoneEntry(roomId: roomId, name: "Crib", status: .listening, pairKey: Data(repeating: 0xBB, count: 32))]
        model.activeRoomId = roomId
        model.setupStep = nil
        model.removeBabyPhone(roomId: roomId)
        XCTAssertEqual(model.setupStep, .parentScan)
        XCTAssertFalse(model.isMonitoring)

        // Nursery paired persists across launches so returning baby phone skips setup
        let babyModel = AppModel(
            apiClient: api,
            signalClient: socket,
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x12, count: 16)),
            deviceName: "Baby Test"
        )
        babyModel.chooseRole(.baby)
        XCTAssertEqual(babyModel.setupStep, .nurserySetup)
        babyModel.pairedParentNames = ["Anna's iPhone"]
        babyModel.chooseRole(.baby)
        XCTAssertNil(babyModel.setupStep)

        // Option B: 1-tap resumeRole(.parent) enters ParentView and starts monitoring immediately
        let resumeParentSocket = MockSignalSocket()
        let resumeParent = AppModel(
            apiClient: api,
            signalClient: resumeParentSocket,
            sessionStore: store,
            keyStore: MockDeviceKey(),
            deviceId: Base64Url.encode(Data(repeating: 0x13, count: 16)),
            deviceName: "Parent Resume"
        )
        resumeParent.babyPhones = [BabyPhoneEntry(roomId: roomId, name: "Crib", status: .listening, pairKey: Data(repeating: 0xBB, count: 32))]
        resumeParent.activeRoomId = roomId
        resumeParent.resumeRole(.parent)
        XCTAssertEqual(resumeParent.role, .parent)
        XCTAssertNil(resumeParent.setupStep)
        XCTAssertTrue(resumeParent.isMonitoring)

        // Option B: baby approval during .nurseryPair skips NurseryPaired, shows camera check banner, and starts listening
        let pairRoomId = Base64Url.encode(Data(repeating: 0x44, count: 16))
        let pairInvite = PairingInvite.create(roomId: pairRoomId)
        let pairKey = Pairing.pairKey(roomId: pairRoomId, secret: pairInvite.secret)!
        let parentKey = MockDeviceKey()
        let parentDevId = Base64Url.encode(Data(repeating: 0x45, count: 16))
        let proof = Pairing.joinProof(pairKey: pairKey, roomId: pairRoomId, deviceId: parentDevId, pub: parentKey.publicKey)
        babyModel.activeRoomId = pairRoomId
        babyModel.activeInvite = pairInvite
        babyModel.setupStep = .nurseryPair
        babyModel.isCodeVisible = true
        babyModel.handleSignalEvent(SignalEvent(
            type: "pending",
            rawText: #"{"t":"pending","devices":[{"id":"\#(parentDevId)","name":"Parent iPhone","pub":"\#(parentKey.publicKey)","proof":"\#(proof)","expiresAt":1750000600000}]}"#
        ))
        babyModel.approvePendingPairing()
        try? await Task.sleep(for: .milliseconds(50))
        XCTAssertNil(babyModel.setupStep)
        XCTAssertFalse(babyModel.isCodeVisible)
        XCTAssertTrue(babyModel.showCameraCheckBanner)
        XCTAssertTrue(babyModel.isListening)

        babyModel.unpairAllBabyPhones()
        XCTAssertTrue(babyModel.pairedParentNames.isEmpty)
        XCTAssertEqual(babyModel.setupStep, .nurserySetup)

        // Option B: parent approval during .parentWaiting skips ParentPaired and sets renameBannerRoomId
        let waitParent = AppModel(
            apiClient: api,
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: parentDevId,
            deviceName: "Parent Wait"
        )
        waitParent.role = .parent
        waitParent.activeRoomId = pairRoomId
        waitParent.waitingForApprovalCheck = "1234"
        waitParent.setupStep = .parentWaiting(checkNumber: "1234")
        waitParent.handleSignalEvent(SignalEvent(
            type: "devices",
            rawText: #"{"t":"devices","devices":[{"id":"\#(parentDevId)","role":"parent","name":"Parent Wait","online":true,"listening":false}]}"#
        ))
        XCTAssertNil(waitParent.setupStep)
        XCTAssertNil(waitParent.waitingForApprovalCheck)
        XCTAssertEqual(waitParent.renameBannerRoomId, pairRoomId)
    }

    func testPeerLinkHandshakeStatusSettingsAlertAndUnpair() async throws {
        let roomId = Base64Url.encode(Data(repeating: 0xAB, count: 16))
        let invite = PairingInvite.create(roomId: roomId)
        let pairKey = try XCTUnwrap(Pairing.pairKey(roomId: roomId, secret: invite.secret))
        let babyId = "baby-dev-1"
        let parentId = "parent-dev-1"

        let babyApi = MockSignalApiClient()
        let babySocket = MockSignalSocket()
        let baby = AppModel(
            apiClient: babyApi,
            signalClient: babySocket,
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: babyId,
            deviceName: "Nursery"
        )
        baby.role = .baby
        baby.activeRoomId = roomId
        baby.activeInvite = invite
        baby.isListening = true

        let parentApi = MockSignalApiClient()
        let parentSocket = MockSignalSocket()
        let parent = AppModel(
            apiClient: parentApi,
            signalClient: parentSocket,
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: parentId,
            deviceName: "Parent"
        )
        parent.role = .parent
        parent.activeRoomId = roomId
        parent.babyPhones = [BabyPhoneEntry(roomId: roomId, name: "Crib", status: .offline, pairKey: pairKey)]
        parent.settings.alertMode = .anySound

        // Simulate welcome on both sides to initiate PeerLink 3-step handshake.
        let welcomeJson = """
        {"t":"welcome","you":"\(babyId)","role":"baby","devices":[{"id":"\(babyId)","role":"baby","name":"Nursery","online":true,"listening":true},{"id":"\(parentId)","role":"parent","name":"Parent","online":true,"listening":false}],"pending":[],"iceServers":[]}
        """
        baby.handleSignalEvent(SignalEvent(type: "welcome", rawText: welcomeJson))
        parent.handleSignalEvent(SignalEvent(type: "welcome", rawText: welcomeJson))

        // Pump sealed envelopes between baby and parent until quiescent.
        for _ in 0..<6 {
            try? await Task.sleep(for: .milliseconds(25))
            let fromBaby = await babySocket.drainSealed()
            let fromParent = await parentSocket.drainSealed()
            if fromBaby.isEmpty && fromParent.isEmpty { break }
            for f in fromBaby {
                parent.handleSignalEvent(SignalEvent(type: f.type, from: babyId, to: f.to, box: f.box, rawText: #"{"t":"\#(f.type)"}"#))
            }
            for f in fromParent {
                baby.handleSignalEvent(SignalEvent(type: f.type, from: parentId, to: f.to, box: f.box, rawText: #"{"t":"\#(f.type)"}"#))
            }
        }

        XCTAssertEqual(parent.babyPhones.first?.status, .listening)
        XCTAssertEqual(baby.settings.alertMode, .anySound, "Parent settings must sync over sealed channel when opened")

        // Unauthenticated alert envelope is dropped.
        parent.handleSignalEvent(SignalEvent(type: "alert", from: babyId, to: parentId, box: "invalid", rawText: #"{"t":"alert"}"#))
        XCTAssertEqual(parent.sessionState, .quiet)

        // Test alert from baby propagates over sealed channel to parent.
        baby.triggerTestAlert()
        try? await Task.sleep(for: .milliseconds(25))
        for f in await babySocket.drainSealed() {
            parent.handleSignalEvent(SignalEvent(type: f.type, from: babyId, to: f.to, box: f.box, rawText: #"{"t":"\#(f.type)"}"#))
        }
        XCTAssertEqual(parent.sessionState, .alert)
        XCTAssertTrue(parent.isTestAlert)

        // Parent night light command updates baby.
        parent.setNightLight(on: true, level: 0.6, torch: false)
        try? await Task.sleep(for: .milliseconds(25))
        for f in await parentSocket.drainSealed() {
            baby.handleSignalEvent(SignalEvent(type: f.type, from: parentId, to: f.to, box: f.box, rawText: #"{"t":"\#(f.type)"}"#))
        }
        XCTAssertTrue(baby.settings.nightLightOn)
        XCTAssertEqual(baby.settings.nightLightLevel, 0.6, accuracy: 0.01)

        // unpairParentPhone calls removeDevice with stored device ID from welcome.
        baby.pairedParentNames = ["Parent"]
        baby.unpairParentPhone(at: 0)
        try? await Task.sleep(for: .milliseconds(30))
        XCTAssertEqual(babyApi.lastRemovedTarget, parentId)
        XCTAssertNil(baby.activeRoomId, "Unpairing the last parent phone must clear activeRoomId")
    }

    func testUnpairAllAndLastParentClearsActiveRoomIdAndMintsFreshRoom() async {
        let api = MockSignalApiClient()
        let socket = MockSignalSocket()
        let baby = AppModel(
            apiClient: api,
            signalClient: socket,
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: "baby-unpair-1",
            deviceName: "Nursery"
        )
        baby.role = .baby
        await baby.ensureRoomInvite()
        let firstRoomId = baby.activeRoomId
        XCTAssertNotNil(firstRoomId)

        baby.pairedParentNames = ["Parent A", "Parent B"]
        baby.pairedParentDeviceIds = ["Parent A": "p-a", "Parent B": "p-b"]
        baby.unpairParentPhone(at: 0)
        XCTAssertEqual(baby.activeRoomId, firstRoomId, "Unpairing one of multiple parents must keep activeRoomId")

        baby.unpairParentPhone(at: 0)
        XCTAssertNil(baby.activeRoomId, "Unpairing the last parent must clear activeRoomId")
        try? await Task.sleep(for: .milliseconds(30))
        XCTAssertEqual(api.lastRemovedRoomId, firstRoomId)

        await baby.ensureRoomInvite()
        let secondRoomId = baby.activeRoomId
        XCTAssertNotNil(secondRoomId)
        XCTAssertNotEqual(secondRoomId, firstRoomId, "Next pairing flow must mint a fresh roomId")

        baby.pairedParentNames = ["Parent C"]
        baby.pairedParentDeviceIds = ["Parent C": "p-c"]
        baby.unpairAllParentPhones()
        XCTAssertNil(baby.activeRoomId, "unpairAllParentPhones must clear activeRoomId")
        try? await Task.sleep(for: .milliseconds(30))
        XCTAssertEqual(api.lastRemovedRoomId, secondRoomId)

        await baby.ensureRoomInvite()
        XCTAssertNotNil(baby.activeRoomId)
        XCTAssertNotEqual(baby.activeRoomId, secondRoomId)
    }

    func testLinkLostTaskRearmsAfterSnoozeAndAfterFirstFire() async {
        let roomId = Base64Url.encode(Data(repeating: 0xCD, count: 16))
        let pairKey = Data(repeating: 0xEF, count: 32)
        let model = AppModel(
            apiClient: MockSignalApiClient(),
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: "parent-link-1",
            deviceName: "Parent"
        )
        model.role = .parent
        model.activeRoomId = roomId
        model.babyPhones = [BabyPhoneEntry(roomId: roomId, name: "Crib", status: .listening, pairKey: pairKey)]
        model.settings.linkAlarmEnabled = true
        model.linkLostAfterMs = 40
        model.snoozeMinuteSeconds = 0.08 // 80ms per "minute"
        model.startMonitoring()

        // Establish connection first so link-drop monitoring activates.
        model.handleSignalEvent(SignalEvent(
            type: "devices",
            rawText: #"{"t":"devices","devices":[{"id":"baby-1","role":"baby","name":"Crib","online":true,"listening":true}]}"#
        ))
        XCTAssertFalse(model.linkLostAlarmActive)

        // Drop link -> alarm fires after ~40ms and clears linkLostTask.
        model.handleSignalEvent(SignalEvent(
            type: "presence",
            rawText: #"{"t":"presence","id":"baby-1","online":false,"listening":false}"#
        ))
        try? await Task.sleep(for: .milliseconds(90))
        XCTAssertTrue(model.linkLostAlarmActive, "Link lost alarm should fire on initial drop")

        // Snooze clears the active alarm and cancels any pending linkLostTask;
        // once snooze expires while link is still dropped, linkLostTask must re-arm and fire again.
        model.snoozeAlerts(minutes: 1)
        XCTAssertFalse(model.linkLostAlarmActive)
        XCTAssertTrue(model.isSnoozed)
        try? await Task.sleep(for: .milliseconds(40))
        XCTAssertFalse(model.linkLostAlarmActive, "Alarm must stay suppressed while snoozed")

        // Wait for 80ms snooze expiry + 40ms linkLost delay + margin.
        try? await Task.sleep(for: .milliseconds(160))
        XCTAssertFalse(model.isSnoozed)
        XCTAssertTrue(model.linkLostAlarmActive, "Link lost alarm must re-arm and fire after snooze expires if link is still dropped")

        // Snooze while pending, then cancelSnooze() early -> must re-arm immediately and fire.
        model.snoozeAlerts(minutes: 5)
        XCTAssertFalse(model.linkLostAlarmActive)
        model.cancelSnooze()
        try? await Task.sleep(for: .milliseconds(90))
        XCTAssertTrue(model.linkLostAlarmActive, "Link lost alarm must re-arm after manual cancelSnooze while link is dropped")
        model.stopSession()
    }

    func testApprovalPollingContinuesUntilDevicePresentAndTimesOutWithError() async {
        let roomId = Base64Url.encode(Data(repeating: 0x33, count: 16))
        let invite = PairingInvite.create(roomId: roomId)
        let parentId = "parent-poll-1"

        // Case 1: first poll returns pending:false without our device -> must continue and approve on second poll.
        let apiContinue = MockSignalApiClient()
        apiContinue.listDevicesResponses = [
            .success(DevicesResponse(devices: [], pending: false)),
            .success(DevicesResponse(
                devices: [
                    RoomDevice(id: parentId, role: .parent, name: "Parent", online: true, listening: false)
                ],
                pending: false
            )),
        ]
        let modelContinue = AppModel(
            apiClient: apiContinue,
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: parentId,
            deviceName: "Parent"
        )
        modelContinue.role = .parent
        modelContinue.setupStep = .parentScan
        modelContinue.approvalPollInterval = .milliseconds(15)
        modelContinue.approvalPollMaxIterations = 5

        let joined1 = await modelContinue.submitPairingPayload(invite.payload)
        XCTAssertTrue(joined1)
        try? await Task.sleep(for: .milliseconds(120))
        XCTAssertNil(modelContinue.waitingForApprovalCheck, "Polling should continue past empty devices list and complete on approval")
        XCTAssertNil(modelContinue.setupStep)
        XCTAssertNil(modelContinue.pairingError)

        // Case 2: polling loop expires without approval -> sets pairingError and resets setupStep to .parentScan.
        let apiTimeout = MockSignalApiClient()
        apiTimeout.listDevicesResponses = [
            .success(DevicesResponse(devices: [], pending: true)),
            .success(DevicesResponse(devices: [], pending: false)),
        ]
        let modelTimeout = AppModel(
            apiClient: apiTimeout,
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: "parent-poll-timeout",
            deviceName: "Parent"
        )
        modelTimeout.role = .parent
        modelTimeout.setupStep = .parentScan
        modelTimeout.approvalPollInterval = .milliseconds(10)
        modelTimeout.approvalPollMaxIterations = 2

        let joined2 = await modelTimeout.submitPairingPayload(invite.payload)
        XCTAssertTrue(joined2)
        try? await Task.sleep(for: .milliseconds(100))
        XCTAssertNil(modelTimeout.waitingForApprovalCheck)
        XCTAssertEqual(modelTimeout.pairingError, L10n.tr("err_not_approved"))
        XCTAssertEqual(modelTimeout.setupStep, .parentScan)
        XCTAssertTrue(modelTimeout.babyPhones.isEmpty)
    }

    func testDismissPairingSheetCancelsPendingJoinWithoutOrphanRoom() async {
        let existingRoom = Base64Url.encode(Data(repeating: 0x10, count: 16))
        let newRoom = Base64Url.encode(Data(repeating: 0x20, count: 16))
        let invite = PairingInvite.create(roomId: newRoom)
        let api = MockSignalApiClient()
        let model = AppModel(
            apiClient: api,
            signalClient: MockSignalSocket(),
            sessionStore: PersistedSessionStore.inMemory(),
            keyStore: MockDeviceKey(),
            deviceId: "parent-dismiss-1",
            deviceName: "Parent"
        )
        model.role = .parent
        model.babyPhones = [BabyPhoneEntry(roomId: existingRoom, name: "Existing", status: .listening, pairKey: Data(repeating: 1, count: 32))]
        model.activeRoomId = existingRoom
        model.showPairing = true
        model.approvalPollInterval = .seconds(10)

        let ok = await model.submitPairingPayload(invite.payload)
        XCTAssertTrue(ok)
        XCTAssertNotNil(model.waitingForApprovalCheck)
        XCTAssertEqual(model.babyPhones.count, 2)

        model.dismissPairingSheet()
        XCTAssertFalse(model.showPairing)
        XCTAssertNil(model.waitingForApprovalCheck)
        XCTAssertEqual(model.babyPhones.map(\.roomId), [existingRoom])
        XCTAssertEqual(model.activeRoomId, existingRoom)
        try? await Task.sleep(for: .milliseconds(30))
        XCTAssertEqual(api.lastRemovedRoomId, newRoom)
    }
}
