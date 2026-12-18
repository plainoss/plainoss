import Foundation

public struct Point2D: Sendable, Equatable {
    public let x: Double
    public let y: Double

    public init(x: Double, y: Double) {
        self.x = x
        self.y = y
    }

    public static func + (lhs: Point2D, rhs: Point2D) -> Point2D { Point2D(x: lhs.x + rhs.x, y: lhs.y + rhs.y) }
    public static func - (lhs: Point2D, rhs: Point2D) -> Point2D { Point2D(x: lhs.x - rhs.x, y: lhs.y - rhs.y) }
    public static func * (lhs: Point2D, rhs: Double) -> Point2D { Point2D(x: lhs.x * rhs, y: lhs.y * rhs) }

    public var distance: Double { hypot(x, y) }
}

public struct Rect2D: Sendable, Equatable {
    public let left: Double
    public let top: Double
    public let right: Double
    public let bottom: Double

    public init(left: Double, top: Double, right: Double, bottom: Double) {
        self.left = left
        self.top = top
        self.right = right
        self.bottom = bottom
    }

    public func contains(_ p: Point2D) -> Bool {
        p.x >= left && p.x <= right && p.y >= top && p.y <= bottom
    }

    public func deflated(by amount: Double) -> Rect2D {
        Rect2D(left: left + amount, top: top + amount, right: right - amount, bottom: bottom - amount)
    }
}

public struct SideElevation: Sendable, Equatable {
    public let groundY: Double
    public let poleBase: Point2D
    public let poleTop: Point2D
    public let shadowTipX: Double
    public let rayEnd: Point2D
    public let sun: Point2D
    public let clipped: Bool
}

public enum MapGeometry {
    private static let earthCircumferenceM = 40_075_016.686
    private static let worldDpAtZoom0 = 256.0
    public static let minZoom = 3.0
    public static let maxZoom = 22.0

    public static func polar(center: Point2D, radius: Double, azimuth: Double, bearing: Double = 0.0) -> Point2D {
        let angle = (azimuth - bearing) * sunRad
        return Point2D(x: center.x + radius * sin(angle), y: center.y - radius * cos(angle))
    }

    public static func clip(_ a: Point2D, _ b: Point2D, rect: Rect2D) -> (Point2D, Point2D)? {
        let dx = b.x - a.x
        let dy = b.y - a.y
        var t0 = 0.0
        var t1 = 1.0
        let checks: [(Double, Double)] = [
            (-dx, a.x - rect.left),
            (dx, rect.right - a.x),
            (-dy, a.y - rect.top),
            (dy, rect.bottom - a.y),
        ]
        for (p, q) in checks {
            if p == 0.0 {
                if q < 0.0 { return nil }
                continue
            }
            let r = q / p
            if p < 0.0 {
                if r > t1 { return nil }
                if r > t0 { t0 = r }
            } else {
                if r < t0 { return nil }
                if r < t1 { t1 = r }
            }
        }
        return (
            Point2D(x: a.x + t0 * dx, y: a.y + t0 * dy),
            Point2D(x: a.x + t1 * dx, y: a.y + t1 * dy)
        )
    }

    public static func zoomForLength(meters: Double, targetPt: Double, latitude: Double) -> Double {
        let worldMeters = earthCircumferenceM * max(cos(latitude * sunRad), 0.01)
        let zoom = log(worldMeters * targetPt / (worldDpAtZoom0 * max(meters, 0.01))) / log(2.0)
        return clampDouble(zoom, minZoom, maxZoom)
    }

    public static func ringRadius(center: Point2D, visible: Rect2D, minPt: Double, maxPt: Double) -> Double {
        let room = min(
            min(center.x - visible.left, visible.right - center.x),
            min(center.y - visible.top, visible.bottom - center.y)
        )
        return clampDouble(room, minPt, maxPt)
    }

    public static func spacedIndices(points: [Point2D], minDistance: Double) -> [Int] {
        var kept: [Int] = []
        for (i, p) in points.enumerated() {
            if kept.allSatisfy({ hypot(points[$0].x - p.x, points[$0].y - p.y) >= minDistance }) {
                kept.append(i)
            }
        }
        return kept
    }

    public static func windIndex(azimuth: Double) -> Int {
        Int((norm360(azimuth) + 22.5) / 45.0) % 8
    }

