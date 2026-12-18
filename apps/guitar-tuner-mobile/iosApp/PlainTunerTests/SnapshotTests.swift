import PlainOssSnapshotTesting
import PlainTunerShared
import SwiftUI
import XCTest
@testable import PlainTuner

final class SnapshotTests: XCTestCase {
    private func makeState(
        tuning: Tuning = Tunings.shared.default,
        reading: TunerReading = TunerReading(
            hasSignal: true,
            levelDb: -22,
            targetIndex: KotlinInt(int: 1),
            noteMidi: KotlinInt(int: 45),
            cents: -14.0,
            hz: KotlinDouble(double: 109.1),
            heardMidi: KotlinInt(int: 45),
            state: .flat,
            unmatched: false,
            otherString: nil,
            noisy: false
        ),
        done: [KotlinBoolean] = [true, false, false, false, false, false].map { KotlinBoolean(bool: $0) },
        selected: Int32 = 0,
        style: DisplayStyle = .dial,
        mode: DetectMode = .auto,
        theme: ThemeChoice = .dark,
        tolerance: Int32 = 3,
        history: KotlinFloatArray = KotlinFloatArray(size: 0)
    ) -> TunerUiState {
        let settings = TunerSettings(
            a4: 440,
            tuningId: tuning.id,
            mode: mode,
            style: style,
            toleranceCents: tolerance,
            autoAdvance: true,
            haptics: true,
            lockSound: false,
            keepScreenOn: true,
            tone: .pluck,
            theme: theme,
            naming: .english,
            leftHanded: false,
            onboarded: true,
            recentTunings: []
        )
        return TunerUiState(
            tuning: tuning,
            reading: reading,
            done: done,
            selected: selected,
            lockCount: 2,
            history: history,
            settings: settings,
            customTunings: [],
            loaded: true,
            problem: .none,
            screen: .tuner
        )
    }

    @MainActor
    func testStandardSnapshotMatrixAndAccessibility() throws {
        let lightState = makeState(theme: .light)
        let darkState = makeState(theme: .dark)
        let rtlPreset = SnapshotPreset.rtl
        let arLocale = Locale(identifier: "ar")

        for device in SnapshotDevice.allCases {
            var captured: [String: Data] = [:]
            for preset in SnapshotPreset.standardMatrix {
                let state = (preset.name == "dark") ? darkState : lightState
                let locale = (preset.name == "rtl") ? arLocale : Locale(identifier: "en")
                let url = try SnapshotHarness.capture(
                    name: "tuner",
                    device: device,
                    preset: preset,
                    testCase: self
                ) {
                    TunerRootView(
                        state: state,
                        mic: .granted,
                        navPath: .constant([]),
                        onAction: { _ in },
                        onRequestMic: {},
                        onOpenSettings: {}
                    )
                    .environment(\.locale, locale)
                }
                captured[preset.name] = try Data(contentsOf: url)
            }
            if let light = captured["light"], let rt = captured["reduce-transparency"] {
                XCTAssertNotEqual(light, rt, "Reduce Transparency snapshot must differ from Light on \(device.rawValue)")
            }
            XCTAssertNotNil(rtlPreset)
        }
    }

    @MainActor
    func testAppStoreScreenshots() throws {
        let history = KotlinFloatArray(size: 180)
        for i in 0..<180 {
            let val = Float(-18.0 * (1.0 - Double(i) / 180.0) + 5.0 * sin(Double(i) / 8.0))
            history.set(index: Int32(i), value: val)
        }

        let dialState = makeState(
            reading: TunerReading(
                hasSignal: true, levelDb: -20, targetIndex: KotlinInt(int: 2),
                noteMidi: KotlinInt(int: 50), cents: -14.0, hz: KotlinDouble(double: 145.6),
                heardMidi: KotlinInt(int: 50), state: .flat, unmatched: false, otherString: nil, noisy: false
            ),
            done: [true, true, false, false, false, false].map { KotlinBoolean(bool: $0) },
            style: .dial,
            theme: .dark
        )

        let strobeState = makeState(
            reading: TunerReading(
                hasSignal: true, levelDb: -18, targetIndex: KotlinInt(int: 3),
                noteMidi: KotlinInt(int: 55), cents: 0.4, hz: KotlinDouble(double: 196.05),
                heardMidi: KotlinInt(int: 55), state: .inTune, unmatched: false, otherString: nil, noisy: false
            ),
            done: [true, true, true, true, false, false].map { KotlinBoolean(bool: $0) },
            style: .strobe,
            theme: .dark,
            tolerance: 1
        )

        let fieldState = makeState(
            reading: TunerReading(
                hasSignal: true, levelDb: -16, targetIndex: KotlinInt(int: 3),
                noteMidi: KotlinInt(int: 55), cents: 21.0, hz: KotlinDouble(double: 198.4),
                heardMidi: KotlinInt(int: 55), state: .sharp, unmatched: false, otherString: nil, noisy: false
            ),
            done: [true, true, false, false, false, false].map { KotlinBoolean(bool: $0) },
            style: .field,
            theme: .black
        )

        let traceState = makeState(
            reading: TunerReading(
                hasSignal: true, levelDb: -19, targetIndex: KotlinInt(int: 0),
                noteMidi: KotlinInt(int: 40), cents: -1.2, hz: KotlinDouble(double: 82.35),
                heardMidi: KotlinInt(int: 40), state: .inTune, unmatched: false, otherString: nil, noisy: false
            ),
            done: [true, false, false, false, false, false].map { KotlinBoolean(bool: $0) },
            selected: 0,
            style: .trace,
            mode: .pick,
            theme: .dark,
            history: history
        )

        let dropD = Tunings.shared.find(id: "dropd", custom: [])!
        let dropDState = makeState(
            tuning: dropD,
            reading: TunerReading(
                hasSignal: true, levelDb: -20, targetIndex: KotlinInt(int: 0),
                noteMidi: KotlinInt(int: 38), cents: 200.0, hz: KotlinDouble(double: 82.4),
                heardMidi: KotlinInt(int: 40), state: .sharp, unmatched: false, otherString: nil, noisy: false
            ),
            done: [false, false, false, false, false, false].map { KotlinBoolean(bool: $0) },
            selected: 0,
            style: .dial,
            mode: .pick,
            theme: .dark
        )

        let shots: [(String, TunerUiState)] = [
            ("01-dial", dialState),
            ("02-strobe", strobeState),
            ("03-field", fieldState),
            ("04-trace", traceState),
            ("05-dropd", dropDState),
        ]

        for device in SnapshotDevice.allCases {
            for (name, st) in shots {
                try SnapshotHarness.capture(name: name, device: device, preset: .dark, testCase: self) {
                    TunerRootView(
                        state: st,
                        mic: .granted,
                        navPath: .constant([]),
                        onAction: { _ in },
                        onRequestMic: {},
                        onOpenSettings: {}
                    )
                }
            }
            try SnapshotHarness.capture(name: "06-settings", device: device, preset: .dark, testCase: self) {
                NavigationStack {
                    SettingsView(settings: dialState.settings, onAction: { _ in })
                }
                .environment(\.tunerColors, TunerColors.dark)
            }
        }
    }

