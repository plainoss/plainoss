import Foundation
import ImageIO
import UIKit
import ArRulerCore

/// Preferences in UserDefaults with the Android store's exact keys, and history JSON + JPEG photos
/// in Application Support (excluded from backups).
public final class MeasurementStore: @unchecked Sendable {
    public static let maxRecords = 200
    public static let defaultRecords = 20
    public static let historyLimits = [20, 50, 100, 200]

    private static let keyUnit = "unit"
    private static let keyAngleUnit = "angle_unit"
    private static let keyHistoryLimit = "history_limit"
    private static let keyPermissionAsked = "permission_asked"
    private static let keyLegacyHistory = "history"
    private static let historyFile = "history.json"

    private let defaults: UserDefaults
    private let photoDirectory: URL
    private let lock = NSRecursiveLock()
    private let fm = FileManager.default

    public init(
        defaults: UserDefaults = .standard,
        photoDirectory: URL? = nil
    ) {
        self.defaults = defaults
        self.photoDirectory = photoDirectory ?? Self.defaultPhotoDirectory()
        lock.withLock {
            cleanupPhotos(keeping: readHistoryUnlocked())
        }
    }

    public var needsHistoryLimitChoice: Bool {
        defaults.object(forKey: Self.keyHistoryLimit) == nil && loadHistory().count > Self.defaultRecords
    }

    public var historyLimit: Int {
        let value = defaults.integer(forKey: Self.keyHistoryLimit)
        return Self.historyLimits.contains(value) ? value : Self.defaultRecords
    }

    public var unit: DistanceUnit {
        get {
            guard let raw = defaults.string(forKey: Self.keyUnit),
                  let parsed = DistanceUnit(rawValue: raw) else {
                return .meters
            }
            return parsed
        }
        set {
            defaults.set(newValue.rawValue, forKey: Self.keyUnit)
        }
    }

    public var angleUnit: AngleUnit {
        get {
            guard let raw = defaults.string(forKey: Self.keyAngleUnit),
                  let parsed = AngleUnit(rawValue: raw) else {
                return .degrees
            }
            return parsed
        }
        set {
            defaults.set(newValue.rawValue, forKey: Self.keyAngleUnit)
        }
    }

    public var permissionAsked: Bool {
        get { defaults.bool(forKey: Self.keyPermissionAsked) }
        set { defaults.set(newValue, forKey: Self.keyPermissionAsked) }
    }

    public func loadHistory() -> [MeasurementRecord] {
        lock.withLock { readHistoryUnlocked() }
    }

    @discardableResult
    public func saveHistory(_ records: [MeasurementRecord], limit: Int? = nil) throws -> [MeasurementRecord] {
        try lock.withLock {
            if let limit {
                precondition(Self.historyLimits.contains(limit), "Invalid history limit")
            }
            let preserveLegacy = limit == nil && defaults.object(forKey: Self.keyHistoryLimit) == nil && readHistoryUnlocked().count > Self.defaultRecords
            let cap = preserveLegacy ? Self.maxRecords : (limit ?? historyLimit)
            let retained = Array(records.prefix(cap))
            try writeHistoryFile(encode(retained))
            if !preserveLegacy {
                defaults.set(limit ?? historyLimit, forKey: Self.keyHistoryLimit)
            }
            cleanupPhotos(keeping: retained)
            return retained
        }
    }

    @discardableResult
    public func saveMeasurement(
        record: MeasurementRecord,
        jpegData: Data?,
        history: [MeasurementRecord],
        limit: Int
    ) throws -> [MeasurementRecord] {
        try lock.withLock {
            precondition(record.hasPhoto == (jpegData != nil), "hasPhoto mismatch")
            do {
                if let jpegData {
                    try writePhoto(id: record.id, data: jpegData)
                }
                return try saveHistory([record] + history, limit: limit)
            } catch {
                if jpegData != nil {
                    if let url = try? photoURL(for: record.id) {
                        try? fm.removeItem(at: url)
                    }
                }
                throw error
            }
        }
    }

    public func loadPhotoData(id: String) -> Data? {
        lock.withLock {
            guard let url = try? photoURL(for: id),
                  let data = try? Data(contentsOf: url),
                  !data.isEmpty else {
                return nil
            }
            return data
        }
    }

