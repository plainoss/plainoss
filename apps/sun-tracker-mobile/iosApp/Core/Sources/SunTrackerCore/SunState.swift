import Foundation

public struct Place: Sendable, Equatable, Hashable, Identifiable {
    public let name: String
    public let detail: String
    public let point: GeoPoint
    public let zoneId: String

    public init(name: String, detail: String, point: GeoPoint, zoneId: String) {
        self.name = name
        self.detail = detail
        self.point = point
        self.zoneId = zoneId
    }

    public var key: String {
        "\(Int64(point.latitude * 1e4)),\(Int64(point.longitude * 1e4))"
    }

    public var id: String { key }
}

public enum PlaceSource: String, Sendable, Equatable {
    case device = "Device"
    case search = "Search"
    case map = "Map"
    case saved = "Saved"
}

public enum MapStyle: String, CaseIterable, Sendable, Hashable {
    case streets = "Streets"
    case dark = "Dark"
    case satellite = "Satellite"

    public static let defaultStyle: MapStyle = .streets

    public static func fromName(_ name: String?) -> MapStyle? {
        guard let name else { return nil }
        return MapStyle(rawValue: name)
    }

    public static func resolve(_ style: MapStyle?) -> MapStyle {
        style ?? defaultStyle
    }
}

public struct SavedSettings: Sendable, Equatable {
    public var lastPlace: Place?
    public var recents: [Place]
    public var favorites: [Place]
    public var poleHeightMeters: Double?
    public var unit: LengthUnit?
    public var mapStyle: MapStyle?

    public init(
        lastPlace: Place? = nil,
        recents: [Place] = [],
        favorites: [Place] = [],
        poleHeightMeters: Double? = nil,
        unit: LengthUnit? = nil,
        mapStyle: MapStyle? = nil
    ) {
        self.lastPlace = lastPlace
        self.recents = recents
        self.favorites = favorites
        self.poleHeightMeters = poleHeightMeters
        self.unit = unit
        self.mapStyle = mapStyle
    }
}

public enum PlaceCodec {
    public static func encode(_ place: Place) -> String {
        [
            clean(place.name),
            clean(place.detail),
            String(place.point.latitude),
            String(place.point.longitude),
            place.zoneId,
        ].joined(separator: "\t")
    }

    public static func decode(_ line: String) -> Place? {
        let parts = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 5,
              let lat = Double(parts[2]),
              let lon = Double(parts[3]),
              lat.isFinite, lon.isFinite,
              (-90.0...90.0).contains(lat),
              (-180.0...180.0).contains(lon),
              !parts[4].trimmingCharacters(in: .whitespaces).isEmpty else {
            return nil
        }
        return Place(name: parts[0], detail: parts[1], point: GeoPoint(latitude: lat, longitude: lon), zoneId: parts[4])
    }

    public static func encodeList(_ places: [Place]) -> String {
        places.map(encode).joined(separator: "\n")
    }

    public static func decodeList(_ text: String?) -> [Place] {
        guard let text, !text.isEmpty else { return [] }
        return text.components(separatedBy: .newlines).compactMap(decode)
    }