    func testLocalizedPluralStringsResolveCleanly() {
        let high1 = TunerStrings.plural("hint_too_high", count: 1)
        let high3 = TunerStrings.plural("hint_too_high", count: 3)
        XCTAssertFalse(high1.contains("%"))
        XCTAssertFalse(high3.contains("%"))
        XCTAssertTrue(high1.contains("1"))
        XCTAssertTrue(high3.contains("3"))

        let done6 = TunerStrings.doneTitle(stringsCount: 6)
        XCTAssertFalse(done6.contains("%"))
        XCTAssertTrue(done6.contains("6"))
    }

    func testUnmatchedA11yNeverAnnouncesCentsSharp() {
        let reading = TunerReading(
            hasSignal: true,
            levelDb: -22,
            targetIndex: nil,
            noteMidi: KotlinInt(int: 54),
            cents: 0.0,
            hz: KotlinDouble(double: 185.0),
            heardMidi: KotlinInt(int: 54),
            state: .idle,
            unmatched: true,
            otherString: nil,
            noisy: false
        )
        let a11y = TunerDisplayMath.shared.resolveReadingA11y(reading: reading, naming: .english)
        let hint = TunerDisplayMath.shared.resolveHint(
            reading: reading,
            tuning: Tunings.shared.default,
            mode: .auto,
            selected: 0,
            lockedCurrent: false,
            allDone: false,
            naming: .english
        )
        let desc = TunerStrings.readingA11yText(a11y, hint: hint)
        XCTAssertFalse(desc.contains("cents sharp"))
        XCTAssertTrue(desc.contains("F♯3") || desc.contains("F#3"))
    }

    @MainActor
    func testZeroGateMicPromptAndA4BadgeSnapshots() throws {
        let bass5 = Tunings.shared.find(id: "bass5", custom: []) ?? Tunings.shared.default
        let settings = TunerSettings(
            a4: 432,
            tuningId: bass5.id,
            mode: .pick,
            style: .dial,
            toleranceCents: 3,
            autoAdvance: true,
            haptics: true,
            lockSound: false,
            keepScreenOn: true,
            tone: .pluck,
            theme: .dark,
            naming: .english,
            leftHanded: false,
            onboarded: false,
            recentTunings: []
        )
        let state = TunerUiState(
            tuning: bass5,
            reading: TunerReading(
                hasSignal: false,
                levelDb: -120,
                targetIndex: KotlinInt(int: 0),
                noteMidi: bass5.notes[0],
                cents: 0.0,
                hz: nil,
                heardMidi: nil,
                state: .idle,
                unmatched: false,
                otherString: nil,
                noisy: false
            ),
            done: [true, false, true, false, false].map { KotlinBoolean(bool: $0) },
            selected: 0,
            lockCount: 2,
            history: KotlinFloatArray(size: 0),
            settings: settings,
            customTunings: [],
            loaded: true,
            problem: .none,
            screen: .tuner
        )
        for device in SnapshotDevice.allCases {
            try SnapshotHarness.capture(name: "07-zero-gate-a4", device: device, preset: .dark, testCase: self) {
                TunerRootView(
                    state: state,
                    mic: .canAsk,
                    navPath: .constant([]),
                    onAction: { _ in },
                    onRequestMic: {},
                    onOpenSettings: {}
                )
            }
        }
    }
}
