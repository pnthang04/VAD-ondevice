"""Reproduce Stage 1 CPU latency and Windows process RSS measurements."""

import argparse
import hashlib
import json
import platform
import subprocess
import sys
import time
import wave
from pathlib import Path

import numpy as np
import onnxruntime as ort
import psutil

from benchmark_optimized import ROOT, configs, session_options
from vad_reference import FRAME_SIZE, SAMPLE_RATE


def measurements(config):
    name, filename, level, arena, pattern, spinning = config
    path = ROOT / filename
    paths = [ROOT / 'data/public/eval/test' / condition / '000.wav'
             for condition in ('clean', '0db')]
    streams = []
    for wav_path in paths:
        with wave.open(str(wav_path), 'rb') as wav:
            if (wav.getnchannels(), wav.getframerate(), wav.getsampwidth(), wav.getcomptype()) != (1, SAMPLE_RATE, 2, 'NONE'):
                raise ValueError(f'Invalid WAV format: {wav_path}')
            samples = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2').astype(np.float32) / 32768
        streams.append(np.pad(samples, (0, (-len(samples)) % FRAME_SIZE)).reshape(-1, FRAME_SIZE))

    process = psutil.Process()
    before = process.memory_info().rss
    options = session_options(getattr(ort.GraphOptimizationLevel, level), arena, pattern, spinning)
    session = ort.InferenceSession(str(path), sess_options=options, providers=['CPUExecutionProvider'])
    use_sr = any(item.name == 'sr' for item in session.get_inputs())
    sr = np.array(SAMPLE_RATE, dtype=np.int64)

    def replay(frames):
        state = np.zeros((2, 1, 128), np.float32)
        context = np.zeros((1, 64), np.float32)
        elapsed = []
        for frame in frames:
            audio = np.concatenate((context, frame.reshape(1, -1)), axis=1)
            inputs = {'input': audio, 'state': state}
            if use_sr:
                inputs['sr'] = sr
            start = time.perf_counter_ns()
            probability, state = session.run(None, inputs)
            elapsed.append((time.perf_counter_ns() - start) / 1e6)
            context = audio[:, -64:].copy()
            if not np.isfinite(probability).all() or not np.isfinite(state).all():
                raise ValueError('Non-finite inference output')
        return elapsed

    def statistics(elapsed):
        return {'p50': float(np.percentile(elapsed, 50)),
                'p95': float(np.percentile(elapsed, 95)), 'calls': len(elapsed)}

    replay(streams[0][:100])
    warm = process.memory_info().rss
    elapsed, repeats = [], []
    for _ in range(3):
        group = [value for frames in streams for value in replay(frames)]
        elapsed.extend(group)
        repeats.append(statistics(group))
    after = process.memory_info().rss
    return {'name': name, 'path': filename, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
            'bytes': path.stat().st_size, 'optimization': level, 'arena': arena, 'pattern': pattern,
            'spinning': spinning, **statistics(elapsed), 'repeats': repeats,
            'rss_before': before, 'rss_warm': warm, 'rss_after': after,
            'rss_delta_after': after - before, 'runtime': ort.__version__, 'platform': platform.platform()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=ROOT / 'docs/reports/stage-1-timing.json')
    parser.add_argument('--worker', help=argparse.SUPPRESS)
    args = parser.parse_args()
    if args.worker:
        print(json.dumps(measurements(json.loads(args.worker))))
        return
    rows = [(name, 'models/silero_vad.onnx', level.name, arena, pattern, spinning)
            for name, level, arena, pattern, spinning in configs()]
    for name, filename, level, spinning in (
        ('optimized', 'silero_vad_optimized.onnx', 'ORT_DISABLE_ALL', True),
        ('ort', 'silero_vad_ort.ort', 'ORT_DISABLE_ALL', True),
        ('16k', 'silero_vad_16k.onnx', 'ORT_ENABLE_ALL', False),
        ('16k_int8', 'silero_vad_16k_int8.onnx', 'ORT_ENABLE_ALL', False),
    ):
        rows.append((name, f'models/optimized/{filename}', level, True, True, spinning))
    output = {'method': 'Independent process per configuration; 100-frame warmup; three complete passes over test/clean/000.wav and test/0db/000.wav; CPU EP, intra/inter 1, sequential; session.run latency in ms; process RSS in bytes before session and after warmup/replays.', 'results': []}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    for config in rows:
        result = subprocess.run([sys.executable, '-B', __file__, '--worker', json.dumps(config)],
                                capture_output=True, text=True, check=True)
        row = json.loads(result.stdout)
        output['results'].append(row)
        args.output.write_text(json.dumps(output, indent=2), encoding='utf-8')
        print(row['name'], row['p50'], row['p95'], row['rss_delta_after'], flush=True)


if __name__ == '__main__':
    main()