    public func loadPhotoImage(id: String, maxSize: CGFloat = 1200) -> UIImage? {
        guard let data = loadPhotoData(id: id) else { return nil }
        if maxSize > 0,
           let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) {
            let options: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceShouldCacheImmediately: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: Int(maxSize.rounded(.up)),
            ]
            if let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) {
                return UIImage(cgImage: cgImage)
            }
        }
        return UIImage(data: data)
    }

    // MARK: - Private

    private static func defaultPhotoDirectory() -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        return base.appendingPathComponent("ar-ruler-measurements", isDirectory: true)
    }

    private func ensureStorageDirectory() throws {
        if !fm.fileExists(atPath: photoDirectory.path) {
            try fm.createDirectory(at: photoDirectory, withIntermediateDirectories: true)
        }
        var url = photoDirectory
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }

    private var historyURL: URL {
        photoDirectory.appendingPathComponent(Self.historyFile)
    }

    private func photoURL(for id: String) throws -> URL {
        guard Self.isValidId(id) else {
            throw NSError(domain: "MeasurementStore", code: 1, userInfo: [NSLocalizedDescriptionKey: "Invalid measurement ID"])
        }
        return photoDirectory.appendingPathComponent("\(id).jpg")
    }

    private static func isValidId(_ id: String) -> Bool {
        !id.isEmpty && id.unicodeScalars.allSatisfy { scalar in
            (scalar.value >= 48 && scalar.value <= 57) // 0-9
                || (scalar.value >= 65 && scalar.value <= 90) // A-Z
                || (scalar.value >= 97 && scalar.value <= 122) // a-z
                || scalar.value == 45 // -
        }
    }

    private func writePhoto(id: String, data: Data) throws {
        try ensureStorageDirectory()
        let url = try photoURL(for: id)
        try data.write(to: url, options: .atomic)
    }

    private func writeHistoryFile(_ data: Data) throws {
        try ensureStorageDirectory()
        try data.write(to: historyURL, options: .atomic)
    }

    private func cleanupPhotos(keeping records: [MeasurementRecord]) {
        guard let names = try? fm.contentsOfDirectory(atPath: photoDirectory.path) else { return }
        let referenced = Set(records.filter(\.hasPhoto).map { "\($0.id).jpg" })
        for name in names where name != Self.historyFile && !referenced.contains(name) {
            try? fm.removeItem(at: photoDirectory.appendingPathComponent(name))
        }
    }

    private func readHistoryData() -> Data? {
        if fm.fileExists(atPath: historyURL.path) {
            return try? Data(contentsOf: historyURL)
        }
        if let legacy = defaults.string(forKey: Self.keyLegacyHistory),
           let data = legacy.data(using: .utf8) {
            try? writeHistoryFile(data)
            defaults.removeObject(forKey: Self.keyLegacyHistory)
            return data
        }
        return nil
    }

    private func readHistoryUnlocked() -> [MeasurementRecord] {
        guard let data = readHistoryData(),
              let rawArray = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            return []
        }
        var records: [MeasurementRecord] = []
        for item in rawArray {
            guard let id = item["id"] as? String,
                  Self.isValidId(id),
                  let tsNumber = item["timestamp"] as? NSNumber,
                  let modeRaw = item["mode"] as? String,
                  let mode = MeasurementMode(rawValue: modeRaw),
                  let valueNumber = item["value"] as? NSNumber,
                  let rawPoints = item["points"] as? [[NSNumber]] else {
                continue
            }
            let points = rawPoints.compactMap { arr -> Point3D? in
                guard arr.count >= 3 else { return nil }
                let pt = Point3D(x: arr[0].doubleValue, y: arr[1].doubleValue, z: arr[2].doubleValue)
                return pt.isFinite ? pt : nil
            }
            guard points.count == rawPoints.count else { continue }
            let unit = (item["unit"] as? String).flatMap(DistanceUnit.init(rawValue:)) ?? .meters
            let angleUnit = (item["angleUnit"] as? String).flatMap(AngleUnit.init(rawValue:)) ?? .degrees
            let label = item["label"] as? String ?? ""
            let storedHasPhoto = item["hasPhoto"] as? Bool ?? false
            let hasPhoto = storedHasPhoto && ((try? photoURL(for: id)).map { fm.fileExists(atPath: $0.path) } ?? false)
            records.append(
                MeasurementRecord(
                    id: id,
                    timestamp: tsNumber.int64Value,
                    mode: mode,
                    value: valueNumber.doubleValue,
                    unit: unit,
                    angleUnit: angleUnit,
                    points: points,
                    label: label,
                    hasPhoto: hasPhoto
                )
            )
            if records.count >= Self.maxRecords { break }
        }
        return records
    }

    private func encode(_ records: [MeasurementRecord]) throws -> Data {
        let array: [[String: Any]] = records.map { record in
            [
                "id": record.id,
                "timestamp": record.timestamp,
                "mode": record.mode.rawValue,
                "value": record.value,
                "unit": record.unit.rawValue,
                "angleUnit": record.angleUnit.rawValue,
                "label": record.label,
                "hasPhoto": record.hasPhoto,
                "points": record.points.map { [$0.x, $0.y, $0.z] },
            ]
        }
        return try JSONSerialization.data(withJSONObject: array, options: [])
    }
}
