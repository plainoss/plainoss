import BabyMonitorShared
import Foundation
import Security

/**
 * The install's ECDSA P-256 signing key. Lives in the Secure Enclave when the device has one (the private key
 * never leaves it), otherwise as a software key in the Keychain (the simulator). Either way it is available
 * after the first unlock, so a locked phone can still reconnect overnight, and it never leaves this device.
 */
final class KeychainDeviceKeyStore: NSObject, DeviceKeyStore {
    private let tag: Data
    private let lock = NSLock()
    private var cached: SecKeyDeviceKey?

    init(tag: String = "app.plainoss.babymonitor.devicekey") {
        self.tag = Data(tag.utf8)
    }

    func getOrCreate() -> DeviceKey {
        lock.lock()
        defer { lock.unlock() }
        if let cached { return cached }
        let key = (try? load()) ?? create()
        let wrapped = SecKeyDeviceKey(privateKey: key)
        cached = wrapped
        return wrapped
    }

    func delete() {
        lock.lock()
        defer { lock.unlock() }
        cached = nil
        let query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: tag,
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
        ]
        SecItemDelete(query as CFDictionary)
    }

    private func load() throws -> SecKey? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: tag,
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeyClass as String: kSecAttrKeyClassPrivate,
            kSecReturnRef as String: true,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess, let item else { return nil }
        return (item as! SecKey)
    }

    private func create() -> SecKey {
        if Self.hasSecureEnclave, let key = createKey(secureEnclave: true) { return key }
        if let key = createKey(secureEnclave: false) { return key }
        if let ephemeral = createEphemeralKey() { return ephemeral }
        fatalError("Could not create the device key")
    }

    private func createEphemeralKey() -> SecKey? {
        var error: Unmanaged<CFError>?
        let attrs: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
        ]
        return SecKeyCreateRandomKey(attrs as CFDictionary, &error)
    }

    private func createKey(secureEnclave: Bool) -> SecKey? {
        var error: Unmanaged<CFError>?
        guard let access = SecAccessControlCreateWithFlags(
            nil, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            secureEnclave ? .privateKeyUsage : [], &error
        ) else {
            Log.storage.error("Access control failed: \(String(describing: error?.takeRetainedValue()))")
            return nil
        }
        var attributes: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrApplicationTag as String: tag,
                kSecAttrAccessControl as String: access,
            ] as [String: Any],
        ]
        if secureEnclave { attributes[kSecAttrTokenID as String] = kSecAttrTokenIDSecureEnclave }
        guard let key = SecKeyCreateRandomKey(attributes as CFDictionary, &error) else {
            Log.storage.error("Key creation (enclave: \(secureEnclave)) failed: \(String(describing: error?.takeRetainedValue()))")
            return nil
        }
        Log.storage.info("Created device key (Secure Enclave: \(secureEnclave))")
        return key
    }

    private static var hasSecureEnclave: Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        return true
        #endif
    }
}

/** A [DeviceKey] backed by a SecKey: P1363 signatures and the raw uncompressed public point, both base64url. */
final class SecKeyDeviceKey: NSObject, DeviceKey {
    let privateKey: SecKey
    let publicSecKey: SecKey
    let publicKey: String

    init(privateKey: SecKey) {
        self.privateKey = privateKey
        guard let pub = SecKeyCopyPublicKey(privateKey),
              let raw = SecKeyCopyExternalRepresentation(pub, nil) as Data? else {
            fatalError("Could not read the device public key")
        }
        precondition(raw.count == 65 && raw.first == 0x04, "unexpected public key encoding")
        publicSecKey = pub
        publicKey = IosKeys.shared.b64u(data: raw)
    }

    func sign(message: String) -> String {
        var error: Unmanaged<CFError>?
        guard let der = SecKeyCreateSignature(
            privateKey, .ecdsaSignatureMessageX962SHA256, Data(message.utf8) as CFData, &error
        ) as Data? else {
            // Only fails if the key became unusable; the server then rejects the request and the UI reports it.
            Log.storage.error("Signing failed: \(String(describing: error?.takeRetainedValue()))")
            return ""
        }
        return IosKeys.shared.p1363B64u(derSignature: der)
    }
}
