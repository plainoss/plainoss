import BabyMonitorShared
import PlainOssSnapshotTesting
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
            }
            XCTAssertTrue(FileManager.default.fileExists(atPath: url.path))
        }
    }

    func testAppStoreScreenshots() throws {
        let host = makeHost()
        defer { host.dispose() }
        let app = host.controller.state.value as! AppState

        let scenes: [(String, BmColors, AnyView)] = [
            (
                "01-mode",
                .moonlight,
                AnyView(
                    ModeView(
                        interrupted: nil,
                        nowMs: 1_796_247_600_000,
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
                    MonitoringPreviewCard(
                        babyName: "Mila",
                        phoneName: "Old iPhone",
                        state: .quiet,
                        level: 0.08,
                        headline: L10n.string("state_quiet"),
                        battery: 88,
                        charging: true,
                        alerting: false
                    )
                )
            ),
            (
                "04-parent-alert-horizon",
                .horizon,
                AnyView(
                    MonitoringPreviewCard(
                        babyName: "Mila",
                        phoneName: "Old iPhone",
                        state: .alert,
                        level: 0.92,
                        headline: L10n.format("alert_crying", "Mila"),
                        battery: 86,
                        charging: true,
                        alerting: true
                    )
                )
            ),
            (
                "05-parent-video",
                .moonlight,
                AnyView(
                    VideoPreviewCard(babyName: "Mila")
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
                    view.environment(\.bmColors, palette)
                }
                XCTAssertTrue(FileManager.default.fileExists(atPath: url.path))
            }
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

        let notifier = LocalNotifier()
        notifier.showAlert(title: "Test", body: "Body", kind: .warning)
        let perms = IosPermissions()
        _ = perms.canAskAgain(permission: .notifications)
        _ = perms.has(permission: .notifications)
    }
}

private struct MonitoringPreviewCard: View {
    @Environment(\.bmColors) private var c
    let babyName: String
    let phoneName: String
    let state: SessionState
    let level: Float
    let headline: String
    let battery: Int32
    let charging: Bool
    let alerting: Bool

    var body: some View {
        BmScreen(topGlow: alerting ? c.alert : nil) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(babyName).font(.headline.weight(.bold))
                    Text(phoneName).font(.caption).foregroundStyle(c.muted)
                }
                Spacer()
                BmRoundIconButton(systemName: c.night ? "moon.fill" : "moon", label: L10n.string("night_colours"), active: c.night) {}
                BmRoundIconButton(systemName: "gearshape.fill", label: L10n.string("settings")) {}
            }

            Spacer()

            VStack(spacing: 12) {
                BabyIllustration(state: state, level: level, animate: false)
                    .frame(width: 210, height: 210)
                Text(headline).font(.largeTitle.weight(.bold))
                HStack(spacing: 6) {
                    BreathingDot(color: c.ok, size: 8)
                    Text(L10n.string("conn_live")).font(.subheadline.weight(.semibold))
                }
                Text(L10n.format(charging ? "nursery_battery_charging" : "nursery_battery_short", battery))
                    .font(.caption.weight(.medium))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .plainGlassPill(fallbackFill: c.surface)
            }
            .frame(maxWidth: .infinity)

            Spacer()

            if alerting {
                HStack(spacing: 10) {
                    BmActionTile(systemName: "bell.slash.fill", title: L10n.string("alert_snooze"), subtitle: L10n.string("alert_snooze_sub")) {}
                    BmActionTile(systemName: "figure.walk", title: L10n.string("alert_going"), subtitle: L10n.string("alert_going_sub"), active: true, tint: c.alert) {}
                }
            } else {
                HStack(spacing: 10) {
                    BmActionTile(systemName: "video", title: L10n.string("act_watch")) {}
                    BmHoldTile(systemName: "mic.fill", title: L10n.string("act_talk"), subtitle: L10n.string("light_hold"), holding: false) { _ in }
                    BmActionTile(systemName: "lightbulb.fill", title: L10n.string("act_glow")) {}
                }
            }
        }
    }
}

private struct VideoPreviewCard: View {
    @Environment(\.bmColors) private var c
    let babyName: String

    var body: some View {
        BmScreen {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(babyName).font(.headline.weight(.bold))
                    Text("Old iPhone").font(.caption).foregroundStyle(c.muted)
                }
                Spacer()
                BmRoundIconButton(systemName: "gearshape.fill", label: L10n.string("settings")) {}
            }

            ZStack(alignment: .topLeading) {
                LinearGradient(colors: [Color(hex: 0x0C1A12), Color(hex: 0x060D09)], startPoint: .top, endPoint: .bottom)
                VStack {
                    Spacer()
                    BabyIllustration(state: .quiet, level: 0.05, animate: false)
                        .frame(width: 170, height: 170)
                        .frame(maxWidth: .infinity)
                    Spacer()
                }
                HStack(spacing: 6) {
                    Circle().fill(Color.red).frame(width: 8, height: 8)
                    Text(L10n.string("video_live")).font(.caption.bold())
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .plainGlassPill(fallbackFill: Color.black.opacity(0.6))
                .padding(12)
            }
            .frame(maxWidth: .infinity)
            .frame(height: 300)
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))

            Spacer()

            HStack(spacing: 10) {
                BmActionTile(systemName: "video.fill", title: L10n.string("act_watch"), active: true) {}
                BmHoldTile(systemName: "mic.fill", title: L10n.string("act_talk"), subtitle: L10n.string("light_hold"), holding: false) { _ in }
                BmActionTile(systemName: "lightbulb.fill", title: L10n.string("act_glow")) {}
            }
        }
    }
}
