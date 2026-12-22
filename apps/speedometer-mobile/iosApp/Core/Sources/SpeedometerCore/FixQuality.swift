import Foundation

public enum FixQuality: String, Sendable, Equatable {
    case searching = "Searching"
    case weak = "Weak"
    case good = "Good"

    public static let goodMaxAccuracyM = 12.0
    public static let goodMinSats = 6

    public static func of(hAccM: Double?, satsUsed: Int?, stale: Bool) -> FixQuality {
        if stale || hAccM == nil {
            return .searching
        }
        guard let hAccM else { return .searching }
        let satsOk = satsUsed == nil || (satsUsed ?? 0) <= 0 || (satsUsed ?? 0) >= goodMinSats
        return (hAccM <= goodMaxAccuracyM && satsOk) ? .good : .weak
    }
}
