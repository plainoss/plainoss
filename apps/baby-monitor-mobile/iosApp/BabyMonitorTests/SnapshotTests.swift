import BabyMonitorShared
import PlainOssSnapshotTesting
import PlainOssUI
import SwiftUI
import XCTest
@testable import BabyMonitor

@MainActor
final class SnapshotTests: XCTestCase {
    private func makeHost() -> IosControllerHost {
        IosControllerHost(platform: IosPlatform(), serverUrl: "http://127.0.0.1:1", strings: IosAlertStrings())
    }

    func testAccessibilityMatrixIPhone() throws {
        try assertMatrix(device: .iphone69)
    }

    func testAccessibilityMatrixIPad() throws {
        try assertMatrix(device: .ipad13)
    }

    private func assertMatrix(device: SnapshotDevice) throws {
        for preset in SnapshotPreset.standardMatrix {
            let url = try SnapshotHarness.capture(
                name: "mode-\(preset.name)",
                device: device,
                preset: preset,
                testCase: self
            ) {
                ModeView(
                    interrupted: nil,
                    nowMs: 1_796_247_600_000,
                    onBaby: {},
                    onParent: {},
                    onStartAgain: {},
                    onDismissInterrupted: {}
                )
                .environment(\.bmColors, .moonlight)
                .environment(\.plainReduceMotionOverride, true)
                .observeReduceMotion()
            }
            XCTAssertTrue(FileManager.default.fileExists(atPath: url.path))
        }
    }

