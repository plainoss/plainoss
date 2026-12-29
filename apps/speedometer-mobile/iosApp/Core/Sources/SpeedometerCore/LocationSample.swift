import Foundation

public struct LocationSample: Sendable, Equatable {
    public let elapsedMs: Int64
    public let lat: Double
    public let lon: Double
    public let hAccM: Double
    public let speedMps: Double?
    public let speedAccMps: Double?
    public let bearingDeg: Double?
    public let bearingAccDeg: Double?
    public let altMslM: Double?
    public let vAccM: Double?
    public let satsUsed: Int?
    public let satsVisible: Int?

    public init(
        elapsedMs: Int64,
        lat: Double,
        lon: Double,
        hAccM: Double,
        speedMps: Double? = nil,
        speedAccMps: Double? = nil,
        bearingDeg: Double? = nil,
        bearingAccDeg: Double? = nil,
        altMslM: Double? = nil,
        vAccM: Double? = nil,
        satsUsed: Int? = nil,
        satsVisible: Int? = nil
    ) {
        self.elapsedMs = elapsedMs
        self.lat = lat
        self.lon = lon
        self.hAccM = hAccM
        self.speedMps = speedMps
        self.speedAccMps = speedAccMps
        self.bearingDeg = bearingDeg
        self.bearingAccDeg = bearingAccDeg
        self.altMslM = altMslM
        self.vAccM = vAccM
        self.satsUsed = satsUsed
        self.satsVisible = satsVisible
    }
}
