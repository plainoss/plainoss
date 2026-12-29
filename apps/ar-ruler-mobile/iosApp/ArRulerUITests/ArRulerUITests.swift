import XCTest

final class ArRulerUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    @MainActor
    func testPermissionCardAndPracticeFallbackStates() throws {
        // 1. Camera undetermined -> "Measure with your camera" + "Allow camera"
        let askApp = XCUIApplication()
        askApp.launchArguments = ["--uitest", "--uitest-camera-can-ask"]
        askApp.launch()

        let actionBtn = askApp.buttons["ruler.cameraCard.actionButton"]
        XCTAssertTrue(actionBtn.waitForExistence(timeout: 5))
        XCTAssertEqual(actionBtn.label, "Allow camera")
        XCTAssertFalse(askApp.buttons["ruler.cameraCard.openSettingsButton"].exists)

        // Tapping Allow camera in uitest simulates denial-once -> "Open app settings" appears
        actionBtn.tap()
        XCTAssertTrue(askApp.buttons["ruler.cameraCard.openSettingsButton"].waitForExistence(timeout: 3))
        askApp.terminate()

        // 2. Camera denied -> "Open app settings" visible immediately
        let deniedApp = XCUIApplication()
        deniedApp.launchArguments = ["--uitest", "--uitest-camera-denied"]
        deniedApp.launch()
        XCTAssertTrue(deniedApp.buttons["ruler.cameraCard.openSettingsButton"].waitForExistence(timeout: 5))
        deniedApp.terminate()

        // 3. Camera ARKit unsupported -> "Camera AR is unavailable", "Retry", and Practice fallback
        let unavailApp = XCUIApplication()
        unavailApp.launchArguments = ["--uitest", "--uitest-camera-unavailable"]
        unavailApp.launch()
        let retryBtn = unavailApp.buttons["ruler.cameraCard.actionButton"]
        XCTAssertTrue(retryBtn.waitForExistence(timeout: 5))
        XCTAssertEqual(retryBtn.label, "Retry")
        let practiceBtn = unavailApp.buttons["ruler.cameraCard.practiceButton"]
        XCTAssertTrue(practiceBtn.waitForExistence(timeout: 3))
        practiceBtn.tap()
        XCTAssertTrue(unavailApp.otherElements["ruler.practiceCanvas"].waitForExistence(timeout: 3))
        unavailApp.terminate()
    }

    @MainActor
    func testPracticeModesPointPlacementMoveUndoReopenClearAndSave() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--uitest", "--uitest-practice"]
        app.launch()

        let canvas = app.otherElements["ruler.practiceCanvas"]
        XCTAssertTrue(canvas.waitForExistence(timeout: 5))

        // Switch across all 4 modes
        for modeId in ["metric.mode.PATH", "metric.mode.AREA", "metric.mode.ANGLE", "metric.mode.DISTANCE"] {
            let modeBtn = app.buttons[modeId]
            XCTAssertTrue(modeBtn.waitForExistence(timeout: 3))
            modeBtn.tap()
        }

        // Distance mode: tap + twice (or canvas taps) -> Clear -> Undo toast restores points
        let addBtn = app.buttons["capture.addButton"]
        addBtn.tap()
        canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.72, dy: 0.42)).tap()
        let saveBtn = app.buttons["metric.primaryAction"]
        XCTAssertTrue(saveBtn.isEnabled)

        let clearBtn = app.buttons["capture.clearButton"]
        clearBtn.tap()
        let toastUndo = app.buttons["ruler.toast.action"]
        XCTAssertTrue(toastUndo.waitForExistence(timeout: 3))
        toastUndo.tap()
        XCTAssertTrue(saveBtn.isEnabled)

        // Area mode: place 3 distinct points -> Close area -> Reopen via Undo -> Close -> Save
        app.buttons["metric.mode.AREA"].tap()
        canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.28, dy: 0.34)).tap()
        canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.72, dy: 0.34)).tap()
        canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.72, dy: 0.48)).tap()

        XCTAssertEqual(saveBtn.label, "Close area")
        XCTAssertTrue(saveBtn.isEnabled)
        saveBtn.tap()

        // Undo button becomes "Reopen" when area is closed
        let undoBtn = app.buttons["capture.undoButton"]
        XCTAssertEqual(undoBtn.label, "Reopen area")
        undoBtn.tap()
        // Now reopened: primaryAction returns to "Close area", undo returns to "Undo last point"
        XCTAssertEqual(saveBtn.label, "Close area")
        XCTAssertEqual(undoBtn.label, "Undo last point")
        saveBtn.tap()

        // Expand details, select Move point 1, verify Cancel & Move, then cancel
        app.buttons["metric.detailsToggle"].tap()
        let moveChip0 = app.buttons["metric.movePoint.0"]
        XCTAssertTrue(moveChip0.waitForExistence(timeout: 3))
        moveChip0.tap()
        let cancelMove = app.buttons["metric.cancelMove"]
        XCTAssertTrue(cancelMove.waitForExistence(timeout: 3))
        XCTAssertEqual(addBtn.label, "Move selected point to target")
        cancelMove.tap()

        // Save area measurement
        XCTAssertEqual(saveBtn.label, "Save")
        saveBtn.tap()
        let toastMsg = app.staticTexts["ruler.toast.message"]
        XCTAssertTrue(toastMsg.waitForExistence(timeout: 3))
        XCTAssertTrue(toastMsg.label.hasPrefix("Saved"))
    }

    @MainActor
    func testHistorySheetUnitsSheetAndSettingsFlow() throws {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-practice",
            "--uitest-seeded",
            "--uitest-missing-photo",
            "--uitest-seed-count=25",
        ]
        app.launch()

        // 1. Open History sheet
        app.buttons["ruler.historyButton"].tap()
        let subtitle = app.staticTexts["history.subtitle"]
        XCTAssertTrue(subtitle.waitForExistence(timeout: 5))
        XCTAssertTrue(subtitle.label.contains("25"))

        // Open fullscreen photo modal and close via Done
        let photoBtn = app.buttons["history.photo.uitest-photo-1"]
        XCTAssertTrue(photoBtn.waitForExistence(timeout: 3))
        photoBtn.tap()
        let modalDone = app.buttons["history.photoModal.done"]
        XCTAssertTrue(modalDone.waitForExistence(timeout: 3))
        XCTAssertTrue(app.buttons["history.photoModal.share"].exists)
        modalDone.tap()

        // Rename via overflow menu (verify blank disables Save, 80-char cap)
        let moreBtn = app.buttons["history.more.uitest-photo-1"]
        XCTAssertTrue(moreBtn.waitForExistence(timeout: 3))
        moreBtn.tap()
        app.buttons["Rename"].tap()

        let alert = app.alerts["Rename measurement"]
        XCTAssertTrue(alert.waitForExistence(timeout: 3))
        let nameField = alert.textFields.firstMatch
        nameField.tap()
        if let existing = nameField.value as? String, !existing.isEmpty {
            let clearString = String(repeating: XCUIKeyboardKey.delete.rawValue, count: existing.count)
            nameField.typeText(clearString)
        }
        let renameSave = alert.buttons["Save"]
        XCTAssertFalse(renameSave.isEnabled)
        nameField.typeText("Island counter")
        XCTAssertTrue(renameSave.isEnabled)
        renameSave.tap()
        XCTAssertTrue(app.staticTexts["Island counter"].waitForExistence(timeout: 3))

        // Corrupt photo fallback + share_photo_error alert inside HistorySheet
        let corruptShare = app.buttons["history.share.uitest-corrupt-3"]
        if !corruptShare.exists {
            app.swipeUp()
        }
        XCTAssertTrue(corruptShare.waitForExistence(timeout: 3))
        corruptShare.tap()
        let shareErrAlert = app.alerts["Could not share photo"]
        XCTAssertTrue(shareErrAlert.waitForExistence(timeout: 3))
        shareErrAlert.buttons["OK"].tap()

        // Delete one record via overflow menu -> count drops to 24
        app.buttons["history.more.uitest-corrupt-3"].tap()
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Delete'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["history.subtitle"].label.contains("24"))

        // Clear all history -> confirmation dialog -> empty state
        app.buttons["history.clearButton"].tap()
        let clearConfirm = app.buttons["Clear history"].firstMatch
        // Confirmation dialog button is inside sheets/dialogs
        let dialogClear = app.sheets.buttons["Clear history"].exists
            ? app.sheets.buttons["Clear history"]
            : app.alerts.buttons["Clear history"]
        if dialogClear.waitForExistence(timeout: 3) {
            dialogClear.tap()
        } else {
            clearConfirm.tap()
        }
        XCTAssertTrue(app.staticTexts["No saved measurements"].waitForExistence(timeout: 3))
        app.buttons["history.doneButton"].tap()

        // 2. Units sheet: Distance mode -> Feet
        let unitBtn = app.buttons["ruler.unitButton"]
        unitBtn.tap()
        let feetRow = app.buttons["units.distance.FEET"]
        if !feetRow.waitForExistence(timeout: 3) {
            app.swipeUp()
        }
        XCTAssertTrue(feetRow.waitForExistence(timeout: 3))
        feetRow.tap()
        XCTAssertTrue(unitBtn.label.contains("ft"))

        // Angle mode -> Angle units appear FIRST in Units sheet
        app.buttons["metric.mode.ANGLE"].tap()
        unitBtn.tap()
        let radRow = app.buttons["units.angle.RADIANS"]
        let meterRow = app.buttons["units.distance.METERS"]
        XCTAssertTrue(radRow.waitForExistence(timeout: 3))
        XCTAssertTrue(meterRow.exists)
        XCTAssertLessThan(radRow.frame.minY, meterRow.frame.minY, "Angle units must appear first when in Angle mode")
        radRow.tap()
        XCTAssertTrue(unitBtn.label.contains("rad"))
    }

    @MainActor
    func testSettingsLimitShrinkConfirmationAndPresets() throws {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-practice",
            "--uitest-seeded",
            "--uitest-seed-count=25",
        ]
        app.launch()

        app.buttons["ruler.settingsButton"].tap()
        let limit20 = app.buttons["settings.limit.20"]
        XCTAssertTrue(limit20.waitForExistence(timeout: 5))
        limit20.tap()

        let confirmBtn = app.alerts.buttons["Delete older measurements"]
        XCTAssertTrue(confirmBtn.waitForExistence(timeout: 3))
        confirmBtn.tap()

        // Load a developer sample preset (Room · 4 × 3 m)
        let roomPreset = app.buttons["settings.preset.room"]
        if !roomPreset.exists {
            app.swipeUp()
        }
        XCTAssertTrue(roomPreset.waitForExistence(timeout: 3))
        roomPreset.tap()

        let detailsToggle = app.buttons["metric.detailsToggle"]
        XCTAssertTrue(detailsToggle.waitForExistence(timeout: 3))
        XCTAssertTrue(detailsToggle.label.contains("12"), "Expected 12 m² for Room preset, got \(detailsToggle.label)")
    }

    @MainActor
    func testSeededRtlRendersCleanly() throws {
        let app = XCUIApplication()
        app.launchArguments = [
            "--uitest",
            "--uitest-practice",
            "--uitest-preset=room",
            "--uitest-details",
            "-AppleLanguages", "(ar)",
            "-AppleLocale", "ar",
        ]
        app.launch()

        XCTAssertTrue(app.otherElements["ruler.practiceCanvas"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["metric.detailsToggle"].waitForExistence(timeout: 3))
        attachScreenshot(name: "qa-rtl-ar.png")
    }

    @MainActor
    func testXxlDynamicTypePermissionAndPracticeLayout() throws {
        // 1. Camera denied at Accessibility XXL -> Allow camera & Open app settings remain visible & reachable
        let deniedApp = XCUIApplication()
        deniedApp.launchArguments = [
            "--uitest",
            "--uitest-camera-denied",
            "--uitest-dynamic-type=ax2",
        ]
        deniedApp.launch()
        let allowBtn = deniedApp.buttons["ruler.cameraCard.actionButton"]
        let openSettingsBtn = deniedApp.buttons["ruler.cameraCard.openSettingsButton"]
        XCTAssertTrue(allowBtn.waitForExistence(timeout: 5))
        XCTAssertTrue(openSettingsBtn.waitForExistence(timeout: 3))
        XCTAssertTrue(allowBtn.isHittable)
        XCTAssertTrue(openSettingsBtn.isHittable)
        attachScreenshot(name: "qa-camera-denied-xxl.png")
        deniedApp.terminate()

        // 2. Practice Room with expanded details at Accessibility XXL -> Move point chips & all 4 modes remain visible
        let practiceApp = XCUIApplication()
        practiceApp.launchArguments = [
            "--uitest",
            "--uitest-practice",
            "--uitest-preset=room",
            "--uitest-details",
            "--uitest-dynamic-type=ax2",
        ]
        practiceApp.launch()
        XCTAssertTrue(practiceApp.otherElements["ruler.practiceCanvas"].waitForExistence(timeout: 5))
        XCTAssertTrue(practiceApp.buttons["metric.mode.DISTANCE"].waitForExistence(timeout: 3))
        XCTAssertTrue(practiceApp.buttons["metric.movePoint.0"].waitForExistence(timeout: 3))
        attachScreenshot(name: "qa-practice-xxl.png")
        practiceApp.terminate()
    }

    @MainActor
    func testAppStoreVisualScenarios() throws {
        let scenarios: [(name: String, expectedId: String, args: [String])] = [
            (
                "01-area-room.png",
                "ruler.practiceCanvas",
                ["--uitest", "--uitest-practice", "--uitest-preset=room"]
            ),
            (
                "02-angle-details.png",
                "metric.copyButton",
                ["--uitest", "--uitest-practice", "--uitest-preset=sloped", "--uitest-details"]
            ),
            (
                "03-history.png",
                "history.subtitle",
                ["--uitest", "--uitest-practice", "--uitest-seeded", "--uitest-sheet=history"]
            ),
            (
                "04-units.png",
                "units.distance.METERS",
                ["--uitest", "--uitest-practice", "--uitest-preset=room", "--uitest-sheet=units"]
            ),
        ]

        for scenario in scenarios {
            let app = XCUIApplication()
            app.launchArguments = scenario.args
            app.launch()
            if scenario.expectedId == "ruler.practiceCanvas" {
                XCTAssertTrue(app.otherElements[scenario.expectedId].waitForExistence(timeout: 5))
            } else if scenario.expectedId == "history.subtitle" {
                XCTAssertTrue(app.staticTexts[scenario.expectedId].waitForExistence(timeout: 5))
            } else {
                XCTAssertTrue(app.buttons[scenario.expectedId].waitForExistence(timeout: 5))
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
