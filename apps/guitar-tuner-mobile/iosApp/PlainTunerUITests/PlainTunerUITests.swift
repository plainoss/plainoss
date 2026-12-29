import XCTest

final class PlainTunerUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    @MainActor
    func testMicBannerStatesAndRecovery() throws {
        // 1. Cold launch with mic undetermined -> inline "Allow microphone" banner (no onboarding)
        let appCanAsk = XCUIApplication()
        appCanAsk.launchArguments = ["--uitest", "--uitest-mic-can-ask"]
        appCanAsk.launch()

        let tuningChip = appCanAsk.buttons["tuner.tuningChip"]
        XCTAssertTrue(tuningChip.waitForExistence(timeout: 5))
        XCTAssertTrue(appCanAsk.buttons["tuner.problemBannerAction"].waitForExistence(timeout: 3))
        XCTAssertEqual(appCanAsk.buttons["tuner.problemBannerAction"].label, "Allow microphone")
        appCanAsk.terminate()

        // 2. Mic blocked -> inline "Open settings" banner
        let appBlocked = XCUIApplication()
        appBlocked.launchArguments = ["--uitest", "--uitest-mic-blocked"]
        appBlocked.launch()
        XCTAssertTrue(appBlocked.buttons["tuner.problemBannerAction"].waitForExistence(timeout: 5))
        XCTAssertEqual(appBlocked.buttons["tuner.problemBannerAction"].label, "Open settings")
        appBlocked.terminate()

        // 3. Mic unavailable -> inline "Try again" banner; tapping clears problem
        let appUnavailable = XCUIApplication()
        appUnavailable.launchArguments = ["--uitest", "--uitest-mic-unavailable"]
        appUnavailable.launch()
        let retryButton = appUnavailable.buttons["tuner.problemBannerAction"]
        XCTAssertTrue(retryButton.waitForExistence(timeout: 5))
        XCTAssertEqual(retryButton.label, "Try again")
        retryButton.tap()
        XCTAssertTrue(retryButton.waitForNonExistence(timeout: 3))
        appUnavailable.terminate()
    }

    @MainActor
    func testFullNavigationMetersHeadstockTuningsCustomEditorReferenceAndSettings() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--uitest", "--uitest-mic-granted"]
        app.launch()

        let tuningChip = app.buttons["tuner.tuningChip"]
        XCTAssertTrue(tuningChip.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["tuner.problemBannerAction"].exists)

        // 1. Verify all 4 meter displays (Dial, Strobe, Field, Trace)
        XCTAssertTrue(app.otherElements["display.dial"].waitForExistence(timeout: 3))

        for (styleName, displayId) in [
            ("Strobe", "display.strobe"),
            ("Field", "display.field"),
            ("Trace", "display.trace"),
            ("Dial", "display.dial"),
        ] {
            app.buttons["tuner.settingsButton"].tap()
            let picker = app.segmentedControls["settings.displayPicker"]
            XCTAssertTrue(picker.waitForExistence(timeout: 3))
            picker.buttons[styleName].tap()
            app.navigationBars.buttons.element(boundBy: 0).tap()
            XCTAssertTrue(app.otherElements[displayId].waitForExistence(timeout: 3), "Expected \(displayId) after selecting \(styleName)")
        }

        // 2. Headstock peg tap switches to Manual (Pick) mode & long-press plays tone
        let modePicker = app.segmentedControls["tuner.modePicker"]
        XCTAssertTrue(modePicker.waitForExistence(timeout: 3))
        let peg0 = app.buttons["headstock.peg.0"]
        XCTAssertTrue(peg0.waitForExistence(timeout: 3))
        peg0.tap()
        XCTAssertTrue(modePicker.buttons["Manual"].isSelected)
        peg0.press(forDuration: 0.7)
        modePicker.buttons["Auto"].tap()

        // 3. TuningsSheet -> Ukulele CustomTuningEditor -> cancel without saving
        tuningChip.tap()
        let instPicker = app.segmentedControls["tunings.instrumentPicker"]
        XCTAssertTrue(instPicker.waitForExistence(timeout: 3))
        instPicker.buttons["Ukulele"].tap()
        app.buttons["tunings.newCustom"].tap()

        let nameField = app.textFields["custom.nameField"]
        XCTAssertTrue(nameField.waitForExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["String 4"].exists)
        XCTAssertFalse(app.staticTexts["String 5"].exists)
        // Cancel via navigation Back without saving
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(tuningChip.waitForExistence(timeout: 3))
        XCTAssertTrue(tuningChip.label.contains("Standard"))

        // 4. Create custom Bass tuning, save, delete, and Undo
        tuningChip.tap()
        XCTAssertTrue(instPicker.waitForExistence(timeout: 3))
        instPicker.buttons["Bass"].tap()
        app.buttons["tunings.newCustom"].tap()
        XCTAssertTrue(nameField.waitForExistence(timeout: 3))
        nameField.tap()
        nameField.typeText("My Bass")
        app.buttons["custom.saveButton"].tap()

        XCTAssertTrue(tuningChip.waitForExistence(timeout: 3))
        XCTAssertTrue(tuningChip.label.contains("My Bass"))

        tuningChip.tap()
        XCTAssertTrue(instPicker.waitForExistence(timeout: 3))
        instPicker.buttons["Bass"].tap()
        let deleteBtn = app.buttons["Delete My Bass"]
        XCTAssertTrue(deleteBtn.waitForExistence(timeout: 3))
        deleteBtn.tap()

        let undoBtn = app.buttons["tuner.undoButton"]
        XCTAssertTrue(undoBtn.waitForExistence(timeout: 3))
        undoBtn.tap()
        XCTAssertTrue(app.buttons["Delete My Bass"].waitForExistence(timeout: 3))
        app.buttons["tunings.done"].tap()
        XCTAssertTrue(tuningChip.waitForExistence(timeout: 3))
        XCTAssertTrue(tuningChip.label.contains("My Bass"))

        // Reopen TuningsSheet and pick Standard from Recent tunings
        tuningChip.tap()
        let recentStd = app.buttons["tunings.recent.std"]
        XCTAssertTrue(recentStd.waitForExistence(timeout: 3))
        recentStd.tap()
        XCTAssertTrue(tuningChip.waitForExistence(timeout: 3))
        XCTAssertTrue(tuningChip.label.contains("Standard"))

        // 5. Reference tones + back navigation
        app.buttons["tuner.referenceButton"].tap()
        let refCard = app.buttons["reference.string.0"]
        XCTAssertTrue(refCard.waitForExistence(timeout: 3))
        refCard.tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.otherElements["display.dial"].waitForExistence(timeout: 3))

        // 6. Settings: A4 calibration -> A4 badge on Tuner -> tap badge reopens Settings
        app.buttons["tuner.settingsButton"].tap()
        let a432 = app.buttons["settings.a4.432"]
        XCTAssertTrue(a432.waitForExistence(timeout: 3))
        if UIDevice.current.userInterfaceIdiom == .pad {
            XCTAssertFalse(app.switches["Vibrate when in tune"].exists)
        }
        a432.tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()

        let badge = app.buttons["tuner.a4Badge"]
        XCTAssertTrue(badge.waitForExistence(timeout: 3))
        badge.tap()
        XCTAssertTrue(app.buttons["settings.a4.440"].waitForExistence(timeout: 3))
        app.buttons["settings.a4.440"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.otherElements["display.dial"].waitForExistence(timeout: 3))
    }

    @MainActor
    func testSeededRtlRendersCleanly() throws {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-seeded",
            "--uitest-style=dial",
            "--uitest-theme=dark",
            "-AppleLanguages", "(ar)",
            "-AppleLocale", "ar",
        ]
        app.launch()

        XCTAssertTrue(app.otherElements["display.dial"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["headstock.peg.0"].waitForExistence(timeout: 3))
        attachScreenshot(name: "qa-rtl-ar.png")
    }

    @MainActor
    func testAllDoneBannerDoesNotOverlapHeaderOrPicker() throws {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-seeded",
            "--uitest-style=dial",
            "--uitest-theme=black",
            "--uitest-cents=-4.0",
            "--uitest-note-index=2",
            "--uitest-done=1,1,1,1,1,1",
        ]
        app.launch()

        let tuningChip = app.buttons["tuner.tuningChip"]
        XCTAssertTrue(tuningChip.waitForExistence(timeout: 5))

        let tuneAgain = app.buttons["tuner.tuneAgainButton"]
        XCTAssertTrue(tuneAgain.waitForExistence(timeout: 5))

        let chipFrame = tuningChip.frame
        let bannerFrame = app.otherElements["tuner.doneBanner"].exists
            ? app.otherElements["tuner.doneBanner"].frame
            : tuneAgain.frame
        XCTAssertGreaterThanOrEqual(
            bannerFrame.minY,
            chipFrame.maxY - 1,
            "DoneBanner (\(bannerFrame)) overlapped TuningChip (\(chipFrame))"
        )

        let stylePicker = app.segmentedControls["tuner.stylePicker"]
        if stylePicker.exists {
            XCTAssertLessThanOrEqual(
                bannerFrame.maxY,
                stylePicker.frame.minY + 1,
                "DoneBanner (\(bannerFrame)) overlapped DisplayStylePicker (\(stylePicker.frame))"
            )
        }

        attachScreenshot(name: "qa-all-done.png")
        app.terminate()

        app.launch()
        XCTAssertTrue(tuneAgain.waitForExistence(timeout: 5))
        tuneAgain.tap()
        XCTAssertTrue(tuneAgain.waitForNonExistence(timeout: 3))
    }

    @MainActor
    func testSeededAppStoreAndVisualMatrix() throws {
        let scenarios: [(name: String, expectedId: String, args: [String])] = [
            (
                "01-dial.png",
                "display.dial",
                ["--uitest", "--uitest-seeded", "--uitest-style=dial", "--uitest-tuning=std", "--uitest-theme=dark", "--uitest-cents=-8.4", "--uitest-note-index=3", "--uitest-done=1,1,1,0,0,0"]
            ),
            (
                "02-strobe.png",
                "display.strobe",
                ["--uitest", "--uitest-seeded", "--uitest-style=strobe", "--uitest-tuning=std", "--uitest-theme=dark", "--uitest-cents=0.4", "--uitest-note-index=3", "--uitest-done=1,1,1,1,0,0"]
            ),
            (
                "03-field.png",
                "display.field",
                ["--uitest", "--uitest-seeded", "--uitest-style=field", "--uitest-tuning=dropd", "--uitest-theme=dark", "--uitest-mode=pick", "--uitest-cents=18.0", "--uitest-note-index=0", "--uitest-done=0,0,0,0,0,0"]
            ),
            (
                "04-trace.png",
                "display.trace",
                ["--uitest", "--uitest-seeded", "--uitest-style=trace", "--uitest-tuning=std", "--uitest-theme=dark", "--uitest-cents=-1.8", "--uitest-note-index=4", "--uitest-done=1,1,1,1,1,0"]
            ),
            (
                "05-settings.png",
                "settings.displayPicker",
                ["--uitest", "--uitest-seeded", "--uitest-style=dial", "--uitest-tuning=std", "--uitest-theme=dark", "--uitest-screen=settings"]
            ),
            (
                "qa-light-a432.png",
                "tuner.a4Badge",
                ["--uitest", "--uitest-seeded", "--uitest-style=dial", "--uitest-theme=light", "--uitest-a4=432", "--uitest-cents=-6.0", "--uitest-note-index=2", "--uitest-done=1,1,0,0,0,0"]
            ),
            (
                "qa-mic-banner.png",
                "tuner.problemBannerAction",
                ["--uitest", "--uitest-mic-can-ask"]
            ),
        ]

        for scenario in scenarios {
            let app = XCUIApplication()
            app.launchArguments = scenario.args
            app.launch()
            if scenario.expectedId == "display.dial" || scenario.expectedId == "display.strobe" || scenario.expectedId == "display.field" || scenario.expectedId == "display.trace" {
                XCTAssertTrue(app.otherElements[scenario.expectedId].waitForExistence(timeout: 5), "Missing \(scenario.expectedId) in \(scenario.name)")
            } else if scenario.expectedId == "settings.displayPicker" {
                XCTAssertTrue(app.segmentedControls[scenario.expectedId].waitForExistence(timeout: 5), "Missing \(scenario.expectedId) in \(scenario.name)")
            } else {
                XCTAssertTrue(app.buttons[scenario.expectedId].waitForExistence(timeout: 5), "Missing \(scenario.expectedId) in \(scenario.name)")
            }
            attachScreenshot(name: scenario.name)
            app.terminate()
        }
    }

    @MainActor
    private func attachScreenshot(name: String) {
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
