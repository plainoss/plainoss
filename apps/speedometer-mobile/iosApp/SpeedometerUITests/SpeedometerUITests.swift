import XCTest

@MainActor
final class SpeedometerUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testPermissionGateStatesAndServicesOff() {
        // 1. Fresh install LocationGateView -> Allow -> Live
        let app = XCUIApplication()
        app.launchArguments = ["--uitest"]
        app.launch()

        let allowButton = app.buttons["location_allow_button"]
        XCTAssertTrue(allowButton.waitForExistence(timeout: 5))
        allowButton.tap()
        XCTAssertTrue(app.buttons["live_alert_button"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["live_hud_button"].exists)
        XCTAssertTrue(app.buttons["live_settings_button"].exists)
        XCTAssertTrue(app.buttons["live_stats_button"].exists)
        XCTAssertTrue(app.buttons["live_history_button"].exists)

        // 2. Denied -> Try again & Open settings
        let deniedApp = XCUIApplication()
        deniedApp.launchArguments = ["--uitest", "--uitest-denied"]
        deniedApp.launch()
        XCTAssertTrue(deniedApp.staticTexts["Speed needs your location"].waitForExistence(timeout: 5))
        XCTAssertTrue(deniedApp.buttons["location_try_again_button"].exists)
        XCTAssertTrue(deniedApp.buttons["location_open_settings_button"].exists)

        // 3. Approximate-only -> Try again & Open settings
        let approxApp = XCUIApplication()
        approxApp.launchArguments = ["--uitest", "--uitest-approx"]
        approxApp.launch()
        XCTAssertTrue(approxApp.staticTexts["Speed needs precise location"].waitForExistence(timeout: 5))
        XCTAssertTrue(approxApp.buttons["location_try_again_button"].exists)
        XCTAssertTrue(approxApp.buttons["location_open_settings_button"].exists)

        // 4. Precise granted + Location Services OFF -> Live with gps_off pill and gps_turn_on
        let offApp = XCUIApplication()
        offApp.launchArguments = ["--uitest", "--uitest-precise", "--uitest-services-off"]
        offApp.launch()
        XCTAssertTrue(offApp.staticTexts["Location off"].waitForExistence(timeout: 5))
        XCTAssertTrue(offApp.buttons["live_turn_on_location"].exists)
    }

