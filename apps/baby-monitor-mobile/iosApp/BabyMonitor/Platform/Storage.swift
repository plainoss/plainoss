import BabyMonitorCore
import Foundation
import Security

/// Minimal key-value storage abstraction shared by UserDefaults, Keychain, and test doubles.
protocol KeyValueStore: Sendable {
    func get(key: String) -> String?
    func put(key: String, value: String)
    func remove(key: String)
}

/// Plain settings and non-secret session metadata stored in `UserDefaults`.
final class UserDefaultsStore: KeyValueStore, @unchecked Sendable {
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

/// In-memory key-value store for deterministic unit tests and SwiftUI previews.
final class InMemoryKeyValueStore: KeyValueStore, @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String: String] = [:]

    func get(key: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        return values[key]
    }

    func put(key: String, value: String) {
        lock.lock()
        defer { lock.unlock() }
        values[key] = value
    }

    func remove(key: String) {
        lock.lock()
        defer { lock.unlock() }
        values.removeValue(forKey: key)
    }
}

/// Secrets (pairing keys, invite secrets, APNs tokens): generic passwords in the Keychain,
/// readable after the first unlock so reconnects while locked still work, never synced.
final class KeychainStore: KeyValueStore, @unchecked Sendable {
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
            if status != errSecItemNotFound {
                AppLog.app.error("Keychain read \(key, privacy: .public) failed: \(status)")
            }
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
        if status != errSecSuccess {
            AppLog.app.error("Keychain write \(key, privacy: .public) failed: \(status)")
        }
    }

    func remove(key: String) {
        let status = SecItemDelete(query(key) as CFDictionary)
        if status != errSecSuccess && status != errSecItemNotFound {
            AppLog.app.error("Keychain delete \(key, privacy: .public) failed: \(status)")
        }
    }
}

/// Persisted snapshot of non-secret metadata for a paired baby phone.
struct StoredBabyPhone: Codable, Equatable, Sendable {
    let roomId: String
    let name: String
    let status: BabyPhoneStatusKind
    let lastSeenMs: Int64?
}

/// Coordinates UserDefaults (settings, role, activeRoomId, phone list) and Keychain (pair keys, invite secret, APNs token).
final class PersistedSessionStore: @unchecked Sendable {
    private let defaults: any KeyValueStore
    private let secrets: any KeyValueStore
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()

    private enum Key {
        static let role = "role"
        static let settings = "settings"
        static let activeRoomId = "activeRoomId"
        static let babyPhones = "babyPhones"
        static let pairedParentNames = "pairedParentNames"
        static let activeInvite = "activeInvite"
        static let apnsTokenHex = "apnsTokenHex"
        static let pairingCode = "pairingCode"
        static let inviteExpiresAt = "inviteExpiresAt"
        static let notificationPrompted = "notificationPrompted"
        static func pairKey(_ roomId: String) -> String { "pairKey.\(roomId)" }
    }

    init(
        defaults: any KeyValueStore = UserDefaultsStore(),
        secrets: any KeyValueStore = KeychainStore()
    ) {
        self.defaults = defaults
        self.secrets = secrets
    }

    static func inMemory() -> PersistedSessionStore {
        PersistedSessionStore(defaults: InMemoryKeyValueStore(), secrets: InMemoryKeyValueStore())
    }

    func loadRole() -> AppRole? {
        guard let raw = defaults.get(key: Key.role) else { return nil }
        return AppRole(rawValue: raw)
    }

    func saveRole(_ role: AppRole?) {
        if let role {
            defaults.put(key: Key.role, value: role.rawValue)
        } else {
            defaults.remove(key: Key.role)
        }
    }

    func loadSettings() -> AppSettings {
        guard let raw = defaults.get(key: Key.settings),
              let data = raw.data(using: .utf8),
              let decoded = try? decoder.decode(AppSettings.self, from: data) else {
            return AppSettings()
        }
        return decoded
    }

    func saveSettings(_ settings: AppSettings) {
        guard let data = try? encoder.encode(settings),
              let raw = String(data: data, encoding: .utf8) else { return }
        defaults.put(key: Key.settings, value: raw)
    }

    func loadActiveRoomId() -> String? {
        defaults.get(key: Key.activeRoomId)
    }

