"""Select hysteresis on dev, then report baseline and selected config on test."""

import argparse
import json
from itertools import product
from pathlib import Path

import onnxruntime as ort

from build_eval_set import SNRS
from evaluate import evaluate, find_pairs, load_recording
from fetch_data import PUBLIC, sha256
from vad_reference import VadReference

# Order matches evaluate(): start, end, silence frames. Speech stays at 3 frames.
BASELINE = (0.5, 0.35, 10)
CONFIGS = tuple(config for config in product(
    (0.25, 0.35, 0.5, 0.65), (0.15, 0.25, 0.35, 0.45), (3, 5, 10, 15)
) if config[1] <= config[0])


def load_split(root, split, model):
    conditions = {}
    for condition in SNRS:
        pairs = find_pairs(root / split / condition)
        conditions[condition] = [load_recording(model, *pair) for pair in pairs]
        print(f'{split}/{condition}: {len(pairs)} recordings, '
              f'{sum(len(item.truth) for item in conditions[condition])} frames', flush=True)
    return conditions


def pooled(conditions):
    return [recording for recordings in conditions.values() for recording in recordings]


def select_config(recordings):
    scores = [{'config': config, **evaluate(recordings, *config)} for config in CONFIGS]
    scores.sort(key=lambda row: (-row['f1'], row['miss_rate'], row['false_alarm_rate'],
                                 row['config']))
    return scores[0]['config'], scores


def report(conditions, chosen):
    subsets = {**conditions, 'all': pooled(conditions)}
    return {name: {'baseline': evaluate(recordings, *BASELINE),
                   'selected': evaluate(recordings, *chosen)}
            for name, recordings in subsets.items()}


def run(root):
    model = VadReference()
    dev = load_split(root, 'dev', model)
    chosen, scores = select_config(pooled(dev))
    print(f'Selected on dev: {chosen}', flush=True)
    dev_report = report(dev, chosen)
    test = load_split(root, 'test', model)
    results = {
        'baseline': BASELINE,
        'selected': chosen,
        'dev_grid': scores,
        'dev': dev_report,
        'test': report(test, chosen),
        'onnxruntime': ort.__version__,
        'model_sha256': sha256(Path(__file__).resolve().parents[1] / 'models' / 'silero_vad.onnx'),
    }
    output = root / 'results.json'
    output.write_text(json.dumps(results, indent=2), encoding='utf-8')
    print(f'Results: {output}', flush=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=PUBLIC / 'eval')
    run(parser.parse_args().root)