    func testAppStoreScreenshots() throws {
        let host = makeHost()
        defer { host.dispose() }
        let app = host.controller.state.value
        let nowMs: Int64 = 1_796_247_600_000

        let quietUi = ParentUi(
            conn: ParentConnMonitoring.shared,
            link: LinkStatusOk.shared,
            signalUp: true,
            networkUp: true,
            everConnected: true,
            nurseryOnline: true,
            lastHeardAt: nowMs - 1_000,
            state: .quiet,
            stateSince: nowMs - 5_000,
            level: 0.08,
            battery: 88,
            charging: true,
            cameraOn: false,
            light: NightLight.companion.OFF,
            nurseryFront: false,
            canFlip: true,
            hasTorch: true,
            alert: nil,
            snoozedUntil: 0,
            call: .off,
            hearing: false,
            alertSound: false,
            relayed: false,
            roundTripMs: nil,
            watching: false,
            videoSound: false,
            videoActive: false,
            videoPinned: false,
            videoEndsAt: 0,
            videoRequestedAt: 0,
            talking: false,
            listenVolume: 0.72,
            torchOffAt: 0,
            nurseryProblem: nil,
            sending: 0,
            mutedUntil: 0,
            goingMute: false,
            mode: .alertsOnly,
            alertMode: .crying,
            startedAt: nowMs - 300_000,
            events: [NightEventStarted(at: nowMs - 300_000)],
            lowBattery: false,
            unpaired: false,
            securityProblem: false,
            videoHandle: nil,
            loweredVolume: nil,
            hears: .quiet,
            top: nil
        )

        let alertUi = ParentUi(
            conn: ParentConnMonitoring.shared,
            link: LinkStatusOk.shared,
            signalUp: true,
            networkUp: true,
            everConnected: true,
            nurseryOnline: true,
            lastHeardAt: nowMs - 500,
            state: .alert,
            stateSince: nowMs - 2_000,
            level: 0.92,
            battery: 86,
            charging: true,
            cameraOn: false,
            light: NightLight.companion.OFF,
            nurseryFront: false,
            canFlip: true,
            hasTorch: true,
            alert: AlertUi(startedAt: nowMs - 2_000, test: false, mode: .crying, acknowledged: false),
            snoozedUntil: 0,
            call: .live,
            hearing: true,
            alertSound: true,
            relayed: false,
            roundTripMs: nil,
            watching: false,
            videoSound: false,
            videoActive: false,
            videoPinned: false,
            videoEndsAt: 0,
            videoRequestedAt: 0,
            talking: false,
            listenVolume: 0.72,
            torchOffAt: 0,
            nurseryProblem: nil,
            sending: 0,
            mutedUntil: 0,
            goingMute: false,
            mode: .alertsOnly,
            alertMode: .crying,
            startedAt: nowMs - 300_000,
            events: [NightEventStarted(at: nowMs - 300_000)],
            lowBattery: false,
            unpaired: false,
            securityProblem: false,
            videoHandle: nil,
            loweredVolume: nil,
            hears: .crying,
            top: nil
        )

        let videoUi = ParentUi(
            conn: ParentConnMonitoring.shared,
            link: LinkStatusOk.shared,
            signalUp: true,
            networkUp: true,
            everConnected: true,
            nurseryOnline: true,
            lastHeardAt: nowMs - 500,
            state: .quiet,
            stateSince: nowMs - 30_000,
            level: 0.05,
            battery: 88,
            charging: true,
            cameraOn: true,
            light: NightLight.companion.OFF,
            nurseryFront: false,
            canFlip: true,
            hasTorch: true,
            alert: nil,
            snoozedUntil: 0,
            call: .live,
            hearing: false,
            alertSound: false,
            relayed: false,
            roundTripMs: nil,
            watching: true,
            videoSound: false,
            videoActive: true,
            videoPinned: false,
            videoEndsAt: nowMs + 600_000,
            videoRequestedAt: nowMs - 2_000,
            talking: false,
            listenVolume: 0.72,
            torchOffAt: 0,
            nurseryProblem: nil,
            sending: 0,
            mutedUntil: 0,
            goingMute: false,
            mode: .alertsOnly,
            alertMode: .crying,
            startedAt: nowMs - 300_000,
            events: [NightEventAction(at: nowMs - 60_000, name: "video")],
            lowBattery: false,
            unpaired: false,
            securityProblem: false,
            videoHandle: nil,
            loweredVolume: nil,
            hears: .quiet,
            top: nil
        )

        let scenes: [(String, BmColors, AnyView)] = [
            (
                "01-mode",
                .moonlight,
                AnyView(
                    ModeView(
                        interrupted: nil,
                        nowMs: nowMs,
                        onBaby: {},
                        onParent: {},
                        onStartAgain: {},
                        onDismissInterrupted: {}
                    )
                )
            ),
            (
                "02-nursery-pair",
                .moonlight,
                AnyView(
                    NurseryPairView(
                        controller: host.controller,
                        onPaired: { _ in },
                        onBack: {},
                        previewLink: "https://babymonitor.plainoss.app/p#r=demo-room-1&k=demo-secret-key&c=123456"
                    )
                )
            ),
            (
                "03-parent-quiet",
                .moonlight,
                AnyView(
                    makeParentPreview(ui: quietUi, nowMs: nowMs, video: { EmptyView() })
                )
            ),
            (
                "04-parent-alert-horizon",
                .horizon,
                AnyView(
                    makeParentPreview(ui: alertUi, nowMs: nowMs, video: { EmptyView() })
                )
            ),
            (
                "05-parent-video",
                .moonlight,
                AnyView(
                    makeParentPreview(ui: videoUi, nowMs: nowMs) {
                        NightVisionCotBackdrop()
                    }
                )
            ),
            (
                "06-settings",
                .moonlight,
                AnyView(
                    SettingsView(
                        controller: host.controller,
                        app: app,
                        onAddBabyPhone: {},
                        onBack: {}
                    )
                )
            ),
        ]

        for device in SnapshotDevice.allCases {
            for (name, palette, view) in scenes {
                let url = try SnapshotHarness.capture(
                    name: name,
                    device: device,
                    preset: .dark,
                    testCase: self
                ) {
                    view
                        .environment(\.bmColors, palette)
                        .environment(\.plainReduceMotionOverride, true)
                        .observeReduceMotion()
                }
                XCTAssertTrue(FileManager.default.fileExists(atPath: url.path))
            }
        }
    }

