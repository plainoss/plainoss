import BabyMonitorShared
import Foundation
import Security

/** Plain settings and the night log: UserDefaults. */
final class UserDefaultsStore: NSObject, KeyValueStore {
    private let defaults: UserDefaults
    private let prefix: String

    init(defaults: UserDefaults = .standard, prefix: String = "bm.") {
        self.defaults = defaults
        self.prefix = prefix
    }

    func get(key: String) -> String? { defaults.string(forKey: prefix + key) }
    func put(key: String, value: String) { defaults.set(value, forKey: prefix + key) }
    func remove(key: String) { defaults.removeObject(forKey: prefix + key) }
}

/**
 * Secrets (pairing keys): generic passwords in the Keychain, readable after the first unlock so a session that
 * reconnects with the phone locked still works, and never synced or restored to another device.
 */
final class KeychainStore: NSObject, KeyValueStore {
    private let service: String

    init(service: String = "app.plainoss.babymonitor.secure") {
        self.service = service
    }

    private func query(_ key: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
    }

    func get(key: String) -> String? {
        var q = query(key)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        let status = SecItemCopyMatching(q as CFDictionary, &out)
        guard status == errSecSuccess, let data = out as? Data else {
            if status != errSecItemNotFound { Log.storage.error("Keychain read \(key, privacy: .public) failed: \(status)") }
            return nil
        }
        return String(data: data, encoding: .utf8)
    }

    func put(key: String, value: String) {
        let data = Data(value.utf8)
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(query(key) as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var add = query(key)
            add.merge(attributes) { $1 }
            status = SecItemAdd(add as CFDictionary, nil)
        }
        if status != errSecSuccess { Log.storage.error("Keychain write \(key, privacy: .public) failed: \(status)") }
    }

    func remove(key: String) {
        let status = SecItemDelete(query(key) as CFDictionary)
        if status != errSecSuccess && status != errSecItemNotFound {
            Log.storage.error("Keychain delete \(key, privacy: .public) failed: \(status)")
        }
    }
}