    public static func sideElevation(altitude: Double, width: Double, height: Double) -> SideElevation? {
        if altitude < 0.5 { return nil }
        let margin = min(width, height) * 0.08
        let groundY = height - margin
        let poleX = width * 0.34
        let poleTop = Point2D(x: poleX, y: groundY - (groundY - margin) * 0.62)
        let poleHeight = groundY - poleTop.y
        let a = altitude * sunRad
        let shadow = poleHeight / tan(a)
        let room = width - margin - poleX
        let clipped = shadow > room
        let tipX = poleX + min(shadow, room)
        let rayEnd = clipped
            ? Point2D(x: tipX, y: poleTop.y + room * tan(a))
            : Point2D(x: tipX, y: groundY)
        let back = min((poleX - margin) / cos(a), (poleTop.y - margin) / sin(a))
        let sun = Point2D(x: poleX - back * cos(a), y: poleTop.y - back * sin(a))
        return SideElevation(
            groundY: groundY,
            poleBase: Point2D(x: poleX, y: groundY),
            poleTop: poleTop,
            shadowTipX: tipX,
            rayEnd: rayEnd,
            sun: sun,
            clipped: clipped
        )
    }

    public static func isOnPin(touch: Point2D, target: Point2D?, radiusPt: Double) -> Bool {
        guard let target else { return false }
        return (touch - target).distance <= radiusPt
    }

    public static func grabOffset(touch: Point2D, pin: Point2D, liftPt: Double) -> Point2D {
        let offset = pin - touch
        return offset.y > -liftPt / 2.0 ? Point2D(x: 0, y: -liftPt) : offset
    }
}

public struct TimedBearing: Sendable, Equatable {
    public let epochMillis: Int64
    public let azimuth: Double
    public let time: String

    public init(epochMillis: Int64, azimuth: Double, time: String) {
        self.epochMillis = epochMillis
        self.azimuth = azimuth
        self.time = time
    }
}

public struct PathSample: Sendable, Equatable {
    public let azimuth: Double
    public let altitude: Double
    public let phase: SunPhase
}

public struct SweepPoint: Sendable, Equatable {
    public let azimuth: Double
    public let length: Double
    public let hourLabel: String
}

public struct DayOverlay: Sendable, Equatable {
    public static let pathMinAltitude = -6.0
    public static let minFitMeters = 15.0
    private static let pathStepMillis: Int64 = 5 * 60_000

    public let sunrise: TimedBearing?
    public let sunset: TimedBearing?
    public let path: [[PathSample]]
    public let sweep: [SweepPoint]
    public let maxAltitude: Double
    public let minAltitude: Double

    public init(sunrise: TimedBearing?, sunset: TimedBearing?, path: [[PathSample]], sweep: [SweepPoint]) {
        self.sunrise = sunrise
        self.sunset = sunset
        self.path = path
        self.sweep = sweep
        let flat = path.flatMap { $0 }
        self.maxAltitude = flat.map(\.altitude).max() ?? 0.0
        self.minAltitude = flat.map(\.altitude).min() ?? 0.0
    }

    public static func of(_ state: SunState) -> DayOverlay {
        let day = state.day
        let lat = state.latitude
        let lon = state.longitude
        func bearing(_ t: Int64?) -> TimedBearing? {
            guard let t else { return nil }
            let az = SolarCalculator.position(epochMillis: t, latitude: lat, longitude: lon).azimuth
            return TimedBearing(epochMillis: t, azimuth: az, time: SunCalendar.formatTime(epochMillis: t, zoneId: state.zoneId))
        }

        var runs: [[PathSample]] = []
        var inRun = false
        var t = day.dayStartMillis
        while t <= day.dayEndMillis {
            let sun = SolarCalculator.position(epochMillis: t, latitude: lat, longitude: lon)
            if sun.geometricAltitude >= pathMinAltitude {
                if !inRun { runs.append([]) }
                runs[runs.count - 1].append(
                    PathSample(azimuth: sun.azimuth, altitude: sun.altitude, phase: SunPhase.of(altitude: sun.geometricAltitude))
                )
                inRun = true
            } else {
                inRun = false
            }
            t += pathStepMillis
        }

        let sweep = ShadowSweep.sample(day: day, latitude: lat, longitude: lon, poleHeight: state.poleHeightMeters).map { ts in
            let hour = SunCalendar.localDateTime(epochMillis: ts.epochMillis, zoneId: state.zoneId).hour
            return SweepPoint(azimuth: ts.shadow.azimuth, length: ts.shadow.length, hourLabel: String(hour))
        }
        return DayOverlay(sunrise: bearing(day.sunrise), sunset: bearing(day.sunset), path: runs, sweep: sweep)
    }

