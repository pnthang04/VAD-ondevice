"""Measure Android box resampler against a windowed-sinc FIR reference."""
import json
import wave
from pathlib import Path
import numpy as np
import onnxruntime as ort
from vad_reference import VadReference, FRAME_SIZE
from hysteresis import VadEventDetector

RATE = 16000

def box(samples, rate):
    remaining = rate
    weighted = 0
    output = []
    for sample in samples:
        weight = min(RATE, remaining)
        weighted += int(sample) * weight
        remaining -= weight
        if remaining == 0:
            output.append(weighted / rate / 32768)
            carry = RATE - weight
            weighted = int(sample) * carry
            remaining = rate - carry
    return np.asarray(output)

def fir(samples, rate):
    x = samples.astype(np.float64) / 32768
    if rate == RATE:
        return x
    taps = np.arange(-128, 129)
    cutoff = 7200 / rate
    kernel = 2 * cutoff * np.sinc(2 * cutoff * taps) * np.hamming(len(taps))
    kernel /= kernel.sum()
    filtered = np.convolve(np.pad(x, (128, 128), mode='edge'), kernel, mode='valid')
    positions = np.arange(int(len(x) * RATE / rate), dtype=np.float64) * rate / RATE
    return np.interp(positions, np.arange(len(x)), filtered)

def amplitude(x, frequency):
    x = x[200:-200]
    t = np.arange(len(x)) / RATE
    return 2 * abs(np.sum(x * np.exp(-2j * np.pi * frequency * t))) / len(x)

def run():
    results = {}
    for rate in (16000, 44100, 48000):
        results[str(rate)] = {}
        for frequency in (1000, 6000, 10000, 12000, 18000):
            if frequency >= rate / 2:
                continue
            t = np.arange(rate * 2) / rate
            pcm = np.rint(.5 * 32767 * np.sin(2 * np.pi * frequency * t)).astype(np.int16)
            alias = abs((frequency + RATE / 2) % RATE - RATE / 2)
            measurements = {}
            for name, signal in (('box', box(pcm, rate)), ('fir', fir(pcm, rate))):
                measurements[name] = 20 * np.log10(max(amplitude(signal, alias) / .5, 1e-12))
            results[str(rate)][str(frequency)] = measurements
    path = Path('data/public/eval/test/clean/000.wav')
    with wave.open(str(path), 'rb') as wav:
        original = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2')
    # Explicitly synthesize high-rate inputs by linear interpolation from the 16 kHz recording.
    original = original[:RATE * 10]
    results['audio'] = {}
    for rate in (16000, 44100, 48000):
        positions = np.arange(int(len(original) * rate / RATE), dtype=np.float64) * RATE / rate
        source = np.rint(np.interp(positions, np.arange(len(original)), original)).astype(np.int16)
        ref = original.astype(np.float64) / 32768
        results['audio'][str(rate)] = {}
        for name, signal in (('box', box(source, rate)), ('fir', fir(source, rate))):
            n = min(len(ref), len(signal))
            error = signal[:n] - ref[:n]
            results['audio'][str(rate)][name] = {'rmse': float(np.sqrt(np.mean(error ** 2))), 'snr_db': float(10 * np.log10(np.mean(ref[:n] ** 2) / np.mean(error ** 2))) if np.any(error) else None}
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    model = VadReference.__new__(VadReference)
    model.session = ort.InferenceSession('models/silero_vad.onnx', options, providers=['CPUExecutionProvider'])

    def vad(signal):
        model.reset()
        probabilities = []
        events = []
        detector = VadEventDetector()
        for i in range(0, len(signal), FRAME_SIZE):
            frame = signal[i:i + FRAME_SIZE]
            frame = np.pad(frame, (0, FRAME_SIZE - len(frame)))
            probability = model.process_frame(frame.astype(np.float32))
            probabilities.append(probability)
            event = detector.feed(probability)
            if event:
                events.append((i // FRAME_SIZE, event))
        return np.asarray(probabilities), events

    results['vad'] = {}
    for path in sorted(Path('data/public/eval/test/clean').glob('*.wav'))[:3]:
        with wave.open(str(path), 'rb') as wav:
            original = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2')[:RATE * 10]
        baseline, baseline_events = vad(original.astype(np.float32) / 32768)
        for rate in (44100, 48000):
            positions = np.arange(int(len(original) * rate / RATE), dtype=np.float64) * RATE / rate
            upsampled = np.interp(positions, np.arange(len(original)), original) / 32768
            for noise in (False, True):
                source = upsampled.copy()
                if noise:
                    source += .05 * np.sin(2 * np.pi * 12000 * np.arange(len(source)) / rate)
                pcm = np.rint(np.clip(source, -1, 32767 / 32768) * 32768).astype(np.int16)
                for name, signal in (('box', box(pcm, rate)), ('fir', fir(pcm, rate))):
                    probabilities, events = vad(signal)
                    n = min(len(probabilities), len(baseline))
                    differences = np.abs(probabilities[:n] - baseline[:n])
                    key = f'{path.stem}/{rate}/{"tone12k" if noise else "clean"}/{name}'
                    results['vad'][key] = {'mae': float(np.mean(differences)),
                        'max_difference': float(np.max(differences)),
                        'baseline_events': baseline_events, 'events': events}
    print(json.dumps(results, indent=2))
    Path('data/public/eval/resampler_diagnostic.json').write_text(json.dumps(results, indent=2), encoding='utf-8')

if __name__ == '__main__':
    run()
