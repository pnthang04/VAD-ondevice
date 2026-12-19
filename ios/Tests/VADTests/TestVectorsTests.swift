import AVFoundation
import Foundation
import XCTest
@testable import VAD

private struct TestVector: Decodable {
    struct Parameters: Decodable {
        let startThreshold: Float
        let endThreshold: Float
        let minSpeechFrames: Int
        let minSilenceFrames: Int
        let paddingMs: Int
    }

    struct Event: Decodable, Equatable {
        let frame: Int
        let event: String
    }

    let sampleRate: Int
    let frameSize: Int
    let finalFrame: String
    let probabilities: [Float]
    let events: [Event]
    let parameters: Parameters
}

final class TestVectorsTests: XCTestCase {
    func testSharedVectors() throws {
        let directory = try XCTUnwrap(Bundle.module.url(forResource: "Resources", withExtension: nil))
        let modelPath = directory.appendingPathComponent("silero_vad.onnx").path
        XCTAssertTrue(FileManager.default.fileExists(atPath: modelPath), "Missing bundled model")
        let jsonFiles = try FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: nil, options: [.skipsHiddenFiles]
        ).filter { $0.pathExtension == "json" }.sorted { $0.path < $1.path }
        guard !jsonFiles.isEmpty else {
            throw NSError(domain: "VADTests", code: 1, userInfo: [NSLocalizedDescriptionKey: "No bundled JSON test vectors found"])
        }

        let vad = try SileroVad(modelPath: modelPath)
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase

        for jsonURL in jsonFiles {
            let name = jsonURL.deletingPathExtension().lastPathComponent
            let vector = try decoder.decode(TestVector.self, from: Data(contentsOf: jsonURL))
            XCTAssertEqual(vector.sampleRate, 16_000, name)
            XCTAssertEqual(vector.frameSize, 512, name)
            XCTAssertEqual(vector.finalFrame, "zero-padded", name)
            XCTAssertEqual(vector.parameters.paddingMs, 0, name)

            let wavURL = jsonURL.deletingPathExtension().appendingPathExtension("wav")
            let samples = try readSamples(wavURL)
            XCTAssertFalse(samples.isEmpty, name)
            vad.reset()
            var detector = try VadEventDetector(
                startThreshold: vector.parameters.startThreshold,
                endThreshold: vector.parameters.endThreshold,
                minSpeechFrames: vector.parameters.minSpeechFrames,
                minSilenceFrames: vector.parameters.minSilenceFrames
            )
            var probabilities: [Float] = []
            var events: [TestVector.Event] = []
            for start in stride(from: 0, to: samples.count, by: 512) {
                let end = min(start + 512, samples.count)
                var frame = Array(samples[start..<end])
                frame.append(contentsOf: repeatElement(0, count: 512 - frame.count))
                let probability = try vad.process(frame: frame)
                if let event = try detector.feed(probability) {
                    events.append(.init(
                        frame: probabilities.count,
                        event: event == .speechStart ? "SPEECH_START" : "SPEECH_END"
                    ))
                }
                probabilities.append(probability)
            }

            XCTAssertEqual(probabilities.count, vector.probabilities.count, name)
            for (index, pair) in zip(probabilities, vector.probabilities).enumerated() {
                XCTAssertLessThan(abs(pair.0 - pair.1), 1e-3, "\(name), frame \(index)")
            }
            XCTAssertEqual(events, vector.events, name)
        }
    }

    private func readSamples(_ url: URL) throws -> [Float] {
        let file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatInt16, interleaved: false)
        XCTAssertEqual(file.fileFormat.sampleRate, 16_000, url.lastPathComponent)
        XCTAssertEqual(file.fileFormat.channelCount, 1, url.lastPathComponent)
        XCTAssertEqual(file.fileFormat.commonFormat, .pcmFormatInt16, url.lastPathComponent)
        let capacity = try XCTUnwrap(AVAudioFrameCount(exactly: file.length))
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: capacity))
        try file.read(into: buffer)
        XCTAssertEqual(Int64(buffer.frameLength), file.length, url.lastPathComponent)
        let channels = try XCTUnwrap(buffer.int16ChannelData)
        let samples = UnsafeBufferPointer(start: channels[0], count: Int(buffer.frameLength))
        return samples.map { Float($0) / 32_768 }
    }
}
