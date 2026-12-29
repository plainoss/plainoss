import Foundation

public struct SeriesPoint: Sendable, Equatable {
    public let offsetMs: Int64
    public let minMps: Double
    public let maxMps: Double
    public let meanMps: Double
    public let count: Int

    public init(offsetMs: Int64, minMps: Double, maxMps: Double, meanMps: Double, count: Int = 1) {
        self.offsetMs = offsetMs
        self.minMps = minMps
        self.maxMps = maxMps
        self.meanMps = meanMps
        self.count = count
    }

    public func merge(_ other: SeriesPoint) -> SeriesPoint {
        let n = count + other.count
        return SeriesPoint(
            offsetMs: offsetMs,
            minMps: min(minMps, other.minMps),
            maxMps: max(maxMps, other.maxMps),
            meanMps: (meanMps * Double(count) + other.meanMps * Double(other.count)) / Double(n),
            count: n
        )
    }
}

public struct SpeedSeries: Sendable, Equatable {
    public static let tripMaxPoints = 600
    public static let recentWindowMs: Int64 = 90_000

    public let originMs: Int64
    public let bucketMs: Int64
    public let maxPoints: Int
    public let windowMs: Int64?
    public let points: [SeriesPoint]

    public init(
        originMs: Int64,
        bucketMs: Int64,
        maxPoints: Int,
        windowMs: Int64?,
        points: [SeriesPoint] = []
    ) {
        precondition(bucketMs > 0 && maxPoints >= 2, "Bad series shape")
        self.originMs = originMs
        self.bucketMs = bucketMs
        self.maxPoints = maxPoints
        self.windowMs = windowMs
        self.points = points
    }

    public var peakMps: Double { points.max(by: { $0.maxMps < $1.maxMps })?.maxMps ?? 0.0 }

    public func add(elapsedMs: Int64, mps: Double) -> SpeedSeries {
        let offset = elapsedMs - originMs
        guard offset >= 0, mps.isFinite else { return self }
        let start = (offset / bucketMs) * bucketMs
        let sample = SeriesPoint(offsetMs: start, minMps: mps, maxMps: mps, meanMps: mps)
        var next: [SeriesPoint]
        if let last = points.last {
            if start > last.offsetMs {
                next = points + [sample]
            } else if start == last.offsetMs {
                next = points.dropLast() + [last.merge(sample)]
            } else {
                return self
            }
        } else {
            next = [sample]
        }
        if let w = windowMs {
            next = Array(next.drop(while: { $0.offsetMs < start - w }))
        }
        var width = bucketMs
        while next.count > maxPoints {
            width *= 2
            next = Self.rebucket(next, width: width)
        }
        return SpeedSeries(originMs: originMs, bucketMs: width, maxPoints: maxPoints, windowMs: windowMs, points: next)
    }

    public static func trip(startMs: Int64) -> SpeedSeries {
        SpeedSeries(originMs: startMs, bucketMs: 1_000, maxPoints: tripMaxPoints, windowMs: nil)
    }

    public static func recent() -> SpeedSeries {
        SpeedSeries(originMs: 0, bucketMs: 1_000, maxPoints: 2 * Int(recentWindowMs / 1_000), windowMs: recentWindowMs)
    }

    public static func rebucket(_ points: [SeriesPoint], width: Int64) -> [SeriesPoint] {
        var out: [SeriesPoint] = []
        out.reserveCapacity(points.count / 2 + 1)
        for p in points {
            let start = (p.offsetMs / width) * width
            if let last = out.last, last.offsetMs == start {
                out[out.count - 1] = last.merge(p)
            } else {
                out.append(SeriesPoint(offsetMs: start, minMps: p.minMps, maxMps: p.maxMps, meanMps: p.meanMps, count: p.count))
            }
        }
        return out
    }

    public static func downsample(_ points: [SeriesPoint], maxPoints: Int) -> [SeriesPoint] {
        precondition(maxPoints >= 1)
        guard points.count > maxPoints, let first = points.first, let last = points.last else {
            return points
        }
        var width = max(Int64(1), (last.offsetMs - first.offsetMs) / Int64(maxPoints) + 1)
        var out = rebucket(points, width: width)
        while out.count > maxPoints {
            width *= 2
            out = rebucket(points, width: width)
        }
        return out
    }
}