    public static func fitLength(_ state: SunState) -> Double {
        let raw = state.shadow.map { min($0.length, state.poleHeightMeters * 4.0) } ?? (state.poleHeightMeters * 3.0)
        return max(raw, minFitMeters)
    }
}

public enum HeightInput: Sendable, Equatable {
    case valid(Double)
    case empty
    case notANumber
    case outOfRange
}

public struct HeightPreset: Sendable, Equatable, Identifiable {
    public let label: String
    public let meters: Double
    public let person: Bool
    public var id: String { label }
}

public enum PoleHeight {
    private static let minM = SunState.minPoleHeightM
    private static let maxM = SunState.maxPoleHeightM

    public static func toSlider(_ meters: Double) -> Double {
        log(clampDouble(meters, minM, maxM) / minM) / log(maxM / minM)
    }

    public static func fromSlider(_ fraction: Double, unit: LengthUnit) -> Double {
        let meters = minM * pow(maxM / minM, clampDouble(fraction, 0.0, 1.0))
        return clampDouble(unit.toMeters(tidy(unit.fromMeters(meters))), minM, maxM)
    }

    public static func tidy(_ value: Double) -> Double {
        let step: Double
        if value < 1.0 { step = 0.05 }
        else if value < 10.0 { step = 0.1 }
        else if value < 100.0 { step = 1.0 }
        else { step = 5.0 }
        return Double(Int64((value / step).rounded())) * step
    }

    public static func format(_ meters: Double, unit: LengthUnit) -> String {
        let hundredths = Int64((unit.fromMeters(meters) * 100.0).rounded())
        let whole = hundredths / 100
        let rem = hundredths % 100
        var frac = String(rem)
        if frac.count == 1 { frac = "0" + frac }
        while frac.last == "0" { frac.removeLast() }
        return frac.isEmpty ? "\(whole)" : "\(whole).\(frac)"
    }

    public static func parse(_ text: String, unit: LengthUnit) -> HeightInput {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
        if trimmed.isEmpty { return .empty }
        guard let value = Double(trimmed), value.isFinite else { return .notANumber }
        let meters = unit.toMeters(value)
        if meters < minM - 0.005 || meters > maxM + 0.005 { return .outOfRange }
        return .valid(clampDouble(meters, minM, maxM))
    }

    public static func rangeText(unit: LengthUnit) -> String {
        "\(format(minM, unit: unit))–\(format(maxM, unit: unit)) \(unit.symbol)"
    }

    public static func presets(unit: LengthUnit) -> [HeightPreset] {
        switch unit {
        case .meters:
            return [
                HeightPreset(label: "1 m", meters: 1.0, person: false),
                HeightPreset(label: "1.8 m", meters: 1.8, person: true),
                HeightPreset(label: "3 m", meters: 3.0, person: false),
                HeightPreset(label: "10 m", meters: 10.0, person: false),
            ]
        case .feet:
            return [
                HeightPreset(label: "3 ft", meters: unit.toMeters(3.0), person: false),
                HeightPreset(label: "6 ft", meters: unit.toMeters(6.0), person: true),
                HeightPreset(label: "10 ft", meters: unit.toMeters(10.0), person: false),
                HeightPreset(label: "30 ft", meters: unit.toMeters(30.0), person: false),
            ]
        }
    }

    public static func isSame(_ a: Double, _ b: Double) -> Bool {
        abs(a - b) < 0.005
    }
}

public enum SunPreview: Sendable, Equatable {
    case upAllDay
    case downAllDay
    case times(sunrise: String, sunset: String)
}

public enum SearchModel {
    public static let debounceMillis: UInt64 = 350
    private static let minQueryLength = 2

    public static func searchable(_ text: String) -> String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.count >= minQueryLength ? trimmed : nil
    }

    public static func isCoordinates(_ text: String) -> Bool {
        GeoPoint.parse(text) != nil
    }

    public static func sunPreview(day: SunDay, zoneId: String) -> SunPreview {
        switch day.polar {
        case .midnightSun: return .upAllDay
        case .polarNight: return .downAllDay
        case .none:
            let sr = day.sunrise.map { SunCalendar.formatTime(epochMillis: $0, zoneId: zoneId) } ?? "—"
            let ss = day.sunset.map { SunCalendar.formatTime(epochMillis: $0, zoneId: zoneId) } ?? "—"
            return .times(sunrise: sr, sunset: ss)
        }
    }
}

