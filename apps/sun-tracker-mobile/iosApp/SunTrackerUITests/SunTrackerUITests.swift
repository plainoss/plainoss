import XCTest

@MainActor
final class SunTrackerUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private func selectTab(_ title: String, in app: XCUIApplication) {
        let tabBarButton = app.tabBars.buttons[title]
        if tabBarButton.exists {
            tabBarButton.tap()
            return
        }
        let button = app.buttons[title].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 5), "Expected tab '\(title)'")
        button.tap()
    }

    func testFullMultiTabJourney() {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-clock=1795865400000",
            "--uitest-compass-unreliable",
        ]
        app.launch()

        // 1. Cold launch lands directly on Sky with Greenwich fallback card.
        XCTAssertTrue(app.staticTexts["sky_time"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["sky_phase"].exists)
        XCTAssertTrue(app.buttons["sky_use_location"].exists)
        XCTAssertTrue(app.buttons["sky_search"].exists)

        // 2. Scrub TimeRibbon -> NowChip appears -> tap Now.
        let ribbon = app.otherElements["time_ribbon"]
        XCTAssertTrue(ribbon.waitForExistence(timeout: 3))
        ribbon.swipeLeft()
        let nowChip = app.buttons["now_chip"]
        XCTAssertTrue(nowChip.waitForExistence(timeout: 3))
        nowChip.tap()

        // 3. Open YearStrip via DateBar and dismiss via Done.
        let dateButton = app.buttons["date_button"]
        XCTAssertTrue(dateButton.exists)
        dateButton.tap()
        let yearDone = app.buttons["year_strip_done"]
        XCTAssertTrue(yearDone.waitForExistence(timeout: 3))
        yearDone.tap()

        // 4. Open LocationSearchSheet, verify offline retry, then search & select Munich.
        XCTAssertFalse(yearDone.waitForExistence(timeout: 2))
        let locationChip = app.buttons["location_chip"]
        XCTAssertTrue(locationChip.waitForExistence(timeout: 3))
        locationChip.tap()
        let searchField = app.searchFields.firstMatch
        XCTAssertTrue(searchField.waitForExistence(timeout: 5))
        searchField.tap()
        searchField.typeText("offline\n")
        XCTAssertTrue(app.buttons["Try again"].waitForExistence(timeout: 5))

        searchField.tap()
        let clearButton = searchField.buttons["Clear text"]
        if clearButton.exists {
            clearButton.tap()
        } else if let existing = searchField.value as? String, !existing.isEmpty {
            let clearString = String(repeating: XCUIKeyboardKey.delete.rawValue, count: existing.count)
            searchField.typeText(clearString)
        }
        searchField.typeText("Munich\n")
        let firstResult = app.buttons["search_result_0"]
        XCTAssertTrue(firstResult.waitForExistence(timeout: 5))
        firstResult.tap()

        // Fallback card disappears after picking Munich; favorite toggle works.
        XCTAssertFalse(app.buttons["sky_use_location"].waitForExistence(timeout: 1))
        let favButton = app.buttons["sky_favorite"]
        XCTAssertTrue(favButton.exists)
        favButton.tap()

        // 5. Switch to Map tab, open ShadowPanel, switch unit, and open MapStyle menu.
        selectTab("Map", in: app)
        let toggleDetails = app.buttons["map_toggle_details"]
        XCTAssertTrue(toggleDetails.waitForExistence(timeout: 5))
        toggleDetails.tap()

        let poleField = app.textFields["pole_height_field"]
        XCTAssertTrue(poleField.waitForExistence(timeout: 3))
        app.segmentedControls["unit_toggle"].buttons["feet"].tap()
        XCTAssertTrue(app.staticTexts["map_shadow_length"].waitForExistence(timeout: 3))

        let styleButton = app.buttons["map_style_button"]
        XCTAssertTrue(styleButton.exists)
        styleButton.tap()
        let darkOption = app.buttons["Dark"]
        XCTAssertTrue(darkOption.waitForExistence(timeout: 3))
        darkOption.tap()

        XCTAssertTrue(app.buttons["map_show_pin"].exists)

        // 6. Switch to AR tab, dismiss compass hint, test Find Sun and Align panel.
        selectTab("AR", in: app)
        let findSun = app.buttons["ar_find_sun"]
        XCTAssertTrue(findSun.waitForExistence(timeout: 5))
        findSun.tap()

        let alignButton = app.buttons["ar_align"]
        XCTAssertTrue(alignButton.exists)
        alignButton.tap()

        let setButton = app.buttons["ar_align_set"]
        XCTAssertTrue(setButton.waitForExistence(timeout: 3))
        setButton.tap()

        // Button now reflects aligned state; tap again and Reset.
        XCTAssertTrue(app.buttons["ar_align"].waitForExistence(timeout: 3))
        app.buttons["ar_align"].tap()
        let resetButton = app.buttons["ar_align_reset"]
        XCTAssertTrue(resetButton.waitForExistence(timeout: 3))
        resetButton.tap()

        // 7. Switch back to Sky tab.
        selectTab("Sky", in: app)
        XCTAssertTrue(app.staticTexts["sky_time"].waitForExistence(timeout: 3))
    }

    func testArCameraExplanationFlow() {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-place=munich",
            "--uitest-clock=1795865400000",
            "--uitest-ar-needs-explanation",
        ]
        app.launch()

        selectTab("AR", in: app)
        let drawnSkyBtn = app.buttons["ar_camera_use_drawn_sky"]
        XCTAssertTrue(drawnSkyBtn.waitForExistence(timeout: 5))
        drawnSkyBtn.tap()

        XCTAssertTrue(app.buttons["ar_find_sun"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Use camera"].exists)
    }
}
