import BabyMonitorCore
import CryptoKit
import Foundation
import Security

/// Device identity P-256 key (Secure Enclave on device, Keychain software key on simulator)
/// and Keychain secret storage (`AfterFirstUnlockThisDeviceOnly`).
final class DeviceKeyStore: DeviceKey, @unchecked Sendable {
    private static let keyTag = "app.plainoss.babymonitor.devicekey"
    private static let deviceIdAccount = "app.plainoss.babymonitor.deviceId"
    private let lock = NSLock()
    private let softwareKey: P256.Signing.PrivateKey?
    private let secureEnclaveKey: SecureEnclave.P256.Signing.PrivateKey?
    public let publicKey: String

    init() {
        #if targetEnvironment(simulator)
        let loaded = Self.loadOrCreateSoftwareKey()
        self.softwareKey = loaded
        self.secureEnclaveKey = nil
        self.publicKey = Base64Url.encode(loaded.publicKey.x963Representation)
        #else
        if SecureEnclave.isAvailable, let seKey = Self.loadOrCreateSecureEnclaveKey() {
            self.secureEnclaveKey = seKey
            self.softwareKey = nil
            self.publicKey = Base64Url.encode(seKey.publicKey.x963Representation)
        } else {
            let loaded = Self.loadOrCreateSoftwareKey()
            self.softwareKey = loaded
            self.secureEnclaveKey = nil
            self.publicKey = Base64Url.encode(loaded.publicKey.x963Representation)
        }
        #endif
    }

    func sign(_ message: String) throws -> String {
        let data = Data(message.utf8)
        lock.lock()
        defer { lock.unlock() }
        if let seKey = secureEnclaveKey {
            let sig = try seKey.signature(for: data)
            return Base64Url.encode(sig.rawRepresentation)
        }
        let sig = try softwareKey!.signature(for: data)
        return Base64Url.encode(sig.rawRepresentation)
    }

    func deviceId() -> String {
        if let data = Self.readSecret(account: Self.deviceIdAccount),
           let id = String(data: data, encoding: .utf8),
           !id.isEmpty {
            return id
        }
        let newId = Base64Url.encode(DeviceCrypto.randomBytes(16))
        Self.writeSecret(Data(newId.utf8), account: Self.deviceIdAccount)
        return newId
    }

    static func writeSecret(_ data: Data, account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "app.plainoss.babymonitor",
            kSecAttrAccount as String: account,
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var add = query
            add.merge(attributes) { $1 }
            status = SecItemAdd(add as CFDictionary, nil)
        }
        if status != errSecSuccess {
            AppLog.app.error("DeviceKeyStore write \(account, privacy: .public) failed: \(status)")
        }
    }

    static func readSecret(account: String) -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "app.plainoss.babymonitor",
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess else { return nil }
        return result as? Data
    }

    private static func loadOrCreateSoftwareKey() -> P256.Signing.PrivateKey {
        if let data = readSecret(account: keyTag),
           let key = try? P256.Signing.PrivateKey(rawRepresentation: data) {
            return key
        }
        let key = P256.Signing.PrivateKey()
        writeSecret(key.rawRepresentation, account: keyTag)
        return key
    }

    #if !targetEnvironment(simulator)
    private static func loadOrCreateSecureEnclaveKey() -> SecureEnclave.P256.Signing.PrivateKey? {
        if let data = readSecret(account: keyTag + ".se"),
           let key = try? SecureEnclave.P256.Signing.PrivateKey(dataRepresentation: data) {
            return key
        }
        guard let key = try? SecureEnclave.P256.Signing.PrivateKey() else { return nil }
        writeSecret(key.dataRepresentation, account: keyTag + ".se")
        return key
    }
    #endif
}
