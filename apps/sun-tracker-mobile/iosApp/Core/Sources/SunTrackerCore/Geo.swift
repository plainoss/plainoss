import Foundation

private let earthRadiusMeters = 6_371_008.8

public struct GeoPoint: Sendable, Equatable, Hashable {
    public let latitude: Double
    public let longitude: Double

    public init(latitude: Double, longitude: Double) {
        precondition((-90.0...90.0).contains(latitude), "Latitude out of range: \(latitude)")
        precondition((-180.0...180.0).contains(longitude), "Longitude out of range: \(longitude)")
        self.latitude = latitude
        self.longitude = longitude
    }

    public func distanceTo(_ other: GeoPoint) -> Double {
        let dLat = (other.latitude - latitude) * sunRad
        let dLon = (other.longitude - longitude) * sunRad
        let sinLat = sin(dLat / 2.0)
        let sinLon = sin(dLon / 2.0)
        let a = sinLat * sinLat + cos(latitude * sunRad) * cos(other.latitude * sunRad) * sinLon * sinLon
        return 2.0 * earthRadiusMeters * asin(sqrt(clampDouble(a, 0.0, 1.0)))
    }

    public func destination(bearing: Double, meters: Double) -> GeoPoint {
        let delta = meters / earthRadiusMeters
        let theta = bearing * sunRad
        let phi1 = latitude * sunRad
        let lambda1 = longitude * sunRad
        let phi2 = asin(sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta))
        let lambda2 = lambda1 + atan2(sin(theta) * sin(delta) * cos(phi1), cos(delta) - sin(phi1) * sin(phi2))
        let lonRaw = (lambda2 * sunDeg + 540.0).truncatingRemainder(dividingBy: 360.0)
        let lon = (lonRaw < 0 ? lonRaw + 360.0 : lonRaw) - 180.0
        return GeoPoint(latitude: clampDouble(phi2 * sunDeg, -90.0, 90.0), longitude: lon)
    }

    public static func parse(_ text: String) -> GeoPoint? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let separators = CharacterSet(charactersIn: ",; \t\n\r")
        let parts = trimmed.components(separatedBy: separators).filter { !$0.isEmpty }
        guard parts.count == 2,
              let lat = Double(parts[0]),
              let lon = Double(parts[1]),
              lat.isFinite, lon.isFinite,
              (-90.0...90.0).contains(lat),
              (-180.0...180.0).contains(lon) else {
            return nil
        }
        return GeoPoint(latitude: lat, longitude: lon)
    }
}

public enum TimeZoneResolver {
    private struct Entry: Sendable {
        let country: String
        let point: GeoPoint
        let zoneId: String
    }

    private static let entries: [Entry] = ZoneTable.rows.compactMap { row in
        let parts = row.split(separator: ",")
        guard parts.count == 4,
              let lat = Double(parts[1]),
              let lon = Double(parts[2]) else { return nil }
        return Entry(country: String(parts[0]), point: GeoPoint(latitude: lat, longitude: lon), zoneId: String(parts[3]))
    }

    public static func resolve(_ point: GeoPoint, countryCode: String? = nil) -> String {
        let inCountry: [Entry]
        if let cc = countryCode?.uppercased() {
            inCountry = entries.filter { $0.country == cc }
        } else {
            inCountry = []
        }
        if !inCountry.isEmpty && sameClock(inCountry.map(\.zoneId)) {
            return inCountry[0].zoneId
        }
        let candidates = inCountry.isEmpty ? entries : inCountry
        guard let nearest = candidates.min(by: { $0.point.distanceTo(point) < $1.point.distanceTo(point) }) else {
            return "UTC"
        }
        if let primary = entries.first(where: { $0.country == nearest.country }),
           sameClock([primary.zoneId, nearest.zoneId]) {
            return primary.zoneId
        }
        return nearest.zoneId
    }

    private static func sameClock(_ zoneIds: [String]) -> Bool {
        let probes: [Int64] = [1_768_478_400_000, 1_784_116_800_000]
        return probes.allSatisfy { t in
            Set(zoneIds.map { SunCalendar.offsetMinutes(epochMillis: t, zoneId: $0) }).count == 1
        }
    }

    public static func zonesFor(countryCode: String) -> [String] {
        let cc = countryCode.uppercased()
        return entries.filter { $0.country == cc }.map(\.zoneId)
    }
}

/// Offline time-zone lookup from the compact `TZQ1` quadtree map (`tzmap.bin`).
public final class TimeZoneMap: Sendable {
    public enum ParseError: Error, Sendable {
        case invalidMagic
        case truncated
        case unexpectedTileGrid
    }

