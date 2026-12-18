import Foundation
import SunTrackerShared

enum SunStrings {
    static func localized(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .main)
    }

    static func localizedKey(_ key: String) -> String {
        NSLocalizedString(key, bundle: .main, comment: "")
    }

    static func formatted(_ key: String, _ args: Any...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        let safeArgs: [CVarArg] = args.map { arg in
            if let s = arg as? String { return s as NSString }
            if let i = arg as? Int64 { return String(i) as NSString }
            if let i = arg as? Int32 { return String(i) as NSString }
            if let i = arg as? Int { return String(i) as NSString }
            return String(describing: arg) as NSString
        }
        return String(format: format, locale: Locale.current, arguments: safeArgs)
    }

    /// Populates `Format.shared.labels` at Swift startup from `.xcstrings` and `GeneratedStringArrays`.
    static func populateFormatLabels() {
        let compass = GeneratedStringArrays.formatCompassPoints
        let hours = localizedKey("format_hours").replacingOccurrences(of: "%1$lld", with: "%1$d")
        let minutes = localizedKey("format_minutes").replacingOccurrences(of: "%1$lld", with: "%1$d")
        let seconds = localizedKey("format_seconds").replacingOccurrences(of: "%1$lld", with: "%1$d")
        guard compass.count == 16,
              [hours, minutes, seconds].allSatisfy({ $0.contains("%1$d") }) else {
            return
        }
        Format.shared.labels = FormatLabels(
            compass16: compass,
            hours: hours,
            minutes: minutes,
            seconds: seconds
        )
    }

    static func phaseName(_ phase: SunPhase) -> String {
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

    static func eventName(_ event: SunEvent) -> String {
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

    static func mapStyleName(_ style: MapStyle) -> String {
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

    static func skyCompassName(azimuth: Double) -> String {
        let idx = Int(SkyGeometryKt.skyCompassIndex(azimuth: azimuth))
        let names = GeneratedStringArrays.skyCompassNames
        guard idx >= 0 && idx < names.count else { return "" }
        return names[idx]
    }

    static func mapWindName(azimuth: Double) -> String {
        let idx = Int(MapGeometry.shared.windIndex(azimuth: azimuth))
        let names = GeneratedStringArrays.mapWindNames
        guard idx >= 0 && idx < names.count else { return "" }
        return names[idx]
    }

    static func skyDescription(altitude: Double, azimuth: Double, phase: SunPhase) -> String {
        let degrees = Int64(abs(altitude).rounded())
        let key = altitude >= 0.0 ? "sky_description_above" : "sky_description_below"
        return formatted(key, degrees, skyCompassName(azimuth: azimuth), phaseInSentence(phase))
    }

    /// Wraps directional tokens (like "8 h 45 min" or "215° SW") in Unicode First-Strong Isolate so RTL layouts preserve number+unit order.
    static func bidiIsolate(_ text: String) -> String {
        "\u{2068}\(text)\u{2069}"
    }

    static func countdownText(event: HorizonEvent, fromMillis: Int64, zoneId: String) -> String {
        let countdown = SkyDaysKt.countdownFor(event: event, fromMillis: fromMillis, zoneId: zoneId)
        switch onEnum(of: countdown) {
        case .soon(let s):
            return localized(s.isSunrise ? "sky_countdown_sunrise_soon" : "sky_countdown_sunset_soon")
        case .inDuration(let d):
            let key = d.isSunrise ? "sky_countdown_sunrise_in" : "sky_countdown_sunset_in"
            return formatted(key, bidiIsolate(Format.shared.duration(millis: d.deltaMillis)))
        case .onDate(let o):
            let key = o.isSunrise ? "sky_countdown_sunrise_on" : "sky_countdown_sunset_on"
            return formatted(key, DateFormatter.shared.shortLabel(date: o.date))
        }
    }

    static func dayLengthText(day: SunDay) -> String {
        switch day.polar {
        case .midnightSun: return localized("sky_day_length_midnight_sun")
        case .polarNight: return localized("sky_day_length_polar_night")
        case .none: return bidiIsolate(Format.shared.duration(millis: day.dayLengthMillis))
        }
    }

    static func polarMessage(day: SunDay) -> String? {
        switch day.polar {
        case .midnightSun: return localized("sky_polar_midnight_sun")
        case .polarNight: return localized("sky_polar_polar_night")
        case .none: return nil
        }
    }

    static func eventRowName(_ row: EventRow) -> String {
        if let event = row.event { return eventName(event) }
        return localized("event_solar_noon")
    }

    static func eventDetailText(_ detail: EventDetail) -> String {
        switch onEnum(of: detail) {
        case .missing:
            return localized("chart_event_missing")
        case .noon(let n):
            return formatted(
                "chart_event_detail_noon",
                EventRowsKt.signedDegrees(value: n.altitude, decimals: 1),
                Format.shared.compass(azimuth: n.azimuth)
            )
        case .horizon(let h):
            if let az = h.azimuth {
                return formatted("chart_event_detail_horizon", Format.shared.compass(azimuth: az.doubleValue))
            }
            return localized("chart_event_detail_horizon_unknown")
        case .altitude(let a):
            let degrees = EventRowsKt.signedDegrees(value: a.altitude, decimals: 0)
            switch a.phase {
            case .blueHour:
                return formatted("chart_event_detail_blue_hour", degrees, bidiIsolate(Format.shared.duration(millis: a.phaseMillis)))
            case .goldenHour:
                return formatted("chart_event_detail_golden_hour", degrees, bidiIsolate(Format.shared.duration(millis: a.phaseMillis)))
            default:
                return formatted("chart_event_detail_altitude", degrees)
            }
        }
    }

    static func relativeEventLabel(deltaMillis: Int64) -> String {
        if deltaMillis < 60_000 {
            return localized("chart_relative_soon")
        }
        return formatted("chart_relative_in", bidiIsolate(Format.shared.duration(millis: deltaMillis)))
    }

    static func seasonName(_ season: Season) -> String {
        switch season {
        case .marchEquinox: return localized("chart_season_march_equinox")
        case .juneSolstice: return localized("chart_season_june_solstice")
        case .septemberEquinox: return localized("chart_season_september_equinox")
        case .decemberSolstice: return localized("chart_season_december_solstice")
        }
    }

    static func overlaySummary(state: SunState, day: DayOverlay) -> String {
        let kind = DayOverlay.companion.summaryKind(state: state, day: day)
        var args: [String] = []
        if let rise = day.sunrise {
            args.append(Format.shared.degrees(value: rise.azimuth, decimals: 0))
            args.append(rise.time)
        }
        if let set = day.sunset {
            args.append(Format.shared.degrees(value: set.azimuth, decimals: 0))
            args.append(set.time)
        }
        if let shadow = state.shadow {
            args.append(Format.shared.length(meters: shadow.length, unit: state.unit))
            args.append(mapWindName(azimuth: shadow.azimuth))
        }
        let key: String
        switch kind {
        case .sunriseSunsetLit: key = "map_overlay_summary"
        case .sunriseSunsetNight: key = "map_overlay_summary_night"
        case .sunriseOnlyLit: key = "map_overlay_summary_sunrise_only"
        case .sunriseOnlyNight: key = "map_overlay_summary_sunrise_only_night"
        case .sunsetOnlyLit: key = "map_overlay_summary_sunset_only"
        case .sunsetOnlyNight: key = "map_overlay_summary_sunset_only_night"
        case .noEventsLit: key = "map_overlay_summary_no_events"
        case .noEventsNight: key = "map_overlay_summary_no_events_night"
        }
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String(format: format, locale: Locale.current, arguments: args.map { $0 as NSString })
    }

    static func noResultsText(query: String, kind: NoResultsKind) -> String {
        switch kind {
        case .coordinates: return localized("place_no_results_coordinates")
        case .searchUnavailable: return localized("place_no_results_no_search")
        case .generic: return formatted("place_no_results", query.trimmingCharacters(in: .whitespacesAndNewlines))
        }
    }

    static func relativeSunText(_ rel: RelativeSun) -> String {
        let key: String
        switch (rel.horizontal, rel.vertical) {
        case (.ahead, .level): key = "ar_sun_ahead_level"
        case (.ahead, .up): key = "ar_sun_ahead_up"
        case (.ahead, .down): key = "ar_sun_ahead_down"
        case (.behind, .level): key = "ar_sun_behind_level"
        case (.behind, .up): key = "ar_sun_behind_up"
        case (.behind, .down): key = "ar_sun_behind_down"
        case (.right, .level): key = "ar_sun_right_level"
        case (.right, .up): key = "ar_sun_right_up"
        case (.right, .down): key = "ar_sun_right_down"
        case (.left, .level): key = "ar_sun_left_level"
        case (.left, .up): key = "ar_sun_left_up"
        case (.left, .down): key = "ar_sun_left_down"
        }
        var args: [String] = []
        if rel.horizontal == .right || rel.horizontal == .left {
            args.append(String(rel.horizontalDegrees))
        }
        if rel.vertical != .level {
            args.append(String(rel.verticalDegrees))
        }
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String(format: format, locale: Locale.current, arguments: args.map { $0 as NSString })
    }
}
