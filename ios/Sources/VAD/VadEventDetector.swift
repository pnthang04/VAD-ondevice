public enum VadEvent: Equatable {
    case speechStart
    case speechEnd
}

public struct VadEventDetector {
    private var speaking = false
    private var consecutive = 0

    public init() {}

    public mutating func feed(_ probability: Float) -> VadEvent? {
        if speaking {
            consecutive = probability < 0.35 ? consecutive + 1 : 0
            if consecutive == 10 {
                speaking = false
                consecutive = 0
                return .speechEnd
            }
        } else {
            consecutive = probability >= 0.5 ? consecutive + 1 : 0
            if consecutive == 3 {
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