    public let release: String
    public let zoneIds: [String]
    private let data: [UInt8]
    private let tileDegrees: Int
    private let depth: Int
    private let columns: Int
    private let rows: Int
    private let tileOffsets: [Int]
    private let streamStart: Int

    public init(data rawData: Data) throws {
        let bytes = Array(rawData)
        guard bytes.count > 4,
              bytes[0] == 0x54, bytes[1] == 0x5A, bytes[2] == 0x51, bytes[3] == 0x31 else {
            throw ParseError.invalidMagic
        }
        var pos = 4
        func u8() throws -> Int {
            guard pos < bytes.count else { throw ParseError.truncated }
            defer { pos += 1 }
            return Int(bytes[pos])
        }
        func u16() throws -> Int {
            let hi = try u8()
            let lo = try u8()
            return (hi << 8) | lo
        }
        func u32() throws -> Int {
            let hi = try u16()
            let lo = try u16()
            return (hi << 16) | lo
        }
        func ascii(_ length: Int) throws -> String {
            guard pos + length <= bytes.count else { throw ParseError.truncated }
            let str = String(bytes: bytes[pos..<(pos + length)], encoding: .utf8) ?? ""
            pos += length
            return str
        }

        let relLen = try u8()
        self.release = try ascii(relLen)
        let zoneCount = try u16()
        var zones: [String] = []
        zones.reserveCapacity(zoneCount)
        for _ in 0..<zoneCount {
            let len = try u8()
            zones.append(try ascii(len))
        }
        self.zoneIds = zones
        self.tileDegrees = try u8()
        self.depth = try u8()
        self.columns = try u16()
        self.rows = try u16()
        guard columns * tileDegrees == 360 && rows * tileDegrees == 180 else {
            throw ParseError.unexpectedTileGrid
        }
        var offsets: [Int] = []
        offsets.reserveCapacity(columns * rows)
        for _ in 0..<(columns * rows) {
            offsets.append(try u32())
        }
        self.tileOffsets = offsets
        self.streamStart = pos
        self.data = bytes
    }

    public func zoneAt(_ point: GeoPoint) -> String {
        landZoneAt(point) ?? TimeZoneMap.oceanZone(longitude: point.longitude)
    }

    public func landZoneAt(_ point: GeoPoint) -> String? {
        let size = 1 << depth
        let lon = clampDouble(point.longitude, -180.0, 180.0 - 1e-9)
        let lat = clampDouble(point.latitude, -90.0 + 1e-9, 90.0)
        let col = min(max(Int(floor((lon + 180.0) / Double(tileDegrees))), 0), columns - 1)
        let row = min(max(Int(floor((90.0 - lat) / Double(tileDegrees))), 0), rows - 1)
        let west = -180.0 + Double(col * tileDegrees)
        let north = 90.0 - Double(row * tileDegrees)
        var x = min(max(Int((lon - west) / Double(tileDegrees) * Double(size)), 0), size - 1)
        var y = min(max(Int((north - lat) / Double(tileDegrees) * Double(size)), 0), size - 1)

        var pos = streamStart + tileOffsets[row * columns + col]
        var half = size / 2
        while true {
            let (value, next) = readVarint(start: pos)
            if value != 0 {
                return value == 1 ? nil : zoneIds[value - 2]
            }
            pos = next
            let quadrant = (y >= half ? 2 : 0) + (x >= half ? 1 : 0)
            for _ in 0..<quadrant {
                pos = skipSubtree(start: pos)
            }
            if x >= half { x -= half }
            if y >= half { y -= half }
            half /= 2
        }
    }

    private func skipSubtree(start: Int) -> Int {
        var pos = start
        var pending = 1
        while pending > 0 {
            let (value, next) = readVarint(start: pos)
            pos = next
            pending += (value == 0) ? 3 : -1
        }
        return pos
    }

    private func readVarint(start: Int) -> (Int, Int) {
        var pos = start
        var shift = 0
        var result = 0
        while true {
            let b = Int(data[pos])
            pos += 1
            result |= (b & 0x7F) << shift
            if (b & 0x80) == 0 {
                return (result, pos)
            }
            shift += 7
        }
    }

    public static func oceanZone(longitude: Double) -> String {
        let offset = min(max(Int((longitude / 15.0).rounded()), -12), 12)
        if offset == 0 { return "Etc/GMT" }
        if offset > 0 { return "Etc/GMT-\(offset)" }
        return "Etc/GMT+\(-offset)"
    }
}
