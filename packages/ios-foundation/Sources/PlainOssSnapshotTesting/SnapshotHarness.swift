import Darwin
import SwiftUI
import UIKit
import XCTest

/// App Store Connect screenshot device specifications.
public enum SnapshotDevice: String, Sendable, CaseIterable {
    case iphone69 = "iphone-6.9"
    case ipad13 = "ipad-13"

    public var logicalSize: CGSize {
        switch self {
        case .iphone69: return CGSize(width: 440, height: 956)
        case .ipad13: return CGSize(width: 1032, height: 1376)
        }
    }

    public var scale: CGFloat {
        switch self {
        case .iphone69: return 3.0
        case .ipad13: return 2.0
        }
    }

    public var pixelSize: (width: Int, height: Int) {
        (Int(logicalSize.width * scale), Int(logicalSize.height * scale))
    }
}

/// Accessibility and appearance presets for SwiftUI verification snapshots.
public struct SnapshotPreset: Sendable {
    public let name: String
    public let colorScheme: ColorScheme
    public let layoutDirection: LayoutDirection
    public let dynamicTypeSize: DynamicTypeSize
    public let reduceTransparency: Bool

    public init(
        name: String,
        colorScheme: ColorScheme = .light,
        layoutDirection: LayoutDirection = .leftToRight,
        dynamicTypeSize: DynamicTypeSize = .large,
        reduceTransparency: Bool = false
    ) {
        self.name = name
        self.colorScheme = colorScheme
        self.layoutDirection = layoutDirection
        self.dynamicTypeSize = dynamicTypeSize
        self.reduceTransparency = reduceTransparency
    }

    public static let light = SnapshotPreset(name: "light", colorScheme: .light)
    public static let dark = SnapshotPreset(name: "dark", colorScheme: .dark)
    public static let rtl = SnapshotPreset(name: "rtl", layoutDirection: .rightToLeft)
    public static let dynamicTypeXXL = SnapshotPreset(name: "dynamic-type-xxl", dynamicTypeSize: .xxLarge)
    public static let reduceTransparency = SnapshotPreset(name: "reduce-transparency", reduceTransparency: true)

    public static let standardMatrix: [SnapshotPreset] = [
        .light,
        .dark,
        .rtl,
        .dynamicTypeXXL,
        .reduceTransparency,
    ]
}

/// Renders SwiftUI views into PNG screenshots at exact App Store Connect pixel dimensions.
@MainActor
public enum SnapshotHarness {
    public static func defaultOutputDirectory() -> URL {
        if let env = ProcessInfo.processInfo.environment["PLAINOSS_SNAPSHOT_DIR"], !env.isEmpty {
            return URL(fileURLWithPath: env, isDirectory: true)
        }
        return URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
            .appendingPathComponent("plainoss-snapshots", isDirectory: true)
    }

    @discardableResult
    public static func capture<Content: View>(
        name: String,
        device: SnapshotDevice,
        preset: SnapshotPreset = .light,
        outputDirectory: URL? = nil,
        testCase: XCTestCase? = nil,
        @ViewBuilder content: () -> Content
    ) throws -> URL {
        let dir = (outputDirectory ?? defaultOutputDirectory())
            .appendingPathComponent(device.rawValue, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)

        let previousReduceTransparency = getenv("PLAINOSS_REDUCE_TRANSPARENCY").map { String(cString: $0) }
        setenv("PLAINOSS_REDUCE_TRANSPARENCY", preset.reduceTransparency ? "1" : "0", 1)
        defer {
            if let previousReduceTransparency {
                setenv("PLAINOSS_REDUCE_TRANSPARENCY", previousReduceTransparency, 1)
            } else {
                unsetenv("PLAINOSS_REDUCE_TRANSPARENCY")
            }
        }

        let configuredView = content()
            .environment(\.colorScheme, preset.colorScheme)
            .environment(\.layoutDirection, preset.layoutDirection)
            .environment(\.dynamicTypeSize, preset.dynamicTypeSize)

        let image = render(view: configuredView, device: device, colorScheme: preset.colorScheme)
        assertValidSnapshot(image, expectedDevice: device, name: "\(name)-\(preset.name)")

        guard let pngData = image.pngData() else {
            XCTFail("Failed to encode PNG for \(name)-\(preset.name)")
            throw CocoaError(.fileWriteUnknown)
        }

        let fileURL = dir.appendingPathComponent("\(name)-\(preset.name).png")
        try pngData.write(to: fileURL, options: .atomic)

        if let testCase {
            let attachment = XCTAttachment(image: image)
            attachment.name = "\(device.rawValue)/\(name)-\(preset.name)"
            attachment.lifetime = .keepAlways
            testCase.add(attachment)
        }
        return fileURL
    }