public let minutesPerDay: Double = 1440.0

public struct DayClock: Sendable, Equatable {
    public let date: CalendarDate
    public let zoneId: String
    public let startMillis: Int64
    public let endMillis: Int64

    public init(date: CalendarDate, zoneId: String) {
        self.date = date
        self.zoneId = zoneId
        let bounds = SunCalendar.dayBounds(date: date, zoneId: zoneId)
        self.startMillis = bounds.start
        self.endMillis = bounds.end
    }

    public func minuteOf(_ epochMillis: Int64) -> Double {
        let local = SunCalendar.localDateTime(epochMillis: epochMillis, zoneId: zoneId)
        let days = Double(local.date.epochDays - date.epochDays)
        return days * minutesPerDay + Double(local.millisecondOfDay) / 60_000.0
    }

    public static func epochAt(date: CalendarDate, minute: Double, zoneId: String) -> Int64 {
        let clamped = clampDouble(minute, 0.0, minutesPerDay)
        let millis = Int((clamped * 60_000.0).rounded())
        if millis >= 86_400_000 {
            return SunCalendar.toEpochMillis(LocalDateTimeParts(date: date.addingDays(1), hour: 0, minute: 0), zoneId: zoneId)
        }
        let totalSec = millis / 1000
        let ms = millis % 1000
        let h = totalSec / 3600
        let m = (totalSec % 3600) / 60
        let s = totalSec % 60
        return SunCalendar.toEpochMillis(LocalDateTimeParts(date: date, hour: h, minute: m, second: s, millisecond: ms), zoneId: zoneId)
    }
}

public struct MinuteRange: Sendable, Equatable {
    public let start: Double
    public let end: Double
}

public struct MinuteSpan: Sendable, Equatable {
    public let phase: SunPhase
    public let start: Double
    public let end: Double
}

public struct YearDay: Sendable, Equatable {
    public let date: CalendarDate
    public let levels: [[MinuteRange]]
    public let dayLengthMillis: Int64
}

public struct YearGraph: Sendable, Equatable {
    public let year: Int
    public let days: [YearDay]

    public var shortest: YearDay {
        days.min(by: { $0.dayLengthMillis < $1.dayLengthMillis }) ?? days[0]
    }

    public var longest: YearDay {
        days.max(by: { $0.dayLengthMillis < $1.dayLengthMillis }) ?? days[0]
    }

    public func dayIndexAt(x: Double, width: Double) -> Int {
        guard width > 0, !days.isEmpty else { return 0 }
        return min(max(Int(x / width * Double(days.count)), 0), days.count - 1)
    }
}

public enum YearBands {
    public static let levels: [(SunEvent, SunEvent)] = [
        (.astronomicalDawn, .astronomicalDusk),
        (.nauticalDawn, .nauticalDusk),
        (.civilDawn, .civilDusk),
        (.sunrise, .sunset),
    ]

    public static func forDay(_ day: SunDay, minuteOf: (Int64) -> Double) -> [[MinuteRange]] {
        levels.map { rise, set in
            litRanges(
                rise: day[rise].map(minuteOf),
                set: day[set].map(minuteOf),
                alwaysAbove: day.solarMidnightAltitude > rise.altitude
            )
        }
    }

    public static func litRanges(rise: Double?, set: Double?, alwaysAbove: Bool) -> [MinuteRange] {
        let fullDay = MinuteRange(start: 0.0, end: minutesPerDay)
        switch (rise, set) {
        case (nil, nil):
            return alwaysAbove ? [fullDay] : []
        case (nil, let s?):
            return [MinuteRange(start: 0.0, end: s)]
        case (let r?, nil):
            return [MinuteRange(start: r, end: minutesPerDay)]
        case (let r?, let s?):
            if r <= s {
                return [MinuteRange(start: r, end: s)]
            } else {
                return [MinuteRange(start: 0.0, end: s), MinuteRange(start: r, end: minutesPerDay)]
            }
        }
    }

    public static func compute(year: Int, latitude: Double, longitude: Double, zoneId: String) -> YearGraph {
        let first = CalendarDate(year: year, month: 1, day: 1)
        let days = SunCalendar.year(year, latitude: latitude, longitude: longitude, zoneId: zoneId).enumerated().map { i, day in
            let clock = DayClock(date: first.addingDays(i), zoneId: zoneId)
            return YearDay(date: clock.date, levels: forDay(day, minuteOf: clock.minuteOf), dayLengthMillis: day.dayLengthMillis)
        }
        return YearGraph(year: year, days: days)
    }
}

