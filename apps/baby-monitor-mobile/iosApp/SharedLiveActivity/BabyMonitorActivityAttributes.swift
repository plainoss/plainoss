import ActivityKit
import Foundation

struct BabyMonitorActivityAttributes: ActivityAttributes {
    public struct ContentState: Codable, Hashable {
        var roleLabel: String
        var statusText: String
        var isAlert: Bool
    }

    var babyName: String
}
