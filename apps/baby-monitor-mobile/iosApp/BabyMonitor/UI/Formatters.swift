import BabyMonitorShared
import Foundation

enum BmFormat {
    static func duration(_ ms: Int64) -> String {
        let s = max(0, ms / 1000)
        if s < 60 {
            return L10n.format("dur_sec", Int(s))
        } else if s < 3600 {
            return L10n.format("dur_min", Int(s / 60))
        } else {
            let h = Int(s / 3600)
            let m = Int((s % 3600) / 60)
            return m == 0 ? L10n.format("dur_hr", h) : L10n.format2("dur_hr_min", h, m)
        }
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

    static func isSameDay(_ epochMs: Int64, now: Int64) -> Bool {
        FormatKt.isSameDay(epochMs: epochMs, now: now)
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
