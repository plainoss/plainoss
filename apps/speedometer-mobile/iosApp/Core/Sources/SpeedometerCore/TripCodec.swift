import Foundation

public enum TripCodec {
    public static let magic = "speedometer-trip"
    public static let version = 1

    public static func encode(_ trip: TripSummary) -> String {
        var out = "\(magic) \(version)\n"
        out += line("start", String(trip.startEpochMs))
        out += line("end", String(trip.endEpochMs))
        out += line("duration", String(trip.durationMs))
        out += line("moving", String(trip.movingMs))
        out += line("distance", Units.fixed(trip.distanceM, decimals: 2))
        out += line("max", Units.fixed(trip.maxMps, decimals: 2))
        if let maxAt = trip.maxAtOffsetMs { out += line("maxAt", String(maxAt)) }
        if let altMin = trip.altMinM { out += line("altMin", Units.fixed(altMin, decimals: 2)) }
        if let altMax = trip.altMaxM { out += line("altMax", Units.fixed(altMax, decimals: 2)) }
        if let limit = trip.limitMps { out += line("limit", Units.fixed(limit, decimals: 2)) }
        if !trip.series.isEmpty { out += line("series", encodeSeries(trip.series, withCount: false)) }
        if !trip.overLimit.isEmpty { out += line("over", encodeOver(trip.overLimit)) }
        return out
    }

    public static func decode(_ text: String?) -> TripSummary? {
        guard let fields = readFields(text, magic: magic) else { return nil }
        func nonNegLong(_ key: String) -> Int64? {
            guard let raw = fields[key], let v = Int64(raw), v >= 0 else { return nil }
            return v
        }
        func finiteDouble(_ key: String) -> Double? {
            guard let raw = fields[key], let v = Double(raw), v.isFinite else { return nil }
            return v
        }

        guard let start = nonNegLong("start"),
              let end = nonNegLong("end"),
              let duration = nonNegLong("duration"),
              let moving = nonNegLong("moving"),
              let distance = finiteDouble("distance"), distance >= 0,
              end >= start else {
            return nil
        }

        return TripSummary(
            startEpochMs: start,
            endEpochMs: end,
            durationMs: duration,
            movingMs: moving,
            distanceM: distance,
            maxMps: max(0.0, finiteDouble("max") ?? 0.0),
            maxAtOffsetMs: nonNegLong("maxAt"),
            altMinM: finiteDouble("altMin"),
            altMaxM: finiteDouble("altMax"),
            limitMps: finiteDouble("limit").flatMap { $0 > 0 ? $0 : nil },
            series: decodeSeries(fields["series"], readCount: false),
            overLimit: decodeOver(fields["over"])
        )
    }

    static func readFields(_ text: String?, magic: String) -> [String: String]? {
        guard let text else { return nil }
        let lines = text.split(omittingEmptySubsequences: true, whereSeparator: { $0.isNewline })
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard let headerLine = lines.first else { return nil }
        let header = headerLine.split(separator: " ")
        guard header.count >= 2, header[0] == magic,
              let ver = Int(header[1]), ver >= 1 else {
            return nil
        }
        var fields: [String: String] = [:]
        for l in lines.dropFirst() {
            if let eq = l.firstIndex(of: "="), eq > l.startIndex {
                let key = String(l[..<eq])
                if fields[key] == nil {
                    fields[key] = String(l[l.index(after: eq)...])
                }
            }
        }
        return fields
    }

    static func encodeSeries(_ points: [SeriesPoint], withCount: Bool) -> String {
        var previous: Int64 = 0
        return points.map { p in
            let delta = p.offsetMs - previous
            previous = p.offsetMs
            let base = "\(delta):\(cms(p.minMps)):\(cms(p.maxMps)):\(cms(p.meanMps))"
            return withCount ? "\(base):\(p.count)" : base
        }.joined(separator: ",")
    }

    static func encodeOver(_ segments: [OverLimitSegment]) -> String {
        segments.map { "\($0.startOffsetMs)-\($0.endOffsetMs)" }.joined(separator: ",")
    }

    static func decodeSeries(_ value: String?, readCount: Bool = false) -> [SeriesPoint] {
        guard let value, !value.isEmpty else { return [] }
        var offset: Int64 = 0
        var out: [SeriesPoint] = []
        for entry in value.split(separator: ",", omittingEmptySubsequences: false) {
            let f = entry.split(separator: ":", omittingEmptySubsequences: false)
            guard f.count >= 4,
                  let delta = Int64(f[0]), delta >= 0,
                  let mn = Int64(f[1]),
                  let mx = Int64(f[2]),
                  let mean = Int64(f[3]) else {
                return []
            }
            let count: Int
            if readCount, f.count >= 5, let parsed = Int(f[4]), parsed > 0 {
                count = parsed
            } else {
                count = 1
            }
            offset += delta
            out.append(SeriesPoint(offsetMs: offset, minMps: Double(mn) / 100.0, maxMps: Double(mx) / 100.0, meanMps: Double(mean) / 100.0, count: count))
        }
        return out
    }

    static func decodeOver(_ value: String?) -> [OverLimitSegment] {
        guard let value, !value.isEmpty else { return [] }
        return value.split(separator: ",", omittingEmptySubsequences: false).compactMap { entry in
            let parts = entry.split(separator: "-", omittingEmptySubsequences: false)
            guard parts.count == 2,
                  let a = Int64(parts[0]),
                  let b = Int64(parts[1]),
                  a >= 0, b >= a else {
                return nil
            }
            return OverLimitSegment(startOffsetMs: a, endOffsetMs: b)
        }
    }

    static func line(_ key: String, _ value: String) -> String {
        "\(key)=\(value)\n"
    }

    private static func cms(_ mps: Double) -> Int64 {
        Units.roundHalfUp(mps * 100.0)
    }
}
