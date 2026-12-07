import os

/** Unified logging categories (Console.app, subsystem app.plainoss.babymonitor). */
enum Log {
    private static let subsystem = "app.plainoss.babymonitor"
    static let app = Logger(subsystem: subsystem, category: "app")
    static let audio = Logger(subsystem: subsystem, category: "audio")
    static let rtc = Logger(subsystem: subsystem, category: "webrtc")
    static let storage = Logger(subsystem: subsystem, category: "storage")
    static let camera = Logger(subsystem: subsystem, category: "camera")
}
