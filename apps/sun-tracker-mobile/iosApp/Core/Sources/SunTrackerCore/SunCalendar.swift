import Foundation

/// Proleptic Gregorian local calendar date (matches `kotlinx.datetime.LocalDate`).
public struct CalendarDate: Sendable, Equatable, Hashable, Comparable, CustomStringConvertible {
    public let year: Int
    public let month: Int
    public let day: Int

    public init(year: Int, month: Int, day: Int) {
        self.year = year
        self.month = month
        self.day = day
    }

    public static func < (lhs: CalendarDate, rhs: CalendarDate) -> Bool {
        if lhs.year != rhs.year { return lhs.year < rhs.year }
        if lhs.month != rhs.month { return lhs.month < rhs.month }
        return lhs.day < rhs.day
    }

    public var description: String {
        String(format: "%04d-%02d-%02d", year, month, day)
    }

    /// Parse "YYYY-MM-DD".
    public static func parse(_ iso: String) -> CalendarDate? {
        let parts = iso.split(separator: "-")
        guard parts.count == 3,
              let y = Int(parts[0]),
              let m = Int(parts[1]),
              let d = Int(parts[2]),
              (1...12).contains(m),
              (1...daysInMonth(year: y, month: m)).contains(d) else { return nil }
        return CalendarDate(year: y, month: m, day: d)
    }

    public static func isLeapYear(_ year: Int) -> Bool {
        (year % 4 == 0) && (year % 100 != 0 || year % 400 == 0)
    }

    public static func daysInMonth(year: Int, month: Int) -> Int {
        switch month {
        case 1, 3, 5, 7, 8, 10, 12: return 31
        case 4, 6, 9, 11: return 30
        case 2: return isLeapYear(year) ? 29 : 28
        default: return 30
        }
    }

    /// Days since 1970-01-01 (Howard Hinnant's algorithm).
    public var epochDays: Int64 {
        let y = Int64(year) - (month <= 2 ? 1 : 0)
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let m = Int64(month)
        let doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + Int64(day) - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    public static func fromEpochDays(_ z: Int64) -> CalendarDate {
        let z1 = z + 719_468
        let era = (z1 >= 0 ? z1 : z1 - 146_096) / 146_097
        let doe = z1 - era * 146_097
        let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365
        let y = yoe + era * 400
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let d = doy - (153 * mp + 2) / 5 + 1
        let m = mp + (mp < 10 ? 3 : -9)
        return CalendarDate(year: Int(y + (m <= 2 ? 1 : 0)), month: Int(m), day: Int(d))
    }

    /// 1-based day of year (1...366).
    public var dayOfYear: Int {
        Int(epochDays - CalendarDate(year: year, month: 1, day: 1).epochDays) + 1
    }

    public func addingDays(_ days: Int) -> CalendarDate {
        CalendarDate.fromEpochDays(epochDays + Int64(days))
    }

    public func addingMonths(_ delta: Int) -> CalendarDate {
        let totalMonths = year * 12 + (month - 1) + delta
        let ny = totalMonths >= 0 ? totalMonths / 12 : (totalMonths - 11) / 12
        let nm = totalMonths - ny * 12 + 1
        let nd = min(day, CalendarDate.daysInMonth(year: ny, month: nm))
        return CalendarDate(year: ny, month: nm, day: nd)
    }

    public func addingYears(_ delta: Int) -> CalendarDate {
        let ny = year + delta
        let nd = min(day, CalendarDate.daysInMonth(year: ny, month: month))
        return CalendarDate(year: ny, month: month, day: nd)
    }

    /// Noon UTC Date for safe locale-aware formatting with a fixed UTC calendar.
    public func toUtcNoonDate() -> Date {
        Date(timeIntervalSince1970: Double(epochDays) * 86_400.0 + 43_200.0)
    }
}

public struct LocalDateTimeParts: Sendable, Equatable {
    public let date: CalendarDate
    public let hour: Int
    public let minute: Int
    public let second: Int
    public let millisecond: Int

