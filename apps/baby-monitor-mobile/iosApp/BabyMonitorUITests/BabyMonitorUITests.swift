import XCTest

@MainActor
final class BabyMonitorUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private func launchApp(seeded: Bool = false, extraArgs: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        var args = seeded ? ["--uitest", "--uitest-seeded"] : ["--uitest"]
        args.append(contentsOf: extraArgs)
        app.launchArguments = args
        app.launch()
        return app
    }

    func testOptionBUnpairedBabyAndParentFlows() {
        let app = launchApp(seeded: false)

        // RoleChoice
        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 15))
        let babyCard = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Baby phone'")).firstMatch
        XCTAssertTrue(babyCard.exists)
        babyCard.tap()

        // NurserySetup (mic only) -> Allow -> NurseryPair
        XCTAssertTrue(app.staticTexts["Let it listen"].waitForExistence(timeout: 15))
        app.buttons["Allow"].tap()

        XCTAssertTrue(app.staticTexts["Scan this with your phone"].waitForExistence(timeout: 15))
        // 6-digit code must be hidden until "Show a code instead" is tapped.
        XCTAssertFalse(app.staticTexts["or type this code"].exists)
        let showCodeButton = app.buttons["Show a code instead"]
        XCTAssertTrue(showCodeButton.waitForExistence(timeout: 15))
        showCodeButton.tap()
        XCTAssertTrue(app.staticTexts["or type this code"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["4 8 2 9 1 3"].waitForExistence(timeout: 15))

        // Back to RoleChoice
        let backButton = app.buttons["Back"]
        XCTAssertTrue(backButton.waitForExistence(timeout: 15))
        backButton.tap()
        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 15))

        // ParentScan -> Type the code instead -> ParentCode -> Back to RoleChoice
        let parentCard = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Parent phone'")).firstMatch
        XCTAssertTrue(parentCard.waitForExistence(timeout: 15))
        parentCard.tap()
        XCTAssertTrue(app.staticTexts["Point at the baby phone"].waitForExistence(timeout: 15))
        app.buttons["Type the code instead"].tap()
        XCTAssertTrue(app.staticTexts["Enter the code"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.textFields["pairing_code_input"].exists)

        app.buttons["Scan instead"].tap()
        XCTAssertTrue(app.staticTexts["Point at the baby phone"].waitForExistence(timeout: 15))
        let parentBackButton = app.buttons["Back"]
        XCTAssertTrue(parentBackButton.waitForExistence(timeout: 15))
        parentBackButton.tap()
        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 15))
    }

    func testSeededParentGateNightModeSettingsAndNurseryStopDialog() {
        let app = launchApp(seeded: true)

        // Seeded Resume cards on RoleChoice
        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 5))
        let resumeBaby = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Resume Baby phone'")).firstMatch
        let resumeParent = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Resume Parent phone'")).firstMatch
        XCTAssertTrue(resumeBaby.exists)
        XCTAssertTrue(resumeParent.exists)

        // Choose Parent phone (explicit Connect/Start gate — does not auto-connect; Talk/Watch/Light hidden before Start)
        let parentCard = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Parent phone' AND NOT (label CONTAINS 'Resume')")).firstMatch
        parentCard.tap()
        XCTAssertTrue(app.buttons["parent_start_monitoring"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["talk_hold_tile"].exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Light'")).firstMatch.exists)

        // Start monitoring -> test center taps on hearsCard & tonightRow -> hold Talk -> LightSheet -> Night mode -> Settings -> Back
        app.buttons["parent_start_monitoring"].tap()
        let lightButton = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Light'")).firstMatch
        XCTAssertTrue(lightButton.waitForExistence(timeout: 5))

        let hearsCard = app.buttons["hears_card"]
        XCTAssertTrue(hearsCard.waitForExistence(timeout: 5))
        hearsCard.tap()
        XCTAssertTrue(app.navigationBars["What the nursery hears"].waitForExistence(timeout: 5))
        app.buttons["Done"].tap()

        let tonightRow = app.buttons["tonight_row"]
        XCTAssertTrue(tonightRow.waitForExistence(timeout: 5))
        tonightRow.tap()
        XCTAssertTrue(app.navigationBars["Tonight"].waitForExistence(timeout: 5))
        app.buttons["Done"].tap()

        let talkTile = app.buttons["talk_hold_tile"]
        XCTAssertTrue(talkTile.waitForExistence(timeout: 5))
        talkTile.press(forDuration: 0.35)

        lightButton.tap()
        XCTAssertTrue(app.staticTexts["Light in the nursery"].waitForExistence(timeout: 5))
        app.buttons["Soft"].tap()
        app.buttons["Done"].tap()

        // Toggle Night colours (Moonlight / Horizon)
        let nightButton = app.buttons["Night colours"]
        XCTAssertTrue(nightButton.waitForExistence(timeout: 5))
        nightButton.tap()

        // Open Settings and return
        app.buttons["Settings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        app.buttons["Done"].tap()

        // Back to RoleChoice
        app.buttons["Back"].tap()
        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 5))

        // Tap Resume Baby phone -> NurserySetup (mic not yet granted) -> Allow -> NurseryView -> Stop listening confirmation dialog
        let resumeBabyAgain = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Resume Baby phone'")).firstMatch
        resumeBabyAgain.tap()
        if app.staticTexts["Let it listen"].waitForExistence(timeout: 3) {
            app.buttons["Allow"].tap()
        }
        let stopListening = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Stop listening'")).firstMatch
        XCTAssertTrue(stopListening.waitForExistence(timeout: 5))
        stopListening.tap()

        XCTAssertTrue(app.staticTexts["Stop monitoring?"].waitForExistence(timeout: 5))
        app.buttons["Keep listening"].tap()
        XCTAssertTrue(stopListening.waitForExistence(timeout: 5))

        stopListening.tap()
        XCTAssertTrue(app.staticTexts["Stop monitoring?"].waitForExistence(timeout: 5))
        app.buttons["Stop"].tap()

        let startListening = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Start listening'")).firstMatch
        XCTAssertTrue(startListening.waitForExistence(timeout: 5))
    }

    func testPermissionDeniedStatesShowBothRetryAndOpenSettings() {
        let app = launchApp(seeded: false, extraArgs: ["--uitest-mic-denied", "--uitest-camera-denied"])

        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 5))
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Baby phone'")).firstMatch.tap()

        // Already-denied mic must immediately show Open Settings + Try again (not Allow).
        XCTAssertTrue(app.staticTexts["Let it listen"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Open Settings"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Try again"].exists)
        XCTAssertFalse(app.buttons["Allow"].exists)

        app.buttons["Back"].tap()
        XCTAssertTrue(app.staticTexts["Which phone is this?"].waitForExistence(timeout: 5))

        // Already-denied camera on ParentScan must show both Open Settings and Try again.
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Parent phone'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Point at the baby phone"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Open Settings"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Try again"].exists)
    }
}
