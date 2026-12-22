import PlainOssUI
import SwiftUI
import UIKit
import XCTest

private struct WidthMeasuringView: View {
    @Environment(\.windowWidthClass) private var widthClass
    let onChange: (WindowWidthClass) -> Void

    var body: some View {
        Color.clear
            .onAppear { onChange(widthClass) }
            .onChange(of: widthClass) { _, next in onChange(next) }
    }
}

final class FoundationHelpersTests: XCTestCase {
    @MainActor
    func testReduceMotionMonitorTracksNotificationsAndStops() {
        let center = NotificationCenter()
        var currentSetting = false
        let monitor = ReduceMotionMonitor(notificationCenter: center) {
            currentSetting
        }
        XCTAssertFalse(monitor.isReduceMotionEnabled)

        currentSetting = true
        center.post(name: UIAccessibility.reduceMotionStatusDidChangeNotification, object: nil)
        XCTAssertTrue(monitor.isReduceMotionEnabled)

        currentSetting = false
        center.post(name: UIAccessibility.reduceMotionStatusDidChangeNotification, object: nil)
        XCTAssertFalse(monitor.isReduceMotionEnabled)

        monitor.stop()
        currentSetting = true
        center.post(name: UIAccessibility.reduceMotionStatusDidChangeNotification, object: nil)
        XCTAssertFalse(monitor.isReduceMotionEnabled)
    }

    func testWindowWidthClassBreakpoints() {
        XCTAssertEqual(WindowWidthClass.from(width: -10), .compact)
        XCTAssertEqual(WindowWidthClass.from(width: 0), .compact)
        XCTAssertEqual(WindowWidthClass.from(width: 390), .compact)
        XCTAssertEqual(WindowWidthClass.from(width: 599.9), .compact)
        XCTAssertEqual(WindowWidthClass.from(width: 600), .medium)
        XCTAssertEqual(WindowWidthClass.from(width: 720), .medium)
        XCTAssertEqual(WindowWidthClass.from(width: 839.9), .medium)
        XCTAssertEqual(WindowWidthClass.from(width: 840), .expanded)
        XCTAssertEqual(WindowWidthClass.from(width: 1032), .expanded)
        XCTAssertEqual(WindowWidthClass.from(width: .nan), .compact)
        XCTAssertEqual(WindowWidthClass.from(width: .infinity), .expanded)
        XCTAssertEqual(WindowWidthClass.from(width: -.infinity), .compact)
    }

    @MainActor
    func testAdaptiveWindowWidthContainerPublishesEnvironmentWithoutAlteringSize() {
        var observedFromEnv: WindowWidthClass = .compact
        var observedFromClosure: WindowWidthClass = .compact

        let host = UIHostingController(
            rootView: AdaptiveWindowWidthContainer { widthClass in
                WidthMeasuringView { envClass in
                    observedFromEnv = envClass
                }
                .onAppear { observedFromClosure = widthClass }
                .onChange(of: widthClass) { _, next in observedFromClosure = next }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        )

        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 440, height: 800))
        window.rootViewController = host
        window.isHidden = false
        window.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        XCTAssertEqual(observedFromEnv, .compact)
        XCTAssertEqual(observedFromClosure, .compact)

        window.frame = CGRect(x: 0, y: 0, width: 700, height: 1000)
        window.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        XCTAssertEqual(observedFromEnv, .medium)
        XCTAssertEqual(observedFromClosure, .medium)

        window.frame = CGRect(x: 0, y: 0, width: 1032, height: 1200)
        window.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        XCTAssertEqual(observedFromEnv, .expanded)
        XCTAssertEqual(observedFromClosure, .expanded)

        window.isHidden = true
        window.rootViewController = nil
    }

    @MainActor
    func testEnableInteractivePopGestureConfiguresNavigationControllerAndSafelyNoOpsStandalone() {
        // Standalone hosting controller (no UINavigationController) must not crash.
        let standalone = UIHostingController(rootView: Text("Standalone").enableInteractivePopGesture())
        let standaloneWindow = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        standaloneWindow.rootViewController = standalone
        standaloneWindow.isHidden = false
        standaloneWindow.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        standaloneWindow.isHidden = true
        standaloneWindow.rootViewController = nil

        // Hosted inside UINavigationController enables pop gesture and clears delegate.
        let rootVC = UIViewController()
        let detailHost = UIHostingController(
            rootView: Text("Detail")
                .navigationBarBackButtonHidden(true)
                .enableInteractivePopGesture()
        )
        let nav = UINavigationController(rootViewController: rootVC)
        nav.interactivePopGestureRecognizer?.isEnabled = false
        nav.pushViewController(detailHost, animated: false)

        let navWindow = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        navWindow.rootViewController = nav
        navWindow.isHidden = false
        navWindow.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.05))

        XCTAssertEqual(nav.interactivePopGestureRecognizer?.isEnabled, true)
        XCTAssertNil(nav.interactivePopGestureRecognizer?.delegate)

        navWindow.isHidden = true
        navWindow.rootViewController = nil
    }

    @MainActor
    func testObserveReduceMotionAndAdaptiveWidthModifiers() {
        var capturedMotion = false
        var capturedWidth: WindowWidthClass = .compact

        struct ProbeView: View {
            @Environment(\.plainReduceMotion) private var reduceMotion
            @Environment(\.windowWidthClass) private var widthClass
            let onUpdate: (Bool, WindowWidthClass) -> Void

            var body: some View {
                Color.clear
                    .onAppear { onUpdate(reduceMotion, widthClass) }
                    .onChange(of: reduceMotion) { _, next in onUpdate(next, widthClass) }
                    .onChange(of: widthClass) { _, next in onUpdate(reduceMotion, next) }
            }
        }

        let host = UIHostingController(
            rootView: ProbeView { motion, width in
                capturedMotion = motion
                capturedWidth = width
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .adaptiveWindowWidthClass()
            .observeReduceMotion()
            .environment(\.plainReduceMotionOverride, true)
        )

        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 720, height: 960))
        window.rootViewController = host
        window.isHidden = false
        window.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.05))

        XCTAssertTrue(capturedMotion)
        XCTAssertEqual(capturedWidth, .medium)

        window.isHidden = true
        window.rootViewController = nil
    }
}
