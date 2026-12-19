import XCTest
@testable import VAD

final class VADTests: XCTestCase {
    func testHysteresisAndBoundaries() {
        var detector = VadEventDetector()
        XCTAssertNil(detector.feed(0.5))
        XCTAssertNil(detector.feed(0.5))
        XCTAssertEqual(detector.feed(0.5), .speechStart)
        for _ in 0..<9 { XCTAssertNil(detector.feed(0.34)) }
        XCTAssertNil(detector.feed(0.35))
        for _ in 0..<9 { XCTAssertNil(detector.feed(0.34)) }
        XCTAssertEqual(detector.feed(0.34), .speechEnd)
        XCTAssertNil(detector.feed(0.5))
        XCTAssertNil(detector.feed(0.49))
        XCTAssertNil(detector.feed(0.5))
        XCTAssertNil(detector.feed(0.5))
        XCTAssertEqual(detector.feed(0.5), .speechStart)
        detector.reset()
        XCTAssertNil(detector.feed(0.5))
    }

    func testFrameSize() throws {
        guard let modelPath = ProcessInfo.processInfo.environment["SILERO_MODEL_PATH"] else {
            throw XCTSkip("Set SILERO_MODEL_PATH to a Silero v5 ONNX model")
        }
        let vad = try SileroVad(modelPath: modelPath)
        for size in [0, 511, 513] {
            XCTAssertThrowsError(try vad.process(frame: [Float](repeating: 0, count: size))) { error in
                guard case SileroVadError.invalidFrameSize(let actual) = error else {
                    return XCTFail("Unexpected error: \(error)")
                }
                XCTAssertEqual(actual, size)
            }
        }
    }
}
