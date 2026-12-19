import Foundation
import OnnxRuntimeBindings

public enum SileroVadError: Error {
    case invalidFrameSize(Int)
    case invalidSample
    case invalidOutput
}

public final class SileroVad {
    private let environment: ORTEnv
    private let session: ORTSession
    // Silero v5 stores h and c together in a [2, 1, 128] tensor.
    private var state = [Float](repeating: 0, count: 256)
    private var context = [Float](repeating: 0, count: 64)

    public init(modelURL: URL) throws {
        let env = try ORTEnv(loggingLevel: .warning)
        self.environment = env
        self.session = try ORTSession(env: env, modelPath: modelURL.path, sessionOptions: nil)
    }

    public convenience init(modelPath: String) throws {
        try self.init(modelURL: URL(fileURLWithPath: modelPath))
    }

    public func reset() {
        state = [Float](repeating: 0, count: 256)
        context = [Float](repeating: 0, count: 64)
    }

    public func process(frame: [Float]) throws -> Float {
        guard frame.count == 512 else { throw SileroVadError.invalidFrameSize(frame.count) }
        guard frame.allSatisfy({ $0.isFinite && (-1.0...1.0).contains($0) }) else {
            throw SileroVadError.invalidSample
        }
        let input = context + frame
        let inputValue = try tensor(input, shape: [1, 576])
        let stateValue = try tensor(state, shape: [2, 1, 128])
        var sampleRate: Int64 = 16_000
        let rateData = NSMutableData(bytes: &sampleRate, length: MemoryLayout<Int64>.size)
        let rateValue = try ORTValue(tensorData: rateData, elementType: .int64, shape: [])
        let outputs = try session.run(withInputs: ["input": inputValue, "state": stateValue, "sr": rateValue], outputNames: ["output", "stateN"], runOptions: nil)
        guard let probabilityValue = outputs["output"], let nextStateValue = outputs["stateN"] else {
            throw SileroVadError.invalidOutput
        }
        let probabilityData = try probabilityValue.tensorData() as Data
        let stateData = try nextStateValue.tensorData() as Data
        guard probabilityData.count == MemoryLayout<Float>.size,
              stateData.count == 256 * MemoryLayout<Float>.size else {
            throw SileroVadError.invalidOutput
        }
        let probability = probabilityData.withUnsafeBytes { $0.loadUnaligned(as: Float.self) }
        let nextState = stateData.withUnsafeBytes { bytes in
            (0..<256).map { bytes.loadUnaligned(fromByteOffset: $0 * MemoryLayout<Float>.size, as: Float.self) }
        }
        guard probability.isFinite, (0...1).contains(probability), nextState.allSatisfy({ $0.isFinite }) else {
            throw SileroVadError.invalidOutput
        }
        state = nextState
        context = Array(frame.suffix(64))
        return probability
    }

    private func tensor(_ values: [Float], shape: [NSNumber]) throws -> ORTValue {
        let data = values.withUnsafeBytes { NSMutableData(bytes: $0.baseAddress!, length: $0.count) }
        return try ORTValue(tensorData: data, elementType: .float, shape: shape)
    }
}
