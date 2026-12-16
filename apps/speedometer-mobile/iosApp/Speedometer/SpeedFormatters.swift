import Foundation
import SpeedometerShared

struct SpeedFormatHelper {
    let format: SpeedFormat
    let locale: Locale

    init(locale: Locale = .current, isRtl: Bool = false) {
        self.locale = locale
        let tag = locale.identifier.replacingOccurrences(of: "_", with: "-")
        self.format = SpeedFormat(strings: SpeedStrings.formatStrings(), languageTag: tag, rtl: isRtl)
    }

    func int(_ value: Int) -> String {
        format.int(value: Int32(value))
    }

    func decimal(_ value: Double, places: Int) -> String {
        format.decimal(value: value, places: Int32(places))
    }

    func speedDigits(_ value: Int?) -> String {
        format.speedDigits(value: value.map { KotlinInt(int: Int32($0)) })
    }

    func speedSymbol(_ unit: SpeedUnit) -> String {
        format.speedSymbol(unit: unit)
    }

    func distanceSymbol(_ unit: DistanceUnit) -> String {
        format.distanceSymbol(unit: unit)
    }

    func lengthSymbol(_ unit: LengthUnit) -> String {
        format.lengthSymbol(unit: unit)
    }

    func withUnit(number: String, symbol: String) -> String {
        format.withUnit(number: number, symbol: symbol)
    }

    func speed(_ value: Int?, unit: SpeedUnit) -> String {
        format.speed(value: value.map { KotlinInt(int: Int32($0)) }, unit: unit)
    }

    func speedMps(_ mps: Double?, unit: SpeedUnit) -> String {
        format.speedMps(mps: mps.map { KotlinDouble(double: $0) }, unit: unit)
    }

    func distanceNumber(_ meters: Double, unit: DistanceUnit) -> String {
        format.distanceNumber(meters: meters, unit: unit)
    }

    func distance(_ meters: Double, unit: DistanceUnit) -> String {
        format.distance(meters: meters, unit: unit)
    }

    func duration(_ millis: Int64) -> String {
        format.duration(millis: millis)
    }

    func padded(_ value: Int, digits: Int) -> String {
        format.padded(value: Int32(value), digits: Int32(digits))
    }

    func heading(_ degrees: Double) -> String {
        format.heading(degrees: degrees)
    }

    func spokenSpeed(_ value: Int, unit: SpeedUnit) -> String {
        SpeedStrings.spokenSpeed(value, unit: unit, formattedNumber: int(value))
    }

    func day(_ epochMs: Int64) -> String {
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.setLocalizedDateFormatFromTemplate("EEEdMMM")
        var text = formatter.string(from: Date(timeIntervalSince1970: Double(epochMs) / 1000.0))
        if locale.language.languageCode?.identifier == "en" {
            // Strip stray ordinal period after day number (e.g. "Sun 1. Dec" -> "Sun 1 Dec").
            text = text.replacingOccurrences(of: #"(?<=\b\d{1,2})\.(?=\s|$)"#, with: "", options: .regularExpression)
        }
        return text
    }

    func time(_ epochMs: Int64) -> String {
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.dateStyle = .none
        formatter.timeStyle = .short
        return formatter.string(from: Date(timeIntervalSince1970: Double(epochMs) / 1000.0))
    }

    func dayTime(_ epochMs: Int64) -> String {
        SpeedStrings.formatted("trip_date_time", day(epochMs), time(epochMs))
    }

    func span(_ trip: TripSummary) -> String {
        let range = SpeedStrings.formatted("trip_time_range", time(trip.startEpochMs), time(trip.endEpochMs))
        return SpeedStrings.formatted("trip_date_time", day(trip.startEpochMs), range)
    }

    func shortDuration(_ millis: Int64) -> String {
        let hms = Units.shared.hms(millis: millis)
        if hms.hours > 0 {
            return SpeedStrings.formatted("duration_hours_minutes", int(Int(hms.hours)), padded(Int(hms.minutes), digits: 2))
        } else if hms.minutes > 0 {
            return SpeedStrings.formatted("duration_minutes", int(Int(hms.minutes)))
        } else {
            return SpeedStrings.formatted("duration_seconds", int(Int(hms.seconds)))
        }
    }
}
