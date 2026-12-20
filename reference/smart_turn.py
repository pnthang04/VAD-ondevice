"""NumPy feature extractor and CPU inference for Smart Turn v3.2."""
from pathlib import Path

import numpy as np
import onnxruntime as ort

RATE = 16000
SAMPLES = 8 * RATE
FFT = 400
HOP = 160
MODEL = Path(__file__).resolve().parents[1] / 'data/smart-turn/smart-turn-v3.2-cpu.onnx'
MODEL_SHA256 = '2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f'
MODEL_SIZE = 8_679_182


def mel_filters():
    """80 Slaney area-normalized filters over 201 FFT bins (0–8 kHz)."""
    log_step = np.log(6.4) / 27
    mel = np.linspace(0, 15 + np.log(8) / log_step, 82)
    frequencies = np.where(mel < 15, mel * 200 / 3,
                           1000 * np.exp(log_step * (mel - 15)))
    bins = np.linspace(0, RATE / 2, FFT // 2 + 1)[:, None]
    widths = np.diff(frequencies)
    rising = (bins - frequencies[:-2]) / widths[:-1]
    falling = (frequencies[2:] - bins) / widths[1:]
    return np.maximum(0, np.minimum(rising, falling)) * (2 / (frequencies[2:] - frequencies[:-2]))


FILTERS = mel_filters()
WINDOW = np.hanning(FFT + 1)[:-1]


def features(audio):
    """16 kHz mono normalized PCM float → float32 [1, 80, 800]."""
    audio = np.asarray(audio, dtype=np.float32)
    if audio.ndim != 1 or not np.isfinite(audio).all() or np.any(np.abs(audio) > 1):
        raise ValueError('Expected finite mono PCM in [-1, 1]')
    audio = audio[-SAMPLES:]
    audio = np.pad(audio, (SAMPLES - len(audio), 0))
    # Match the reference fixture's NumPy 1.x scalar promotion on NumPy 2.x.
    scale = np.float32(np.sqrt(float(audio.var()) + 1e-7))
    audio = (audio - audio.mean()) / scale
    padded = np.pad(audio, FFT // 2, mode='reflect')
    frames = np.lib.stride_tricks.sliding_window_view(padded, FFT)[::HOP][:-1]
    spectrum = np.fft.rfft(frames * WINDOW).astype(np.complex64)
    power = np.abs(spectrum, dtype=np.float64) ** 2
    mel = np.einsum('tf,fm->mt', power, FILTERS, optimize=False)
    log_mel = np.log10(np.maximum(mel, 1e-10)).astype(np.float32)
    return np.ascontiguousarray(((np.maximum(log_mel, log_mel.max() - 8) + 4) / 4)[None])


class SmartTurn:
    def __init__(self, path=MODEL):
        path = Path(path)
        if not path.is_file():
            raise FileNotFoundError(
                f'Smart Turn model missing: {path}. '
                'Run python reference/fetch_smart_turn.py --model-only'
            )
        options = ort.SessionOptions()
        options.intra_op_num_threads = 1
        options.inter_op_num_threads = 1
        options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
        self.session = ort.InferenceSession(str(path), options, providers=['CPUExecutionProvider'])

    def predict(self, audio):
        return float(self.session.run(None, {'input_features': features(audio)})[0].item())