public enum EventDetail: Sendable, Equatable {
    case missing
    case noon(altitude: Double, azimuth: Double)
    case horizon(azimuth: Double?)
    case altitude(altitude: Double, phase: SunPhase?, phaseMillis: Int64)
}

public struct EventRow: Sendable, Equatable, Identifiable {
    public let key: String
    public let event: SunEvent?
    public let timeMillis: Int64?
    public let detail: EventDetail
    public var id: String { key }
}

public enum EventRows {
    public static let noonKey = "SolarNoon"

    private static let phaseStarts: [SunEvent: (SunEvent, SunPhase)] = [
        .civilDawn: (.blueHourMorningEnd, .blueHour),
        .blueHourMorningEnd: (.goldenHourMorningEnd, .goldenHour),
        .goldenHourEveningStart: (.blueHourEveningStart, .goldenHour),
        .blueHourEveningStart: (.civilDusk, .blueHour),
    ]

    public static func build(day: SunDay, azimuthAt: (Int64) -> Double) -> [EventRow] {
        let morning = SunEvent.allCases.filter(\.rising)
        let evening = SunEvent.allCases.filter { !$0.rising }
        var explained = false

        func row(_ event: SunEvent) -> EventRow {
            let time = day[event]
            let det: EventDetail
            if time == nil && !explained {
                explained = true
                det = .missing
            } else {
                det = detail(event: event, day: day, time: time, azimuthAt: azimuthAt)
            }
            return EventRow(key: event.rawValue, event: event, timeMillis: time, detail: det)
        }

        let noon = EventRow(
            key: noonKey,
            event: nil,
            timeMillis: day.solarNoonMillis,
            detail: .noon(altitude: day.noonAltitude, azimuth: azimuthAt(day.solarNoonMillis))
        )
        return morning.map(row) + [noon] + evening.map(row)
    }

    public static func nextIndex(rows: [EventRow], epochMillis: Int64) -> Int {
        var bestIdx = -1
        var bestTime = Int64.max
        for (i, r) in rows.enumerated() {
            if let t = r.timeMillis, t > epochMillis, t < bestTime {
                bestTime = t
                bestIdx = i
            }
        }
        return bestIdx
    }

    private static func detail(event: SunEvent, day: SunDay, time: Int64?, azimuthAt: (Int64) -> Double) -> EventDetail {
        if event == .sunrise || event == .sunset {
            return .horizon(azimuth: time.map(azimuthAt))
        }
        let base = EventDetail.altitude(altitude: event.altitude, phase: nil, phaseMillis: 0)
        guard let (end, phase) = phaseStarts[event],
              let startTime = time,
              let endTime = day[end],
              endTime > startTime else {
            return base
        }
        return .altitude(altitude: event.altitude, phase: phase, phaseMillis: endTime - startTime)
    }
}

public struct DayModel: Sendable, Equatable {
    public let place: Place
    public let date: CalendarDate
    public let clock: DayClock
    public let day: SunDay
    public let dayLengthChangeMillis: Int64
    public let spans: [MinuteSpan]
    public let rows: [EventRow]

    public init(place: Place, date: CalendarDate) {
        self.place = place
        self.date = date
        let lat = place.point.latitude
        let lon = place.point.longitude
        let clock = DayClock(date: date, zoneId: place.zoneId)
        self.clock = clock
        let day = SunEvents.forDay(dayStartMillis: clock.startMillis, dayEndMillis: clock.endMillis, latitude: lat, longitude: lon)
        self.day = day
        let prev = SunCalendar.sunDay(date: date.addingDays(-1), latitude: lat, longitude: lon, zoneId: place.zoneId)
        self.dayLengthChangeMillis = day.dayLengthMillis - prev.dayLengthMillis
        self.spans = PhaseTimeline.spans(day: day, latitude: lat, longitude: lon).map {
            MinuteSpan(phase: $0.phase, start: clock.minuteOf($0.startMillis), end: clock.minuteOf($0.endMillis))
        }
        self.rows = EventRows.build(day: day) { t in
            SolarCalculator.position(epochMillis: t, latitude: lat, longitude: lon).azimuth
        }
    }
}