    public init(date: CalendarDate, hour: Int, minute: Int, second: Int = 0, millisecond: Int = 0) {
        self.date = date
        self.hour = hour
        self.minute = minute
        self.second = second
        self.millisecond = millisecond
    }

    public var millisecondOfDay: Int {
        ((hour * 60 + minute) * 60 + second) * 1000 + millisecond
    }
}

/// Calendar-aware helpers tying the sun engine to a location's IANA time zone.
public enum SunCalendar {
    public static func timeZone(_ zoneId: String) -> TimeZone {
        TimeZone(identifier: zoneId) ?? TimeZone(secondsFromGMT: 0)!
    }

    private static func calendar(for tz: TimeZone) -> Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        return cal
    }

    public static func localDateTime(epochMillis: Int64, zoneId: String) -> LocalDateTimeParts {
        let tz = timeZone(zoneId)
        let cal = calendar(for: tz)
        let sec = Double(epochMillis) / 1000.0
        let date = Date(timeIntervalSince1970: sec)
        let comps = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: date)
        let ms = Int(((epochMillis % 1000) + 1000) % 1000)
        return LocalDateTimeParts(
            date: CalendarDate(year: comps.year ?? 1970, month: comps.month ?? 1, day: comps.day ?? 1),
            hour: comps.hour ?? 0,
            minute: comps.minute ?? 0,
            second: comps.second ?? 0,
            millisecond: ms
        )
    }

    public static func localDate(epochMillis: Int64, zoneId: String) -> CalendarDate {
        localDateTime(epochMillis: epochMillis, zoneId: zoneId).date
    }

    /// Converts local wall-clock parts to epoch millis in `zoneId`.
    /// Matches `kotlinx.datetime.LocalDateTime.toInstant(tz)`:
    /// - During a spring-forward gap, shifts forward by the DST jump (post-gap offset).
    /// - During an autumn repeated hour, picks the first (earlier / DST) occurrence.
    public static func toEpochMillis(_ parts: LocalDateTimeParts, zoneId: String) -> Int64 {
        let tz = timeZone(zoneId)
        let naiveSec = parts.date.epochDays * 86_400
            + Int64(parts.hour * 3600 + parts.minute * 60 + parts.second)
        // Probe using offset at naiveSec and offset 3h earlier to catch DST transitions accurately.
        let approx = Date(timeIntervalSince1970: Double(naiveSec))
        let off1 = Int64(tz.secondsFromGMT(for: approx))
        let cand1 = naiveSec - off1
        let check1 = Int64(tz.secondsFromGMT(for: Date(timeIntervalSince1970: Double(cand1))))

        if check1 == off1 {
            // Check if there is an earlier valid occurrence (repeated autumn hour: first pass wins).
            let earlierProbe = Date(timeIntervalSince1970: Double(cand1 - 7200))
            let offEarlier = Int64(tz.secondsFromGMT(for: earlierProbe))
            if offEarlier > off1 {
                let candEarlier = naiveSec - offEarlier
                if Int64(tz.secondsFromGMT(for: Date(timeIntervalSince1970: Double(candEarlier)))) == offEarlier {
                    return candEarlier * 1000 + Int64(parts.millisecond)
                }
            }
            return cand1 * 1000 + Int64(parts.millisecond)
        }

        let cand2 = naiveSec - check1
        let check2 = Int64(tz.secondsFromGMT(for: Date(timeIntervalSince1970: Double(cand2))))
        if check2 == check1 {
            return cand2 * 1000 + Int64(parts.millisecond)
        }

        // Spring-forward gap: use the later offset (cand1 already uses post-gap or transition).
        // kotlinx.datetime shifts forward by the transition gap: naiveSec - preGapOffset.
        let preOffset = min(off1, check1)
        let resolvedSec = naiveSec - preOffset
        return resolvedSec * 1000 + Int64(parts.millisecond)
    }

    public static func dayBounds(date: CalendarDate, zoneId: String) -> (start: Int64, end: Int64) {
        let start = toEpochMillis(LocalDateTimeParts(date: date, hour: 0, minute: 0), zoneId: zoneId)
        let end = toEpochMillis(LocalDateTimeParts(date: date.addingDays(1), hour: 0, minute: 0), zoneId: zoneId)
        return (start, end)
    }

    public static func sunDay(date: CalendarDate, latitude: Double, longitude: Double, zoneId: String) -> SunDay {
        let bounds = dayBounds(date: date, zoneId: zoneId)
        return SunEvents.forDay(dayStartMillis: bounds.start, dayEndMillis: bounds.end, latitude: latitude, longitude: longitude)
    }

    public static func withDate(epochMillis: Int64, date: CalendarDate, zoneId: String) -> Int64 {
        let parts = localDateTime(epochMillis: epochMillis, zoneId: zoneId)
        return toEpochMillis(
            LocalDateTimeParts(
                date: date,
                hour: parts.hour,
                minute: parts.minute,
                second: parts.second,
                millisecond: parts.millisecond
            ),
            zoneId: zoneId
        )
    }

    public static func formatTime(epochMillis: Int64, zoneId: String) -> String {
        let t = localDateTime(epochMillis: epochMillis, zoneId: zoneId)
        return String(format: "%02d:%02d", t.hour, t.minute)
    }

    public static func offsetMinutes(epochMillis: Int64, zoneId: String) -> Int {
        let tz = timeZone(zoneId)
        return tz.secondsFromGMT(for: Date(timeIntervalSince1970: Double(epochMillis) / 1000.0)) / 60
    }

    public static func year(_ year: Int, latitude: Double, longitude: Double, zoneId: String) -> [SunDay] {
        let first = CalendarDate(year: year, month: 1, day: 1)
        let days = Int(CalendarDate(year: year + 1, month: 1, day: 1).epochDays - first.epochDays)
        return (0..<days).map { sunDay(date: first.addingDays($0), latitude: latitude, longitude: longitude, zoneId: zoneId) }
    }
}

