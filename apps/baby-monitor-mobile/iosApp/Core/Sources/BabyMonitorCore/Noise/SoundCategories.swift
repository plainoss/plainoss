import Foundation

public struct ClassifierScores: Sendable {
    public let scores: [Float]

    public init(scores: [Float]) {
        self.scores = scores
    }

    public func score(_ index: Int) -> Float {
        guard index >= 0 && index < scores.count else { return 0 }
        return scores[index]
    }

    public var cry: Float {
        max(score(SoundCategories.cryingSobbing), score(SoundCategories.babyCry))
    }

    public var baby: Float {
        SoundCategories.babySounds.reduce(0) { max($0, score($1)) }
    }

    public var heard: Heard {
        SoundCategories.of(self)
    }
}

public enum SoundCategories {
    public static let classes = 521
    public static let cryingSobbing = 19
    public static let babyCry = 20
    public static let present: Float = 0.2

    public static let classesOf: [(Heard, [Int])] = [
        (.baby, [4, 14, 15, 21, 22]),
        (.talking, [0, 1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13, 16, 17, 18, 63, 64, 65]),
        (.music, Array(24...32) + Array(132...276)),
        (.breathing, [23, 36, 37, 38, 39, 40, 41, 45]),
        (.coughing, [42, 43, 44, 54]),
    ]

    public static let babySounds: [Int] = [4, 14, 15, 21, 22, 1, 10, 29, 66]

    public static let background: Set<Int> = Set([279, 406, 407, 490, 494] + Array(500...510) + [514, 515, 520])

    private static let named: Set<Int> = {
        var set = background
        set.insert(cryingSobbing)
        set.insert(babyCry)
        for (_, indices) in classesOf {
            set.formUnion(indices)
        }
        return set
    }()

    public static let noise: [Int] = (0..<classes).filter { !named.contains($0) }

    private static let candidates: [(Heard, [Int])] = classesOf + [(.noise, noise)]

    public static func of(_ scores: ClassifierScores) -> Heard {
        if scores.cry >= present { return .crying }
        var best: Heard = .quiet
        var bestScore: Float = present
        for (heard, indices) in candidates {
            var s: Float = 0
            for idx in indices {
                let v = scores.score(idx)
                if v > s { s = v }
            }
            if s >= bestScore && (best == .quiet || s > bestScore) {
                best = heard
                bestScore = s
            }
        }
        return best
    }

    public static func roundScore(_ score: Float) -> Float {
        let clamped = min(1, max(0, score))
        return (clamped * 20).rounded() / 20
    }

    public static func top(_ scores: ClassifierScores, n: Int = HeardSound.topCount) -> [HeardSound] {
        (0..<classes)
            .map { (i: $0, s: scores.score($0)) }
            .sorted { $0.s > $1.s }
            .prefix(n)
            .map { HeardSound(i: $0.i, s: roundScore($0.s)) }
            .filter { $0.s > 0 }
    }
}

public final class HeardTracker {
    public static let holdMs: Int64 = 3_000
    public private(set) var heard: Heard = .quiet
    public private(set) var top: [HeardSound] = []
    private var heardAt: Int64 = 0

    public init() {}

    public func add(scores: ClassifierScores, nowMs: Int64) {
        top = SoundCategories.top(scores)
        let current = scores.heard
        if current != .quiet {
            heard = current
            heardAt = nowMs
        } else if nowMs - heardAt >= Self.holdMs {
            heard = .quiet
        }
    }
}
