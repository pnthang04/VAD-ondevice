public enum VadEvent: Equatable {
    case speechStart
    case speechEnd
}

public enum VadEventDetectorError: Error, Equatable {
    case invalidConfiguration
    case invalidProbability
}

public struct VadEventDetector {
    private let startThreshold: Float
    private let endThreshold: Float
    private let minSpeechFrames: Int
    private let minSilenceFrames: Int
    private var speaking = false
    private var consecutive = 0

    public init(
        startThreshold: Float = 0.5,
        endThreshold: Float = 0.35,
        minSpeechFrames: Int = 3,
        minSilenceFrames: Int = 10
    ) throws {
        guard startThreshold.isFinite, endThreshold.isFinite,
              0 <= endThreshold, endThreshold <= startThreshold, startThreshold <= 1,
              minSpeechFrames >= 1, minSilenceFrames >= 1 else {
            throw VadEventDetectorError.invalidConfiguration
        }
        self.startThreshold = startThreshold
        self.endThreshold = endThreshold
        self.minSpeechFrames = minSpeechFrames
        self.minSilenceFrames = minSilenceFrames
    }

    public mutating func feed(_ probability: Float) throws -> VadEvent? {
        guard probability.isFinite, (0.0...1.0).contains(probability) else {
            throw VadEventDetectorError.invalidProbability
        }
        if speaking {
            consecutive = probability < endThreshold ? consecutive + 1 : 0
            if consecutive == minSilenceFrames {
                speaking = false
                consecutive = 0
                return .speechEnd
            }
        } else {
            consecutive = probability >= startThreshold ? consecutive + 1 : 0
            if consecutive == minSpeechFrames {
                speaking = true
                consecutive = 0
                return .speechStart
            }
        }
        return nil
    }

    public mutating func reset() {
        speaking = false
        consecutive = 0
    }
}