public enum Season: String, CaseIterable, Sendable, Hashable {
    case marchEquinox = "MarchEquinox"
    case juneSolstice = "JuneSolstice"
    case septemberEquinox = "SeptemberEquinox"
    case decemberSolstice = "DecemberSolstice"
}

public enum Seasons {
    public static func forYear(_ year: Int) -> [Season: Int64] {
        func utc(_ month: Int, _ day: Int) -> Int64 {
            CalendarDate(year: year, month: month, day: day).epochDays * 86_400_000
        }
        func decl(_ t: Int64) -> Double {
            SolarCalculator.position(epochMillis: t, latitude: 0.0, longitude: 0.0).declination
        }
        func zero(from: Int64, to: Int64) -> Int64 {
            var lo = from
            var hi = to
            let loSign = decl(lo) < 0
            while hi - lo > 1_000 {
                let mid = (lo + hi) / 2
                if (decl(mid) < 0) == loSign { lo = mid } else { hi = mid }
            }
            return (lo + hi) / 2
        }
        func extreme(from: Int64, to: Int64, maximum: Bool) -> Int64 {
            var lo = from
            var hi = to
            while hi - lo > 60_000 {
                let m1 = lo + (hi - lo) / 3
                let m2 = hi - (hi - lo) / 3
                let better = maximum ? (decl(m1) > decl(m2)) : (decl(m1) < decl(m2))
                if better { hi = m2 } else { lo = m1 }
            }
            return (lo + hi) / 2
        }
        return [
            .marchEquinox: zero(from: utc(3, 15), to: utc(3, 25)),
            .juneSolstice: extreme(from: utc(6, 15), to: utc(6, 27), maximum: true),
            .septemberEquinox: zero(from: utc(9, 18), to: utc(9, 28)),
            .decemberSolstice: extreme(from: utc(12, 15), to: utc(12, 27), maximum: false),
        ]
    }
}