    func saveActiveRoomId(_ roomId: String?) {
        if let roomId, !roomId.isEmpty {
            defaults.put(key: Key.activeRoomId, value: roomId)
        } else {
            defaults.remove(key: Key.activeRoomId)
        }
    }

    func loadApnsTokenHex() -> String? {
        secrets.get(key: Key.apnsTokenHex)
    }

    func saveApnsTokenHex(_ tokenHex: String?) {
        if let tokenHex, !tokenHex.isEmpty {
            secrets.put(key: Key.apnsTokenHex, value: tokenHex)
        } else {
            secrets.remove(key: Key.apnsTokenHex)
        }
    }

    func loadActiveInvite() -> PairingInvite? {
        guard let raw = secrets.get(key: Key.activeInvite) else { return nil }
        return PairingInvite.parse(raw)
    }

    func saveActiveInvite(_ invite: PairingInvite?) {
        if let invite {
            secrets.put(key: Key.activeInvite, value: invite.payload)
        } else {
            secrets.remove(key: Key.activeInvite)
        }
    }

    func loadPairingCode() -> String {
        defaults.get(key: Key.pairingCode) ?? ""
    }

    func savePairingCode(_ code: String) {
        if code.isEmpty {
            defaults.remove(key: Key.pairingCode)
        } else {
            defaults.put(key: Key.pairingCode, value: code)
        }
    }

    func loadInviteExpiresAt() -> Int64? {
        guard let raw = defaults.get(key: Key.inviteExpiresAt) else { return nil }
        return Int64(raw)
    }

    func saveInviteExpiresAt(_ expiresAt: Int64?) {
        if let expiresAt {
            defaults.put(key: Key.inviteExpiresAt, value: String(expiresAt))
        } else {
            defaults.remove(key: Key.inviteExpiresAt)
        }
    }

    func loadPairedParentNames() -> [String] {
        guard let raw = defaults.get(key: Key.pairedParentNames),
              let data = raw.data(using: .utf8),
              let decoded = try? decoder.decode([String].self, from: data) else {
            return []
        }
        return decoded
    }

    func savePairedParentNames(_ names: [String]) {
        guard let data = try? encoder.encode(names),
              let raw = String(data: data, encoding: .utf8) else { return }
        defaults.put(key: Key.pairedParentNames, value: raw)
    }

    func loadNotificationPrompted() -> Bool {
        defaults.get(key: Key.notificationPrompted) == "1"
    }

    func saveNotificationPrompted(_ prompted: Bool) {
        if prompted {
            defaults.put(key: Key.notificationPrompted, value: "1")
        } else {
            defaults.remove(key: Key.notificationPrompted)
        }
    }

    func loadBabyPhones() -> [BabyPhoneEntry] {
        guard let raw = defaults.get(key: Key.babyPhones),
              let data = raw.data(using: .utf8),
              let stored = try? decoder.decode([StoredBabyPhone].self, from: data) else {
            return []
        }
        return stored.compactMap { item in
            guard let encodedKey = secrets.get(key: Key.pairKey(item.roomId)),
                  let keyData = Base64Url.decode(encodedKey),
                  !keyData.isEmpty else {
                return nil
            }
            return BabyPhoneEntry(
                roomId: item.roomId,
                name: item.name,
                status: item.status,
                lastSeenMs: item.lastSeenMs,
                pairKey: keyData
            )
        }
    }

    func saveBabyPhones(_ entries: [BabyPhoneEntry]) {
        let existing = defaults.get(key: Key.babyPhones)
            .flatMap { $0.data(using: .utf8) }
            .flatMap { try? decoder.decode([StoredBabyPhone].self, from: $0) } ?? []
        let keptIds = Set(entries.map(\.roomId))
        for old in existing where !keptIds.contains(old.roomId) {
            secrets.remove(key: Key.pairKey(old.roomId))
        }

        let stored = entries.map { entry -> StoredBabyPhone in
            secrets.put(key: Key.pairKey(entry.roomId), value: Base64Url.encode(entry.pairKey))
            return StoredBabyPhone(
                roomId: entry.roomId,
                name: entry.name,
                status: entry.status,
                lastSeenMs: entry.lastSeenMs
            )
        }
        guard let data = try? encoder.encode(stored),
              let raw = String(data: data, encoding: .utf8) else { return }
        defaults.put(key: Key.babyPhones, value: raw)
    }
}