    private static func clean(_ text: String) -> String {
        var out = ""
        var inSep = false
        for ch in text {
            if ch == "\t" || ch == "\n" || ch == "\r" {
                if !inSep {
                    out.append(" ")
                    inSep = true
                }
            } else {
                out.append(ch)
                inSep = false
            }
        }
        return out.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

public struct SunState: Sendable, Equatable {
    public static let defaultPoleHeightM: Double = 2.0
    public static let minPoleHeightM: Double = 0.1
    public static let maxPoleHeightM: Double = 500.0
    public static let fallbackPlace = Place(
        name: "Greenwich",
        detail: "Royal Observatory, London",
        point: GeoPoint(latitude: 51.4769, longitude: -0.0005),
        zoneId: "Europe/London"
    )

    public let place: Place
    public let placeSource: PlaceSource
    public let epochMillis: Int64
    public let followNow: Bool
    public let poleHeightMeters: Double
    public let unit: LengthUnit

    public init(
        place: Place,
        placeSource: PlaceSource,
        epochMillis: Int64,
        followNow: Bool,
        poleHeightMeters: Double,
        unit: LengthUnit
    ) {
        self.place = place
        self.placeSource = placeSource
        self.epochMillis = epochMillis
        self.followNow = followNow
        self.poleHeightMeters = poleHeightMeters
        self.unit = unit
    }

    public var latitude: Double { place.point.latitude }
    public var longitude: Double { place.point.longitude }
    public var zoneId: String { place.zoneId }

    public var sun: SunPosition {
        SolarCalculator.position(epochMillis: epochMillis, latitude: latitude, longitude: longitude)
    }

    public var phase: SunPhase {
        SunPhase.of(altitude: sun.geometricAltitude)
    }

    public var shadow: Shadow? {
        Shadow.of(poleHeight: poleHeightMeters, sun: sun)
    }

    public var date: CalendarDate {
        SunCalendar.localDate(epochMillis: epochMillis, zoneId: zoneId)
    }

    public var day: SunDay {
        SunCalendar.sunDay(date: date, latitude: latitude, longitude: longitude, zoneId: zoneId)
    }

    public var minuteOfDay: Double {
        let local = SunCalendar.localDateTime(epochMillis: epochMillis, zoneId: zoneId)
        return Double(local.hour * 60 + local.minute)
    }

    public func timeText() -> String {
        SunCalendar.formatTime(epochMillis: epochMillis, zoneId: zoneId)
    }
}

public enum SunActions {
    public static func scrubTo(_ state: SunState, epochMillis: Int64) -> SunState {
        SunState(
            place: state.place,
            placeSource: state.placeSource,
            epochMillis: epochMillis,
            followNow: false,
            poleHeightMeters: state.poleHeightMeters,
            unit: state.unit
        )
    }

    public static func tick(_ state: SunState, nowMillis: Int64) -> SunState {
        guard state.followNow else { return state }
        return SunState(
            place: state.place,
            placeSource: state.placeSource,
            epochMillis: nowMillis,
            followNow: true,
            poleHeightMeters: state.poleHeightMeters,
            unit: state.unit
        )
    }

    public static func backToNow(_ state: SunState, nowMillis: Int64) -> SunState {
        SunState(
            place: state.place,
            placeSource: state.placeSource,
            epochMillis: nowMillis,
            followNow: true,
            poleHeightMeters: state.poleHeightMeters,
            unit: state.unit
        )
    }

    public static func selectDate(_ state: SunState, date: CalendarDate) -> SunState {
        SunState(
            place: state.place,
            placeSource: state.placeSource,
            epochMillis: SunCalendar.withDate(epochMillis: state.epochMillis, date: date, zoneId: state.zoneId),
            followNow: false,
            poleHeightMeters: state.poleHeightMeters,
            unit: state.unit
        )
    }

    public static func selectPlace(_ state: SunState, place: Place, source: PlaceSource, nowMillis: Int64) -> SunState {
        let nextMillis: Int64
        if state.followNow {
            nextMillis = nowMillis
        } else {
            let local = SunCalendar.localDateTime(epochMillis: state.epochMillis, zoneId: state.zoneId)
            nextMillis = SunCalendar.toEpochMillis(local, zoneId: place.zoneId)
        }
        return SunState(
            place: place,
            placeSource: source,
            epochMillis: nextMillis,
            followNow: state.followNow,
            poleHeightMeters: state.poleHeightMeters,
            unit: state.unit
        )
    }

    public static func setPoleHeight(_ state: SunState, meters: Double) -> SunState {
        SunState(
            place: state.place,
            placeSource: state.placeSource,
            epochMillis: state.epochMillis,
            followNow: state.followNow,
            poleHeightMeters: clampDouble(meters, SunState.minPoleHeightM, SunState.maxPoleHeightM),
            unit: state.unit
        )
    }

    public static func setUnit(_ state: SunState, unit: LengthUnit) -> SunState {
        SunState(
            place: state.place,
            placeSource: state.placeSource,
            epochMillis: state.epochMillis,
            followNow: state.followNow,
            poleHeightMeters: state.poleHeightMeters,
            unit: unit
        )
    }
}
