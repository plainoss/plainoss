import PlainOssSnapshotTesting
import PlainOssUI
import SwiftUI
import XCTest

private struct SampleGlassView: View {
    var body: some View {
        VStack(spacing: 16) {
            Text("PlainOSS UI")
                .font(.largeTitle.bold())
                .padding()
                .plainGlassSurface()
            Text("Pill Action")
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                .plainGlassPill(interactive: true)
        }
        .padding()
        .readableWidth()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }
}

final class PlainOssUITests: XCTestCase {
    @MainActor
    func testSnapshotHarnessDimensionsAndPresets() throws {
        let outDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("plainoss-ui-tests-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: outDir) }

        let lightURL = try SnapshotHarness.capture(
            name: "sample",
            device: .iphone69,
            preset: .light,
            outputDirectory: outDir,
            testCase: self
        ) {
            SampleGlassView()
        }
        let rtURL = try SnapshotHarness.capture(
            name: "sample",
            device: .iphone69,
            preset: .reduceTransparency,
            outputDirectory: outDir,
            testCase: self
        ) {
            SampleGlassView()
        }
        XCTAssertTrue(FileManager.default.fileExists(atPath: lightURL.path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: rtURL.path))
        XCTAssertNotEqual(try Data(contentsOf: lightURL), try Data(contentsOf: rtURL))
    }
}