    private static func render<Content: View>(
        view: Content,
        device: SnapshotDevice,
        colorScheme: ColorScheme
    ) -> UIImage {
        let bounds = CGRect(origin: .zero, size: device.logicalSize)
        let host = UIHostingController(rootView: view)
        host.view.frame = bounds
        host.overrideUserInterfaceStyle = (colorScheme == .dark) ? .dark : .light
        host.view.backgroundColor = .systemBackground

        let scene = activeWindowScene()
        let window = scene.map { UIWindow(windowScene: $0) } ?? UIWindow(frame: bounds)
        window.frame = bounds
        window.overrideUserInterfaceStyle = (colorScheme == .dark) ? .dark : .light
        window.rootViewController = host
        window.isHidden = false
        window.setNeedsLayout()
        window.layoutIfNeeded()
        host.view.setNeedsLayout()
        host.view.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.08))

        let format = UIGraphicsImageRendererFormat()
        format.scale = device.scale
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(bounds: bounds, format: format)
        var image = renderer.image { ctx in
            if scene != nil {
                if !window.drawHierarchy(in: bounds, afterScreenUpdates: true) {
                    window.layer.render(in: ctx.cgContext)
                }
            } else {
                window.layer.render(in: ctx.cgContext)
            }
        }
        if let cgImage = image.cgImage, !hasNonUniformPixels(cgImage) {
            image = renderer.image { ctx in
                window.layer.render(in: ctx.cgContext)
            }
        }
        window.isHidden = true
        window.rootViewController = nil
        return image
    }

    private static func activeWindowScene() -> UIWindowScene? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
            ?? UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    }

    private static func assertValidSnapshot(_ image: UIImage, expectedDevice: SnapshotDevice, name: String) {
        guard let cgImage = image.cgImage else {
            XCTFail("Missing CGImage for \(name)")
            return
        }
        let expected = expectedDevice.pixelSize
        XCTAssertEqual(cgImage.width, expected.width, "Unexpected width for \(name)")
        XCTAssertEqual(cgImage.height, expected.height, "Unexpected height for \(name)")
        XCTAssertTrue(hasNonUniformPixels(cgImage), "Snapshot \(name) appears blank/uniform")
    }

    private static func hasNonUniformPixels(_ cgImage: CGImage) -> Bool {
        let sampleWidth = 32
        let sampleHeight = 32
        let bytesPerPixel = 4
        var pixels = [UInt8](repeating: 0, count: sampleWidth * sampleHeight * bytesPerPixel)
        guard let context = CGContext(
            data: &pixels,
            width: sampleWidth,
            height: sampleHeight,
            bitsPerComponent: 8,
            bytesPerRow: sampleWidth * bytesPerPixel,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else {
            return true
        }
        context.draw(cgImage, in: CGRect(x: 0, y: 0, width: sampleWidth, height: sampleHeight))
        let first = (pixels[0], pixels[1], pixels[2])
        for idx in stride(from: 4, to: pixels.count, by: 4) {
            if (pixels[idx], pixels[idx + 1], pixels[idx + 2]) != first {
                return true
            }
        }
        return false
    }
}
