"""Compare clean-audio energy boundary sensitivity and input gain on local eval set."""
import json
import wave
from pathlib import Path

import numpy as np
import onnxruntime as ort
from evaluate import Recording, evaluate, find_pairs, frame_labels, read_labels
from vad_reference import VadReference, FRAME_SIZE

ROOT = Path('data/public/eval')

def boundaries(samples, regions, relative):
    result = []
    for start, end in regions:
        first, last = round(start * 16000), round(end * 16000)
        segment = samples[first:last]
        padded = np.pad(segment, (0, (-len(segment)) % 160))
        levels = np.sqrt(np.mean(padded.reshape(-1, 160) ** 2, axis=1))
        active = np.flatnonzero(levels >= max(1e-4, levels.max() * relative))
        a = max(first, first + (int(active[0]) - 2) * 160)
        b = min(last, first + (int(active[-1]) + 3) * 160)
        result.append((a / 16000, b / 16000))
    return result

def run():
    model = VadReference.__new__(VadReference)
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 1
    opts.inter_op_num_threads = 1
    model.session = ort.InferenceSession('models/silero_vad.onnx', opts, providers=['CPUExecutionProvider'])
    output = {}
    for split in ('dev', 'test'):
        groups = {(threshold, gain): [] for threshold in (0, .05, .1) for gain in (.25, 1, 2)}
        shifts = {threshold: [] for threshold in (.05, .1)}
        clipped = {gain: 0 for gain in (.25, 1, 2)}
        total = 0
        for wav_path, label_path in find_pairs(ROOT / split / 'clean'):
            with wave.open(str(wav_path), 'rb') as wav:
                samples = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2').astype(np.float32) / 32768
            regions = read_labels(label_path, len(samples) / 16000)
            labels = {0: regions, .05: boundaries(samples, regions, .05), .1: boundaries(samples, regions, .1)}
            for threshold in shifts:
                shifts[threshold].extend((new[0] - old[0]) * 1000 for old, new in zip(regions, labels[threshold]))
            total += len(samples)
            for gain in (.25, 1, 2):
                clipped[gain] += int(np.count_nonzero(np.abs(samples * gain) > 1))
                scaled = np.clip(samples * gain, -1, 1)
                model.reset()
                probs = []
                for i in range(0, len(scaled), FRAME_SIZE):
                    frame = scaled[i:i + FRAME_SIZE]
                    frame = np.pad(frame, (0, FRAME_SIZE - len(frame)))
                    probs.append(model.process_frame(frame))
                for threshold, segments in labels.items():
                    groups[threshold, gain].append(Recording(len(samples), segments, frame_labels(segments, len(samples)), probs))
        output[split] = {'metrics': {f'{t:g}/{g:g}': evaluate(v, .5, .35, 10) for (t, g), v in groups.items()}, 'mean_onset_shift_ms': {str(k): float(np.mean(v)) for k, v in shifts.items()}, 'clipped_fraction': {str(k): v / total for k, v in clipped.items()}}
        print(split, json.dumps(output[split]), flush=True)
    (ROOT / 'boundary_gain_diagnostic.json').write_text(json.dumps(output, indent=2), encoding='utf-8')

if __name__ == '__main__':
    run()