    private func makeParentPreview<VideoContent: View>(
        ui: ParentUi,
        nowMs: Int64,
        @ViewBuilder video: @escaping () -> VideoContent
    ) -> some View {
        ParentSessionBody(
            ui: ui,
            babyName: "Mila",
            phoneName: "Old iPhone",
            nowMs: nowMs,
            showHears: true,
            animateHero: false,
            onToggleNight: {},
            onSettings: {},
            onStop: {},
            onStopImmediate: {},
            onPairAgain: {},
            onSnooze: { _ in },
            onAcknowledgeAlert: {},
            onSetMode: { _ in },
            onSetListenVolume: { _ in },
            onSetSoundMuted: { _ in },
            onSetWatching: { _, _ in },
            onSetVideoSound: { _ in },
            onFlipCamera: {},
            onSetTalking: { _ in },
            onOpenLight: {},
            onOpenTonight: {},
            onOpenHears: {},
            onOpenFullscreen: {}
        ) { _, _, _ in
            video()
        }
    }

    func testLocalizationFormattersAndNotifications() {
        XCTAssertTrue(L10n.format("nursery_battery", 45).contains("45"))
        XCTAssertTrue(L10n.format("st_dropped_body", 15).contains("15"))
        XCTAssertTrue(L10n.format("alert_crying", "Mila").contains("Mila"))
        XCTAssertEqual(L10n.babyDisplayName(""), L10n.string("baby_default"))
        XCTAssertNotEqual(L10n.string("perm_notifications_title"), "perm_notifications_title")
        XCTAssertNotEqual(L10n.string("perm_notifications_body"), "perm_notifications_body")
        XCTAssertNotEqual(L10n.string("nursery_keep_awake_title"), "nursery_keep_awake_title")
        XCTAssertNotEqual(L10n.string("nursery_keep_awake_body"), "nursery_keep_awake_body")
        XCTAssertEqual(L10n.string("interrupted_dismiss"), "Dismiss")
        XCTAssertEqual(L10n.string("video_live"), "Live")

        let notifier = LocalNotifier()
        notifier.showAlert(title: "Test", body: "Body", kind: .warning)
        let perms = IosPermissions()
        _ = perms.canAskAgain(permission: .notifications)
        _ = perms.has(permission: .notifications)
    }
}

private struct NightVisionCotBackdrop: View {
    var body: some View {
        Canvas { ctx, size in
            let w = size.width
            let h = size.height
            func c(_ v: Double) -> Color {
                Color(red: 0.62 * v, green: 0.80 * v, blue: 0.66 * v)
            }
            ctx.fill(
                Path(CGRect(origin: .zero, size: size)),
                with: .radialGradient(
                    Gradient(colors: [c(0.42), c(0.08)]),
                    center: CGPoint(x: w * 0.5, y: h * 0.62),
                    startRadius: 0,
                    endRadius: max(w, h) * 0.7
                )
            )
            ctx.fill(
                Path(roundedRect: CGRect(x: w * 0.12, y: h * 0.48, width: w * 0.76, height: h * 0.42), cornerRadius: 24),
                with: .color(c(0.30))
            )
            ctx.fill(
                Path(ellipseIn: CGRect(x: w * 0.36, y: h * 0.53, width: w * 0.42, height: h * 0.27)),
                with: .color(c(0.58))
            )
            let headR = h * 0.095
            ctx.fill(
                Path(ellipseIn: CGRect(x: w * 0.29 - headR, y: h * 0.63 - headR, width: headR * 2, height: headR * 2)),
                with: .color(c(0.72))
            )
            let bars = 11
            for i in 0...bars {
                let x = w * 0.06 + Double(i) * (w * 0.88 / Double(bars))
                ctx.fill(Path(CGRect(x: x - 3, y: h * 0.18, width: 6, height: h)), with: .color(c(0.20)))
            }
            ctx.fill(Path(CGRect(x: w * 0.04, y: h * 0.18, width: w * 0.92, height: 8)), with: .color(c(0.20)))
        }
    }
}
