import Foundation

public final class RoomLevel: @unchecked Sendable {
    public static let framesPerSecond = 50
    public static let loudPart: Float = 0.9
    public static let floorPart: Float = 0.1
    public static let usualPart: Float = 0.2
    public static let windowSeconds = 180
    public static let warmupSeconds = 5
    public static let quietestDb: Float = -60
    private static let ringSize = 16

    private var frames = [Float](repeating: 0, count: framesPerSecond)
    private var frameCount = 0
    private var floors = [Float](repeating: 0, count: windowSeconds)
    private var floorCount = 0
    private var nextFloor = 0
    private var seconds = 0

    public private(set) var usualDb: Float?

    private var above = [Float](repeating: 0, count: ringSize)
    private var written: Int64 = 0
    private var read: Int64 = 0
    private let lock = NSLock()

    public init() {}

    public func addFrame(db: Float) {
        frames[frameCount] = db
        frameCount += 1
        if frameCount < Self.framesPerSecond { return }
        frameCount = 0
        frames.sort()
        let loud = frames[Int(Float(Self.framesPerSecond) * Self.loudPart)]
        let floor = frames[Int(Float(Self.framesPerSecond) * Self.floorPart)]
        let prevUsual = usualDb

        floors[nextFloor] = floor
        nextFloor = (nextFloor + 1) % Self.windowSeconds
        if floorCount < Self.windowSeconds { floorCount += 1 }
        var sortedFloors = Array(floors[0..<floorCount])
        sortedFloors.sort()
        let idx = Int(Float(floorCount - 1) * Self.usualPart)
        usualDb = max(sortedFloors[idx], Self.quietestDb)

        seconds += 1
        guard seconds > Self.warmupSeconds, let prevUsual else { return }
        lock.lock()
        let w = written
        above[Int(w % Int64(Self.ringSize))] = loud - prevUsual
        written = w + 1
        lock.unlock()
    }

    public func takeSeconds() -> [Float] {
        lock.lock()
        defer { lock.unlock() }
        let w = written
        let from = max(read, w - Int64(Self.ringSize))
        read = w
        guard w > from else { return [] }
        return (from..<w).map { above[Int($0 % Int64(Self.ringSize))] }
    }
}
