import Foundation
import SpeedometerShared

enum SpeedStrings {
    static func localized(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .main)
    }

    static func formatted(_ key: String, _ args: CVarArg...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String(format: format, locale: Locale.current, arguments: args)
    }

    static func pluralCount(_ key: String, count: Int) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String.localizedStringWithFormat(format, Int64(count))
    }

    static func pluralFormatted(_ key: String, formatted: String, count: Int) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return withVaList([formatted as NSString, Int64(count)]) { ptr in
            NSString(format: format, locale: Locale.current, arguments: ptr) as String
        }
    }

    static func formatStrings() -> FormatStrings {
        FormatStrings(
            kmh: localized("unit_kmh"),
            mph: localized("unit_mph"),
            knots: localized("unit_knots"),
            km: localized("unit_km"),
            mi: localized("unit_mi"),
            nmi: localized("unit_nmi"),
            m: localized("unit_m"),
            ft: localized("unit_ft"),
            valueUnit: localized("format_value_unit"),
            heading: localized("format_heading"),
            compass: GeneratedStringArrays.compassPoints8
        )
    }

    static func spokenSpeed(_ value: Int, unit: SpeedUnit, formattedNumber: String) -> String {
        let key: String
        switch unit {
        case .kmh: key = "speak_speed_kmh"
        case .mph: key = "speak_speed_mph"
        case .knots: key = "speak_speed_knots"
        }
        return pluralFormatted(key, formatted: formattedNumber, count: value)
    }

    static func gaugeLabel(_ style: SharedGaugeStyle) -> String {
        switch style {
        case .numeral: return localized("gauge_numeral")
        case .dial: return localized("gauge_dial")
        case .tape: return localized("gauge_tape")
        case .ambient: return localized("gauge_ambient")
        }
    }
}
