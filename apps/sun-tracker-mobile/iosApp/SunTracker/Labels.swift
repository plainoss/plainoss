import Foundation
import SunTrackerCore

enum SunStrings {
    static func localized(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .main)
    }

    static func raw(_ key: String) -> String {
        NSLocalizedString(key, bundle: .main, comment: "")
    }

    static func formatted(_ key: String, _ args: CVarArg...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String(format: format, locale: Locale.current, arguments: args)
    }

    private static let formatLabelsLock = NSLock()
    nonisolated(unsafe) private static var cachedFormatLabels: (localeId: String, labels: FormatLabels)?

    /// Current localized `FormatLabels` for `SunFormat`.
    static var formatLabels: FormatLabels {
        let localeId = Locale.current.identifier
        formatLabelsLock.lock()
        if let hit = cachedFormatLabels, hit.localeId == localeId {
            formatLabelsLock.unlock()
            return hit.labels
        }
        formatLabelsLock.unlock()

        let compass = GeneratedStringArrays.formatCompassPoints
        let hours = raw("format_hours").replacingOccurrences(of: "%1$lld", with: "%1$d")
        let minutes = raw("format_minutes").replacingOccurrences(of: "%1$lld", with: "%1$d")
        let seconds = raw("format_seconds").replacingOccurrences(of: "%1$lld", with: "%1$d")
        let resolved: FormatLabels
        guard compass.count == 16,
              hours.contains("%1$d"),
              minutes.contains("%1$d"),
              seconds.contains("%1$d") else {
            return .english
        }
        resolved = FormatLabels(compass16: compass, hours: hours, minutes: minutes, seconds: seconds)
        formatLabelsLock.lock()
        cachedFormatLabels = (localeId, resolved)
        formatLabelsLock.unlock()
        return resolved
    }

    static func phase(_ phase: SunPhase) -> String {
        switch phase {
        case .night: return localized("phase_night")
        case .astronomicalTwilight: return localized("phase_astronomical_twilight")
        case .nauticalTwilight: return localized("phase_nautical_twilight")
        case .blueHour: return localized("phase_blue_hour")
        case .goldenHour: return localized("phase_golden_hour")
        case .daylight: return localized("phase_daylight")
        }
    }

    static func phaseInSentence(_ phase: SunPhase) -> String {
        switch phase {
        case .night: return localized("phase_night_in_sentence")
        case .astronomicalTwilight: return localized("phase_astronomical_twilight_in_sentence")
        case .nauticalTwilight: return localized("phase_nautical_twilight_in_sentence")
        case .blueHour: return localized("phase_blue_hour_in_sentence")
        case .goldenHour: return localized("phase_golden_hour_in_sentence")
        case .daylight: return localized("phase_daylight_in_sentence")
        }
    }

    static func event(_ event: SunEvent) -> String {
        switch event {
        case .astronomicalDawn: return localized("event_astronomical_dawn")
        case .nauticalDawn: return localized("event_nautical_dawn")
        case .civilDawn: return localized("event_civil_dawn")
        case .blueHourMorningEnd: return localized("event_blue_hour_morning_end")
        case .sunrise: return localized("event_sunrise")
        case .goldenHourMorningEnd: return localized("event_golden_hour_morning_end")
        case .goldenHourEveningStart: return localized("event_golden_hour_evening_start")
        case .sunset: return localized("event_sunset")
        case .blueHourEveningStart: return localized("event_blue_hour_evening_start")
        case .civilDusk: return localized("event_civil_dusk")
        case .nauticalDusk: return localized("event_nautical_dusk")
        case .astronomicalDusk: return localized("event_astronomical_dusk")
        }
    }

    static func eventRowName(_ row: EventRow) -> String {
        row.event.map(event) ?? localized("event_solar_noon")
    }

    static func eventDetail(_ detail: EventDetail) -> String {
        let labels = formatLabels
        switch detail {
        case .missing:
            return localized("chart_event_missing")
        case .noon(let altitude, let azimuth):
            return formatted("chart_event_detail_noon", SunFormat.signedDegrees(altitude, decimals: 1), SunFormat.compass(azimuth, labels: labels))
        case .horizon(let azimuth):
            if let az = azimuth {
                return formatted("chart_event_detail_horizon", SunFormat.compass(az, labels: labels))
            }
            return localized("chart_event_detail_horizon_unknown")
        case .altitude(let altitude, let phase, let phaseMillis):
            let deg = SunFormat.signedDegrees(altitude, decimals: 0)
            switch phase {
            case .blueHour:
                return formatted("chart_event_detail_blue_hour", deg, SunFormat.duration(phaseMillis, labels: labels))
            case .goldenHour:
                return formatted("chart_event_detail_golden_hour", deg, SunFormat.duration(phaseMillis, labels: labels))
            default:
                return formatted("chart_event_detail_altitude", deg)
            }
        }
    }

    static func relativeLabel(deltaMillis: Int64) -> String {
        if deltaMillis < 60_000 {
            return localized("chart_relative_soon")
        }
        return formatted("chart_relative_in", SunFormat.duration(deltaMillis, labels: formatLabels))
    }

    static func seasonName(_ season: Season) -> String {
        switch season {
        case .marchEquinox: return localized("chart_season_march_equinox")
        case .juneSolstice: return localized("chart_season_june_solstice")
        case .septemberEquinox: return localized("chart_season_september_equinox")
        case .decemberSolstice: return localized("chart_season_december_solstice")
        }
    }

    static func mapStyleLabel(_ style: MapStyle) -> String {
        switch style {
        case .streets: return localized("map_style_streets")
        case .dark: return localized("map_style_dark")
        case .satellite: return localized("map_style_satellite")
        }
    }

    static func turnLabel(_ turn: Turn) -> String {
        switch turn {
        case .up: return localized("ar_turn_up")
        case .right: return localized("ar_turn_right")
        case .down: return localized("ar_turn_down")
        case .left: return localized("ar_turn_left")
        }
    }

    static func guidancePhrase(_ phrase: GuidancePhrase) -> String {
        let format = raw(phrase.key)
        switch phrase.args.count {
        case 0: return format
        case 1: return String(format: format, locale: Locale.current, String(phrase.args[0]))
        case 2: return String(format: format, locale: Locale.current, String(phrase.args[0]), String(phrase.args[1]))
        default: return format
        }
    }

    static func compassName(azimuth: Double) -> String {
        let names = GeneratedStringArrays.skyCompassNames
        guard names.count == 16 else { return SunFormat.compass(azimuth, labels: formatLabels) }
        return names[Int((norm360(azimuth) / 22.5).rounded()) % 16]
    }

    static func windName(azimuth: Double) -> String {
        let names = GeneratedStringArrays.mapWindNames
        guard names.count == 8 else { return SunFormat.compass(azimuth, labels: formatLabels) }
        return names[MapGeometry.windIndex(azimuth: azimuth)]
    }

    static func skyDescription(altitude: Double, azimuth: Double, phase: SunPhase) -> String {
        let deg = Int(abs(altitude).rounded())
        let key = altitude >= 0.0 ? "sky_description_above" : "sky_description_below"
        return formatted(key, String(deg), compassName(azimuth: azimuth), phaseInSentence(phase))
    }

    static func dayLengthText(_ day: SunDay) -> String {
        switch day.polar {
        case .midnightSun: return localized("sky_day_length_midnight_sun")
        case .polarNight: return localized("sky_day_length_polar_night")
        case .none: return SunFormat.duration(day.dayLengthMillis, labels: formatLabels)
        }
    }

    static func polarMessage(_ day: SunDay) -> String? {
        switch day.polar {
        case .midnightSun: return localized("sky_polar_midnight_sun")
        case .polarNight: return localized("sky_polar_polar_night")
        case .none: return nil
        }
    }

    static func countdownText(event: HorizonEvent, fromMillis: Int64, zoneId: String) -> String {
        let delta = event.epochMillis - fromMillis
        if delta < 60_000 {
            return localized(event.isSunrise ? "sky_countdown_sunrise_soon" : "sky_countdown_sunset_soon")
        }
        if delta < 86_400_000 {
            return formatted(
                event.isSunrise ? "sky_countdown_sunrise_in" : "sky_countdown_sunset_in",
                SunFormat.duration(delta, labels: formatLabels)
            )
        }
        let dateLabel = SunDateFormat.shortLabel(SunCalendar.localDate(epochMillis: event.epochMillis, zoneId: zoneId))
        return formatted(event.isSunrise ? "sky_countdown_sunrise_on" : "sky_countdown_sunset_on", dateLabel)
    }

    static func overlaySummary(state: SunState, day: DayOverlay) -> String {
        let lit = state.shadow != nullShadow
        let key: String
        switch (day.sunrise != nil, day.sunset != nil) {
        case (true, true): key = lit ? "map_overlay_summary" : "map_overlay_summary_night"
        case (true, false): key = lit ? "map_overlay_summary_sunrise_only" : "map_overlay_summary_sunrise_only_night"
        case (false, true): key = lit ? "map_overlay_summary_sunset_only" : "map_overlay_summary_sunset_only_night"
        case (false, false): key = lit ? "map_overlay_summary_no_events" : "map_overlay_summary_no_events_night"
        }
        var args: [CVarArg] = []
        if let sr = day.sunrise {
            args.append(SunFormat.degrees(sr.azimuth, decimals: 0))
            args.append(sr.time)
        }
        if let ss = day.sunset {
            args.append(SunFormat.degrees(ss.azimuth, decimals: 0))
            args.append(ss.time)
        }
        if let sh = state.shadow {
            args.append(SunFormat.length(sh.length, unit: state.unit))
            args.append(windName(azimuth: sh.azimuth))
        }
        let format = raw(key)
        return String(format: format, locale: Locale.current, arguments: args)
    }

    private static var nullShadow: Shadow? { nil }

    static func unitSpokenName(_ unit: LengthUnit) -> String {
        switch unit {
        case .meters: return localized("map_unit_metres")
        case .feet: return localized("map_unit_feet")
        }
    }

    static func signedOffsetDegrees(_ degrees: Double) -> String {
        (degrees < 0 ? "−" : "+") + SunFormat.degrees(abs(degrees), decimals: 0)
    }
}

