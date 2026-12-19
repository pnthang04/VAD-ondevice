import struct


def _float32(value):
    return struct.unpack("f", struct.pack("f", value))[0]


class VadEventDetector:
    def __init__(self, start_threshold=0.5, end_threshold=0.35, min_speech_frames=3, min_silence_frames=10):
        if not 0 <= end_threshold <= start_threshold <= 1 or min_speech_frames < 1 or min_silence_frames < 1:
            raise ValueError('invalid hysteresis parameters')
        self.start_threshold = _float32(start_threshold)
        self.end_threshold = _float32(end_threshold)
        self.min_speech_frames = min_speech_frames
        self.min_silence_frames = min_silence_frames
        self.reset()

    def reset(self):
        self.speech = False
        self.count = 0

    def feed(self, probability):
        if not 0 <= probability <= 1:
            raise ValueError('probability must be in [0, 1]')
        probability = _float32(probability)
        matches = probability < self.end_threshold if self.speech else probability >= self.start_threshold
        self.count = self.count + 1 if matches else 0
        limit = self.min_silence_frames if self.speech else self.min_speech_frames
        if self.count >= limit:
            self.speech = not self.speech
            self.count = 0
            return 'SPEECH_START' if self.speech else 'SPEECH_END'
        return None
