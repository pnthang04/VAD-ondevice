import wave
from pathlib import Path
import numpy as np

FRAME_SIZE = 512
SAMPLE_RATE = 16000

class VadReference:
    def __init__(self, model_path=None):
        import onnxruntime as ort
        path = Path(model_path) if model_path else Path(__file__).resolve().parent.parent / 'models' / 'silero_vad.onnx'
        self.session = ort.InferenceSession(str(path), providers=['CPUExecutionProvider'])
        self.reset()

    def reset(self):
        self.state = np.zeros((2, 1, 128), dtype=np.float32)
        self.context = np.zeros((1, 64), dtype=np.float32)

    def process_frame(self, frame):
        frame = np.asarray(frame)
        if frame.shape != (FRAME_SIZE,):
            raise ValueError('frame must contain exactly 512 samples')
        if frame.dtype == np.int16:
            frame = frame.astype(np.float32) / 32768.0
        else:
            frame = frame.astype(np.float32)
        if not np.isfinite(frame).all() or np.any(np.abs(frame) > 1):
            raise ValueError('samples must be finite and in [-1, 1]')
        audio = np.concatenate((self.context, frame.reshape(1, -1)), axis=1)
        probability, state = self.session.run(None, {'input': audio, 'state': self.state, 'sr': np.array(SAMPLE_RATE, dtype=np.int64)})
        self.state = state
        self.context = audio[:, -64:].copy()
        return float(probability.item())

    def process_file(self, wav_path):
        with wave.open(str(wav_path), 'rb') as wav:
            if (wav.getnchannels(), wav.getframerate(), wav.getsampwidth(), wav.getcomptype()) != (1, SAMPLE_RATE, 2, 'NONE'):
                raise ValueError('WAV must be 16 kHz mono PCM16')
            samples = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2')
        self.reset()
        results = []
        for offset in range(0, len(samples), FRAME_SIZE):
            frame = samples[offset:offset + FRAME_SIZE]
            if len(frame) < FRAME_SIZE:
                frame = np.pad(frame, (0, FRAME_SIZE - len(frame)))
            results.append(self.process_frame(frame))
        return results