/// Locale-aware CLDR skeleton date formatters matching Android's `DateFormat.getBestDateTimePattern`.
enum SunDateFormat {
    private static let utc = TimeZone(secondsFromGMT: 0)!
    private static let gregorian = Calendar(identifier: .gregorian)
    private static let cacheLock = NSLock()
    nonisolated(unsafe) private static var formatterCache: [String: DateFormatter] = [:]
    nonisolated(unsafe) private static var monthSymbolsCache: [String: [String]] = [:]

    static func format(_ date: CalendarDate, skeleton: String, locale: Locale = .current) -> String {
        let key = "\(locale.identifier)|\(skeleton)"
        cacheLock.lock()
        let formatter: DateFormatter
        if let cached = formatterCache[key] {
            formatter = cached
        } else {
            let f = DateFormatter()
            f.locale = locale
            f.calendar = gregorian
            f.timeZone = utc
            f.setLocalizedDateFormatFromTemplate(skeleton)
            formatterCache[key] = f
            formatter = f
        }
        let result = formatter.string(from: date.toUtcNoonDate())
        cacheLock.unlock()
        return result
    }

    static func shortLabel(_ date: CalendarDate) -> String { format(date, skeleton: "EEEdMMM") }
    static func shortLabelWithYear(_ date: CalendarDate) -> String { format(date, skeleton: "EEEdMMMy") }
    static func longLabel(_ date: CalendarDate) -> String { format(date, skeleton: "EEEEdMMMMy") }
    static func dayMonthLabel(_ date: CalendarDate) -> String { format(date, skeleton: "dMMM") }
    static func weekdayDayLabel(_ date: CalendarDate) -> String { format(date, skeleton: "EEEd") }

    static func monthInitial(_ month: Int, locale: Locale = .current) -> String {
        let localeId = locale.identifier
        cacheLock.lock()
        let symbols: [String]
        if let cached = monthSymbolsCache[localeId] {
            symbols = cached
        } else {
            let formatter = DateFormatter()
            formatter.locale = locale
            let resolved = formatter.veryShortStandaloneMonthSymbols ?? formatter.shortStandaloneMonthSymbols ?? []
            monthSymbolsCache[localeId] = resolved
            symbols = resolved
        }
        cacheLock.unlock()
        if month >= 1 && month <= symbols.count {
            return symbols[month - 1]
        }
        return String(month)
    }
}