    func testFullNavigationGaugesSheetsHudTripsAndSettings() {
        let app = XCUIApplication()
        app.launchArguments = ["--uitest", "--uitest-seeded"]
        app.launch()

        // 1. Live screen + 4 swipeable gauges (Numeral -> Dial -> Tape -> Ambient -> Numeral)
        let pager = app.collectionViews["live_gauge_pager"].firstMatch
        let unitButton = app.buttons["live_unit_button"]
        XCTAssertTrue(unitButton.waitForExistence(timeout: 5))
        for _ in 0..<3 {
            if pager.exists {
                pager.swipeLeft()
            } else {
                app.swipeLeft()
            }
        }
        for _ in 0..<3 {
            if pager.exists {
                pager.swipeRight()
            } else {
                app.swipeRight()
            }
        }

        // 2. Cycle unit: KM/H -> MPH -> KN -> KM/H
        XCTAssertTrue(unitButton.waitForExistence(timeout: 5))
        unitButton.tap()
        XCTAssertTrue(app.buttons["mph"].waitForExistence(timeout: 3) || app.staticTexts["MPH"].waitForExistence(timeout: 3))
        app.buttons["live_unit_button"].tap()
        XCTAssertTrue(app.buttons["kn"].waitForExistence(timeout: 3) || app.staticTexts["KN"].waitForExistence(timeout: 3))
        app.buttons["live_unit_button"].tap()
        XCTAssertTrue(app.buttons["km/h"].waitForExistence(timeout: 3) || app.staticTexts["KM/H"].waitForExistence(timeout: 3))

        // 3. Alert sheet: open, step +5, toggle off & back on, Done
        app.buttons["live_alert_button"].tap()
        let alertToggle = app.switches["alert_limit_toggle"]
        XCTAssertTrue(alertToggle.waitForExistence(timeout: 5))
        app.buttons["alert_step_plus5"].tap()
        XCTAssertTrue(app.staticTexts["125"].waitForExistence(timeout: 3))
        app.buttons["alert_step_minus1"].tap()
        XCTAssertTrue(app.staticTexts["124"].waitForExistence(timeout: 3))
        app.buttons["alert_done_button"].tap()
        XCTAssertTrue(app.buttons["live_alert_button"].waitForExistence(timeout: 3))

        // 4. Stats sheet: open, long-press Max tile to reset, toggle Speed-only, exit directly to Live without Stats
        app.buttons["live_stats_button"].tap()
        let maxTile = app.otherElements["stats_max_tile"]
        if maxTile.waitForExistence(timeout: 3) {
            maxTile.press(forDuration: 1.0)
        }
        let speedOnlySwitch = app.switches["stats_speed_only_toggle"]
        XCTAssertTrue(speedOnlySwitch.waitForExistence(timeout: 5))
        speedOnlySwitch.tap()

        let exitSpeedOnly = app.buttons["live_speed_only_exit"]
        XCTAssertTrue(exitSpeedOnly.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["stats_done_button"].exists)
        exitSpeedOnly.tap()

        XCTAssertTrue(app.buttons["live_alert_button"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["stats_done_button"].exists)

        // 5. HUD: enter, toggle Mirror, exit
        app.buttons["live_hud_button"].tap()
        let hudMirror = app.buttons["hud_mirror_button"]
        XCTAssertTrue(hudMirror.waitForExistence(timeout: 5))
        hudMirror.tap()
        XCTAssertTrue(app.staticTexts["Mirror: off"].waitForExistence(timeout: 3))
        app.buttons["hud_exit_button"].tap()
        XCTAssertTrue(app.buttons["live_hud_button"].waitForExistence(timeout: 5))

        // 6. Trip controls: Pause -> Resume -> Stop -> Save
        app.buttons["live_trip_pause"].tap()
        let resumeBtn = app.buttons["live_trip_resume"]
        XCTAssertTrue(resumeBtn.waitForExistence(timeout: 3))
        resumeBtn.tap()
        let stopBtn = app.buttons["live_trip_stop"]
        XCTAssertTrue(stopBtn.waitForExistence(timeout: 3))
        stopBtn.tap()

        let saveBtn = app.buttons["summary_save_button"]
        XCTAssertTrue(saveBtn.waitForExistence(timeout: 5))
        saveBtn.tap()
        XCTAssertTrue(app.buttons["live_history_button"].waitForExistence(timeout: 5))

        // 7. History: open, verify Delete all confirmation dialog, dismiss, Done
        app.buttons["live_history_button"].tap()
        let deleteAllBtn = app.buttons["history_delete_all_button"]
        XCTAssertTrue(deleteAllBtn.waitForExistence(timeout: 5))
        deleteAllBtn.tap()
        XCTAssertTrue(app.staticTexts["It will be gone from this phone. This can't be undone."].waitForExistence(timeout: 3))
        if app.buttons["Keep"].exists {
            app.buttons["Keep"].tap()
        } else {
            let dismissRegions = app.otherElements.matching(identifier: "PopoverDismissRegion")
            if dismissRegions.count > 0 {
                dismissRegions.element(boundBy: dismissRegions.count - 1).tap()
            }
        }
        app.buttons["history_done_button"].tap()
        XCTAssertTrue(app.buttons["live_settings_button"].waitForExistence(timeout: 5))

        // 8. Settings: open, toggle True black, expand About & privacy, Done
        app.buttons["live_settings_button"].tap()
        let trueBlackSwitch = app.switches["settings_true_black_toggle"]
        XCTAssertTrue(trueBlackSwitch.waitForExistence(timeout: 5))
        trueBlackSwitch.tap()
        trueBlackSwitch.tap()

        let about = app.buttons["settings_about_disclosure"]
        if about.exists {
            about.tap()
            app.swipeUp()
            let mitPredicate = NSPredicate(format: "label CONTAINS 'MIT'")
            XCTAssertTrue(app.staticTexts.containing(mitPredicate).firstMatch.waitForExistence(timeout: 3))
        }
        app.buttons["settings_done_button"].tap()
        XCTAssertTrue(app.buttons["live_settings_button"].waitForExistence(timeout: 5))
    }

    func testTrivialTripDiscardsInOneTap() {
        let app = XCUIApplication()
        app.launchArguments = ["--uitest", "--uitest-precise"]
        app.launch()

        let startBtn = app.buttons["live_trip_start"]
        XCTAssertTrue(startBtn.waitForExistence(timeout: 5))
        startBtn.tap()

        let stopBtn = app.buttons["live_trip_stop"]
        XCTAssertTrue(stopBtn.waitForExistence(timeout: 5))
        stopBtn.tap()

        XCTAssertTrue(app.staticTexts["Very short trip"].waitForExistence(timeout: 5))
        let discardBtn = app.buttons["summary_discard_button"]
        XCTAssertTrue(discardBtn.exists)
        discardBtn.tap()
        XCTAssertTrue(app.buttons["live_trip_start"].waitForExistence(timeout: 5))
    }
}
