import XCTest
@testable import TunerCore

final class TunerCoreTests: XCTestCase {
    func testDisplayMathFormattingAndClamping() {
        XCTAssertEqual(TunerDisplayMath.centsText(reading: TunerReading(hasSignal: true, cents: 12.6)), "+13¢")
        XCTAssertEqual(TunerDisplayMath.centsText(reading: TunerReading(hasSignal: true, cents: -4.2)), "−4¢")
        XCTAssertEqual(TunerDisplayMath.centsText(reading: TunerReading(hasSignal: true, cents: -4.2), fine: true), "−4.2¢")
        XCTAssertEqual(TunerDisplayMath.centsText(reading: TunerReading(hasSignal: true, cents: 0.0)), "±0¢")
        XCTAssertEqual(TunerDisplayMath.centsText(reading: TunerReading(hasSignal: false)), "—")

        XCTAssertEqual(TunerDisplayMath.hzText(82.41), "82.4 Hz")
        XCTAssertEqual(TunerDisplayMath.hzText(1234.56), "1234.6 Hz")

        XCTAssertEqual(TunerDisplayMath.dialAngle(cents: -60), -63.75, accuracy: 1e-6)
        XCTAssertEqual(TunerDisplayMath.dialAngle(cents: 60), 63.75, accuracy: 1e-6)
        XCTAssertEqual(TunerDisplayMath.dialAngle(cents: 10), 30, accuracy: 1e-6)

        XCTAssertEqual(TunerDisplayMath.noteParts(midi: 61, naming: .english), NoteParts(letter: "C", accidental: "♯", octave: "4"))
        XCTAssertEqual(TunerDisplayMath.noteParts(midi: 57, naming: .solfege), NoteParts(letter: "La", accidental: "", octave: "3"))

        XCTAssertEqual(TunerDisplayMath.sanitizeCustomTuningName("Open\n\rG|"), "Open  G ")
    }

    func testDisplayMathHintsAndA11y() {
        let baseReading = TunerReading()
        XCTAssertEqual(
            TunerDisplayMath.resolveHint(
                reading: baseReading,
                tuning: Tunings.default,
                mode: .auto,
                selected: 0,
                lockedCurrent: false,
                allDone: false,
                naming: .english
            ),
            .playAny
        )

        let chromaticIdle = TunerReading(hasSignal: false, noteMidi: 40, state: .flat)
        XCTAssertEqual(
            TunerDisplayMath.resolveHint(
                reading: chromaticIdle,
                tuning: Tunings.default,
                mode: .chromatic,
                selected: 0,
                lockedCurrent: false,
                allDone: false,
                naming: .english
            ),
            .chromaticIdle
        )
        XCTAssertEqual(TunerDisplayMath.resolveReadingA11y(reading: chromaticIdle, naming: .english), .noSignal)

        let inTuneReading = TunerReading(hasSignal: true, targetIndex: 0, noteMidi: 40, cents: 0.4, heardMidi: 40, state: .inTune)
        XCTAssertEqual(TunerDisplayMath.resolveStrobeHint(reading: inTuneReading, baseHint: .inTune), .still)
        XCTAssertEqual(
            TunerDisplayMath.resolveReadingA11y(reading: inTuneReading, naming: .english),
            .inTune(noteName: "E2")
        )

        XCTAssertEqual(TunerDisplayMath.listeningDotLevel(levelDb: -80), 0, accuracy: 1e-6)
        XCTAssertEqual(TunerDisplayMath.listeningDotLevel(levelDb: 0), 1, accuracy: 1e-6)
        XCTAssertEqual(TunerDisplayMath.fieldAccentAlpha(reading: inTuneReading), 0.55, accuracy: 1e-6)
        XCTAssertEqual(TunerDisplayMath.fieldLevelOffset(reading: TunerReading(hasSignal: true, cents: -10)), 26, accuracy: 1e-6)
        XCTAssertEqual(
            TunerDisplayMath.resolveHint(
                reading: TunerReading(hasSignal: true, noteMidi: 40, cents: 120, state: .sharp),
                tuning: Tunings.default,
                mode: .auto,
                selected: 0,
                lockedCurrent: false,
                allDone: false,
                naming: .english
            ),
            .tooHigh(semitones: 1)
        )
        XCTAssertEqual(
            TunerDisplayMath.resolveHint(
                reading: TunerReading(hasSignal: true, noteMidi: 40, cents: -120, state: .flat),
                tuning: Tunings.default,
                mode: .auto,
                selected: 0,
                lockedCurrent: false,
                allDone: false,
                naming: .english
            ),
            .farLow(semitones: 1)
        )
    }

    func testTuningPresetsAndEngineClearProgress() {
        XCTAssertEqual(Tunings.guitar.count, 11)
        XCTAssertEqual(Tunings.bass.count, 5)
        XCTAssertEqual(Tunings.ukulele.count, 4)
        XCTAssertEqual(Tunings.all.count, 20)

        let engine = TunerEngine()
        _ = engine.onReading(PitchReading(hz: Pitches.hz(40), clarity: 0.95, levelDb: -20), nowMs: 0)
        let locked = engine.onReading(PitchReading(hz: Pitches.hz(40), clarity: 0.95, levelDb: -20), nowMs: 500)
        XCTAssertEqual(locked.lockCount, 1)
        XCTAssertTrue(locked.done[0])

        engine.clearProgress()
        XCTAssertEqual(engine.state.lockCount, 1)
        XCTAssertFalse(engine.state.done[0])
    }
}
