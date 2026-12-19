import Foundation
import XCTest
@testable import VAD

final class VADTests: XCTestCase {
    func testHysteresisAndBoundaries() throws {
        var detector = try VadEventDetector()
        XCTAssertNil(try detector.feed(0.5))
        XCTAssertNil(try detector.feed(0.5))
        XCTAssertEqual(try detector.feed(0.5), .speechStart)
        for _ in 0..<9 { XCTAssertNil(try detector.feed(0.34)) }
        XCTAssertNil(try detector.feed(0.35))
        for _ in 0..<9 { XCTAssertNil(try detector.feed(0.34)) }
        XCTAssertEqual(try detector.feed(0.34), .speechEnd)
        XCTAssertNil(try detector.feed(0.5))
        XCTAssertNil(try detector.feed(0.49))
        XCTAssertNil(try detector.feed(0.5))
        XCTAssertNil(try detector.feed(0.5))
        XCTAssertEqual(try detector.feed(0.5), .speechStart)
        detector.reset()
        XCTAssertNil(try detector.feed(0.5))
    }

    func testSharedFloat32BoundariesWhenAvailable() throws {
        struct Fixture: Decodable {
            struct Parameters: Decodable {
                let startThreshold: Float
                let endThreshold: Float
                let minSpeechFrames: Int
                let minSilenceFrames: Int
            }
            struct Event: Decodable, Equatable { let frame: Int; let event: String }
            let probabilities: [Float]
            let events: [Event]
            let parameters: Parameters
        }
        let directory = try XCTUnwrap(Bundle.module.url(forResource: "Resources", withExtension: nil))
        let path = directory.appendingPathComponent("hysteresis/float32_boundaries.json")
        guard FileManager.default.fileExists(atPath: path.path) else { return }
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        let fixture = try decoder.decode(Fixture.self, from: Data(contentsOf: path))
        let p = fixture.parameters
        var detector = try VadEventDetector(startThreshold: p.startThreshold, endThreshold: p.endThreshold,
                                            minSpeechFrames: p.minSpeechFrames, minSilenceFrames: p.minSilenceFrames)
        var events: [Fixture.Event] = []
        for (frame, probability) in fixture.probabilities.enumerated() {
            if let event = try detector.feed(probability) {
                events.append(.init(frame: frame, event: event == .speechStart ? "SPEECH_START" : "SPEECH_END"))
            }
        }
        XCTAssertEqual(events, fixture.events)
    }

    func testAdjacentFloat32Thresholds() throws {
        var detector = try VadEventDetector(minSpeechFrames: 1, minSilenceFrames: 1)
        let start: Float = 0.5
        let end: Float = 0.35
        XCTAssertNil(try detector.feed(start.nextDown))
        XCTAssertEqual(try detector.feed(start), .speechStart)
        XCTAssertNil(try detector.feed(end.nextUp))
        XCTAssertNil(try detector.feed(end))
        XCTAssertEqual(try detector.feed(end.nextDown), .speechEnd)
        detector.reset()
        XCTAssertEqual(try detector.feed(start.nextUp), .speechStart)
    }

    func testCustomHysteresis() throws {
        var detector = try VadEventDetector(
            startThreshold: 0.8, endThreshold: 0.2,
            minSpeechFrames: 2, minSilenceFrames: 1
        )
        XCTAssertNil(try detector.feed(0.79))
        XCTAssertNil(try detector.feed(0.8))
        XCTAssertEqual(try detector.feed(1), .speechStart)
        XCTAssertNil(try detector.feed(0.2))
        XCTAssertEqual(try detector.feed(0), .speechEnd)
        XCTAssertNil(try detector.feed(0.8))
        detector.reset()
        XCTAssertNil(try detector.feed(0.8))
        XCTAssertEqual(try detector.feed(0.8), .speechStart)
    }

    func testInvalidHysteresisConfiguration() throws {
        let invalid: [(Float, Float, Int, Int)] = [
            (-0.1, 0, 3, 10), (1.1, 0.35, 3, 10),
            (0.5, -0.1, 3, 10), (0.5, 0.6, 3, 10),
            (.nan, 0.35, 3, 10), (0.5, .nan, 3, 10),
            (.infinity, 0.35, 3, 10), (0.5, -.infinity, 3, 10),
            (0.5, 0.35, 0, 10), (0.5, 0.35, 3, -1)
        ]
        for (start, end, speech, silence) in invalid {
            XCTAssertThrowsError(try VadEventDetector(
                startThreshold: start, endThreshold: end,
                minSpeechFrames: speech, minSilenceFrames: silence
            )) { error in
                XCTAssertEqual(error as? VadEventDetectorError, .invalidConfiguration)
            }
        }
        XCTAssertNoThrow(try VadEventDetector(
            startThreshold: 0, endThreshold: 0, minSpeechFrames: 1, minSilenceFrames: 1
        ))
        XCTAssertNoThrow(try VadEventDetector(startThreshold: 1, endThreshold: 1))
    }

    func testInvalidProbabilityPreservesState() throws {
        var detector = try VadEventDetector(minSpeechFrames: 2, minSilenceFrames: 2)
        let invalid: [Float] = [.nan, .infinity, -.infinity, -0.01, 1.01]
        XCTAssertNil(try detector.feed(0.5))
        for probability in invalid {
            XCTAssertThrowsError(try detector.feed(probability)) { error in
                XCTAssertEqual(error as? VadEventDetectorError, .invalidProbability)
            }
        }
        XCTAssertEqual(try detector.feed(0.5), .speechStart)
        XCTAssertNil(try detector.feed(0.34))
        for probability in invalid {
            XCTAssertThrowsError(try detector.feed(probability)) { error in
                XCTAssertEqual(error as? VadEventDetectorError, .invalidProbability)
            }
        }
        XCTAssertEqual(try detector.feed(0.34), .speechEnd)
    }

    func testFrameSize() throws {
        let vad = try makeVad()
        for size in [0, 511, 513] {
            XCTAssertThrowsError(try vad.process(frame: [Float](repeating: 0, count: size))) { error in
                guard case SileroVadError.invalidFrameSize(let actual) = error else {
                    return XCTFail("Unexpected error: \(error)")
                }
                XCTAssertEqual(actual, size)
            }
        }
    }

    func testInferenceResetAndInvalidSamples() throws {
        let vad = try makeVad()
        var validFrame = [Float](repeating: 0.125, count: 512)
        validFrame[0] = -1
        validFrame[511] = 1
        let first = try vad.process(frame: validFrame)
        let second = try vad.process(frame: validFrame)
        XCTAssertTrue((0.0...1.0).contains(first))
        XCTAssertTrue((0.0...1.0).contains(second))

        vad.reset()
        XCTAssertEqual(try vad.process(frame: validFrame), first)
        let invalid: [Float] = [.nan, .infinity, -.infinity, -1.01, 1.01]
        for sample in invalid {
            var frame = validFrame
            frame[511] = sample
            XCTAssertThrowsError(try vad.process(frame: frame)) { error in
                guard case SileroVadError.invalidSample = error else {
                    return XCTFail("Unexpected error: \(error)")
                }
            }
        }
        XCTAssertEqual(try vad.process(frame: validFrame), second)
    }

    private func makeVad() throws -> SileroVad {
        let directory = try XCTUnwrap(Bundle.module.url(forResource: "Resources", withExtension: nil))
        let modelPath = directory.appendingPathComponent("silero_vad.onnx").path
        return try SileroVad(modelPath: modelPath)
    }
}
