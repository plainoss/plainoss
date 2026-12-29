import BabyMonitorCore
import CryptoKit
import Foundation

#if DEBUG
private struct UiTestDeviceKey: DeviceKey {
    let publicKey: String = Base64Url.encode(Data([0x04] + Array(repeating: 0x11, count: 64)))

    func sign(_ message: String) throws -> String {
        Base64Url.encode(Data(repeating: 0x22, count: 64))
    }
}

private struct UiTestSignalApi: SignalApiServing {
    func createRoom(
        roomId: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        claimToken: String,
        nowMs: Int64
    ) async throws -> CreateRoomResponse {
        CreateRoomResponse(roomId: roomId, expiresAt: nowMs + 600_000)
    }

    func issueCode(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        secret: String,
        nowMs: Int64
    ) async throws -> IssueCodeResponse {
        IssueCodeResponse(code: "482913", expiresAt: nowMs + 600_000)
    }

    func claimCode(code: String) async throws -> ClaimCodeResponse {
        throw SignalApiError.httpStatus(404, #"{"error":"not_found","message":"unknown code"}"#)
    }

    func joinRoom(
        roomId: String,
        claimToken: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        proof: String,
        nowMs: Int64
    ) async throws -> JoinResponse {
        JoinResponse(pending: true, expiresAt: nowMs + 600_000)
    }

    func approveDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        targetPub: String,
        nowMs: Int64
    ) async throws -> DevicesResponse {
        DevicesResponse(devices: [])
    }

    func removeDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        nowMs: Int64
    ) async throws {}

    func listDevices(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        nowMs: Int64
    ) async throws -> DevicesResponse {
        DevicesResponse(devices: [
            RoomDevice(id: "baby-uitest", role: .baby, name: "Nursery iPhone", online: true, listening: true),
        ])
    }

    func registerPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        tokenHex: String,
        sandbox: Bool,
        nowMs: Int64
    ) async throws {}

    func clearPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        nowMs: Int64
    ) async throws {}
}

private actor UiTestSignalSocket: SignalSocketServing {
    private(set) var isConnected = false
    private var onStateChange: (@Sendable (Bool) -> Void)?

    func connect(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        listening: Bool,
        onEvent: @escaping @Sendable (SignalEvent) -> Void,
        onStateChange: @escaping @Sendable (Bool) -> Void
    ) throws {
        self.onStateChange = onStateChange
        isConnected = true
        onStateChange(true)
        let welcome = #"{"t":"welcome","you":"\#(deviceId)","devices":[{"id":"baby-uitest","role":"baby","name":"Nursery iPhone","online":true,"listening":true}],"pending":[]}"#
        onEvent(SignalEvent(type: "welcome", rawText: welcome))
    }

    func sendSealed(type: String, to peerId: String, box: String) async throws {}
    func sendCheck() async {}
    func sendLeave() async {}

    func disconnect() {
        isConnected = false
        onStateChange?(false)
    }
}
#endif

extension AppModel {
    @MainActor
    static func makeForLaunch() -> AppModel {
#if DEBUG
        let args = ProcessInfo.processInfo.arguments
        guard args.contains("--uitest") else {
            return AppModel()
        }
        let store = PersistedSessionStore.inMemory()
        if args.contains("--uitest-seeded") {
            let roomId = Base64Url.encode(Data(repeating: 0xAA, count: 16))
            store.savePairedParentNames(["Mom iPhone"])
            store.saveBabyPhones([
                BabyPhoneEntry(
                    roomId: roomId,
                    name: "Nursery iPhone",
                    status: .listening,
                    pairKey: Data(repeating: 1, count: 32)
                ),
            ])
            store.saveActiveRoomId(roomId)
            store.saveNotificationPrompted(true)
        }
        return AppModel(
            uiTestMode: true,
            apiClient: UiTestSignalApi(),
            signalClient: UiTestSignalSocket(),
            sessionStore: store,
            keyStore: UiTestDeviceKey(),
            deviceId: "uitest-device-id",
            deviceName: "UI Test iPhone"
        )
#else
        return AppModel()
#endif
    }
}
