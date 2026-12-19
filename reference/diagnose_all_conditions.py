"""Compare fixed clean-derived energy labels across all SNRs without tuning on test."""
import json
import wave
from pathlib import Path
import numpy as np
import onnxruntime as ort
from diagnose_boundaries import boundaries
from evaluate import Recording, evaluate, find_pairs, frame_labels, read_labels
from vad_reference import VadReference, FRAME_SIZE

ROOT = Path('data/public/eval')

def read_audio(path):
    with wave.open(str(path), 'rb') as wav:
        return np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2').astype(np.float32) / 32768

def run():
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    model = VadReference.__new__(VadReference)
    model.session = ort.InferenceSession('models/silero_vad.onnx', options, providers=['CPUExecutionProvider'])
    result = {}
    for split in ('dev', 'test'):
        labels = {}
        for audio, text in find_pairs(ROOT / split / 'clean'):
            samples = read_audio(audio)
            original = read_labels(text, len(samples) / 16000)
            labels[audio.stem] = {0: original, .05: boundaries(samples, original, .05), .1: boundaries(samples, original, .1)}
        by_threshold = {v: [] for v in (0, .05, .1)}
        result[split] = {}
        for condition in ('clean', '20db', '10db', '5db', '0db'):
            per_threshold = {v: [] for v in by_threshold}
            for audio, _ in find_pairs(ROOT / split / condition):
                samples = read_audio(audio)
                model.reset()
                probabilities = []
                for i in range(0, len(samples), FRAME_SIZE):
                    frame = samples[i:i + FRAME_SIZE]
                    frame = np.pad(frame, (0, FRAME_SIZE - len(frame)))
                    probabilities.append(model.process_frame(frame))
                for threshold, segments in labels[audio.stem].items():
                    record = Recording(len(samples), segments, frame_labels(segments, len(samples)), probabilities)
                    per_threshold[threshold].append(record)
                    by_threshold[threshold].append(record)
            result[split][condition] = {str(t): evaluate(records, .5, .35, 10) for t, records in per_threshold.items()}
            print(split, condition, flush=True)
        result[split]['all'] = {str(t): evaluate(records, .5, .35, 10) for t, records in by_threshold.items()}
        print(split, json.dumps(result[split]['all']), flush=True)
    (ROOT / 'boundary_all_conditions.json').write_text(json.dumps(result, indent=2), encoding='utf-8')

if __name__ == '__main__':
    run()
