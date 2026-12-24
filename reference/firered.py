"""Streaming FireRedVAD (Apache-2.0) as a benchmark baseline, using only NumPy and ONNX Runtime.

The published ONNX model is downloaded from the official repository. The 80 filter bank features follow
the Kaldi definition that the model was trained with. It is not part of the product.
"""
import hashlib
import os
import struct
import urllib.request
from pathlib import Path

import numpy as np

COMMIT = "c30ec49e8cc69642b0ee65362eba11b9d11c6e54"
SOURCE = f"https://raw.githubusercontent.com/FireRedTeam/FireRedVAD/{COMMIT}/pretrained_models/onnx_models/"
FILES = {
    "cmvn.ark": "c87f6f13edf0f0ec7535ddfc9cc3387d9268cb234b70182d566c5e2edf3ca473",
    "fireredvad_stream_vad.onnx": "33779744678dbac7ebbc6c593ce6bc1a9b6ae7bba2353d2e805528e6ce95e3f3",
}
CACHE = Path(__file__).resolve().parents[1] / "data" / "firered"
FFT = 512
WINDOW = (0.5 - 0.5 * np.cos(2 * np.pi * np.arange(400) / 399)) ** 0.85


def model_files():
    CACHE.mkdir(parents=True, exist_ok=True)
    for name, digest in FILES.items():
        path = CACHE / name
        if not path.exists():
            # Several processes may start together, so a file only appears once it is complete.
            partial = path.with_name(f"{name}.{os.getpid()}")
            with urllib.request.urlopen(SOURCE + name, timeout=60) as response:
                partial.write_bytes(response.read())
            partial.replace(path)
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise OSError("checksum mismatch: " + name)
    return [CACHE / name for name in FILES]


def read_cmvn(path):
    """Mean and inverse deviation from a binary Kaldi matrix of accumulated statistics."""
    data = path.read_bytes()
    at = data.index(b"\0B") + 2
    kind = {b"FM ": "<f4", b"DM ": "<f8"}[data[at:at + 3]]
    rows, columns = struct.unpack_from("<xixi", data, at + 3)
    total, squares = np.frombuffer(data, kind, rows * columns, at + 13).reshape(rows, columns).astype(float)
    mean = total[:-1] / total[-1]
    return mean, 1 / np.sqrt(np.maximum(squares[:-1] / total[-1] - mean ** 2, 1e-20))


def mel_filters(bins=80, low=20, high=8000):
    def mel(frequency):
        return 1127 * np.log(1 + frequency / 700)
    edges = np.linspace(mel(low), mel(high), bins + 2)
    points = mel(np.arange(FFT // 2) * 16000 / FFT)
    left, center, right = (edges[i:i + bins, None] for i in range(3))
    weights = np.minimum((points - left) / (center - left), (right - points) / (right - center))
    return np.pad(np.maximum(weights, 0), ((0, 0), (0, 1))).T


def filter_banks(pcm, filters):
    if len(pcm) < 400:
        return np.zeros((0, filters.shape[1]))
    windows = np.lib.stride_tricks.sliding_window_view(pcm, 400)[::160]
    output = []
    for start in range(0, len(windows), 4000):
        frame = windows[start:start + 4000].astype(float)
        frame -= frame.mean(axis=1, keepdims=True)
        frame = np.concatenate([frame[:, :1] * 0.03, frame[:, 1:] - 0.97 * frame[:, :-1]], axis=1) * WINDOW
        power = np.abs(np.fft.rfft(frame, FFT)) ** 2
        output.append(np.log(np.maximum(power @ filters, np.finfo(np.float32).eps)))
    return np.concatenate(output)


class FireRed:
    hop = 160

    def __init__(self):
        import onnxruntime as ort
        cmvn, model = model_files()
        self.mean, self.scale = read_cmvn(cmvn)
        self.filters = mel_filters()
        options = ort.SessionOptions()
        options.intra_op_num_threads = options.inter_op_num_threads = 1
        self.session = ort.InferenceSession(str(model), options, providers=["CPUExecutionProvider"])

    def scores(self, pcm):
        """One probability per 10 ms. The last frames repeat because their 25 ms window is incomplete."""
        count = -(-len(pcm) // self.hop)
        features = (filter_banks(pcm, self.filters) - self.mean) * self.scale
        if not len(features):
            return np.zeros(count, np.float32)
        values = self.session.run(["probs"], {"feat": features[None].astype(np.float32)})[0].reshape(-1)
        return np.pad(values, (0, max(0, count - len(values))), mode="edge")[:count]
