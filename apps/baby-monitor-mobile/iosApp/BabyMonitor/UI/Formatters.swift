import BabyMonitorShared
import Foundation

enum BmFormat {
    static func duration(_ ms: Int64) -> String {
        FormatKt.formatDuration(ms: ms)
    }

    static func clock(_ ms: Int64) -> String {
        FormatKt.formatClock(ms: ms)
    }

    static func timeOfDay(_ epochMs: Int64) -> String {
        FormatKt.formatTimeOfDay(epochMs: epochMs)
    }

    static func since(_ epochMs: Int64, now: Int64) -> String {
        FormatKt.formatSince(epochMs: epochMs, now: now)
    }

    static func isNightHour(_ epochMs: Int64) -> Bool {
        FormatKt.isNightHour(epochMs: epochMs)
    }

    static func checkNumberText(_ check: String) -> String {
        FormatKt.checkNumberText(check: check)
    }

    static func friendlyName(_ raw: String) -> String? {
        FormatKt.friendlyName(name: raw)
    }
}
