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
    func testStoreObserverTracksAsyncStream() async throws {
        let stream = AsyncStream<Int> { continuation in
            continuation.yield(1)
            continuation.yield(42)
            continuation.finish()
        }
        let observer = StoreObserver(initialState: 0, states: stream)
        for _ in 0..<20 where observer.state != 42 {
            try await Task.sleep(nanoseconds: 10_000_000)
        }
        XCTAssertEqual(observer.state, 42)
        observer.stop()
    }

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
