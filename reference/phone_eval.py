"""Evaluate deterministic phone stress conditions on existing FLEURS pairs."""

import argparse
import csv
import json
import zipfile
from dataclasses import replace
from pathlib import Path

import numpy as np
import onnxruntime as ort

from build_eval_set import mix_at_snr, noise_track, read_wav, resample, SEED
from evaluate import Recording, evaluate, find_pairs, frame_labels, predict_frames, read_labels
from fetch_data import NOISE_CATEGORIES, PUBLIC, download
from tune_eval import BASELINE, select_config
from vad_reference import FRAME_SIZE, SAMPLE_RATE, VadReference

DEMAND = {
    'office_ambient': ('OOFFICE', 88_995_191,
                       '7570c952f621990d0d71b8398107d9a78066254f883a5569abec9c233ffda358'),
    'traffic_ambient': ('STRAFFIC', 118_572_691,
                        '2df9b444afb3b789df92d96cb6f58a50653cdbbbe7e7e74fcd9de2af6385fbea'),
    'cafeteria_babble': ('PCAFETER', 107_431_494,
                         '89be7194b83cd583c4b12f4bf7c19e9cf0e612b95312e9f4aedc968cd811bcd5'),
}
RIR_URL = ('https://huggingface.co/datasets/mandipgoswami/RIR-Bench-Hard/resolve/'
           '3475d43a384a4325309d701cc95743b81479de36/data/rirs/long_t60')
RIRS = {
    'long_t60_0000.wav': (47_228, '6ba4d8b6435ba7390c96eeb8c78fdcfcc703c7593ec37fbd65215151f864614d'),
    'long_t60_0001.wav': (47_996, '46b7920b9b8c430d0afacbf1e94886d925b45930af37b67689db6f79786a949e'),
}


class EvaluationModel(VadReference):
    def __init__(self):
        options = ort.SessionOptions()
        options.intra_op_num_threads = 1
        options.inter_op_num_threads = 1
        model = PUBLIC.parents[1] / 'models' / 'silero_vad.onnx'
        self.session = ort.InferenceSession(str(model), options, providers=['CPUExecutionProvider'])
        self.reset()


def fetch_extra(url, path, size, digest):
    for attempt in range(2):
        try:
            download(url, path, size, digest)
            return
        except OSError:
            if attempt == 1:
                raise


def rir_conditions(directory, model, clean_pairs):
    result = {}
    for name, (size, digest) in RIRS.items():
        path = directory / name
        fetch_extra(f'{RIR_URL}/{name}', path, size, digest)
        rir, rate = read_wav(path.read_bytes())
        rir = resample(rir, rate)
        rir = 0.5 * rir / np.linalg.norm(rir)
        items = []
        for wav, label in clean_pairs:
            clean, _ = read_wav(wav.read_bytes())
            regions = read_labels(label, len(clean) / SAMPLE_RATE)
            items.append(infer(model, reverberate(clean, rir), regions))
        result[path.stem] = items
    return result


def demand_conditions(directory, model, clean_pairs, seed):
    result = {}
    mixtures = {}
    rng = np.random.default_rng(seed)
    for condition, (name, size, digest) in DEMAND.items():
        filename = f'{name}_16k.zip'
        url = f'https://zenodo.org/records/1227121/files/{filename}'
        path = directory / filename
        fetch_extra(url, path, size, digest)
        with zipfile.ZipFile(path) as archive:
            samples, rate = read_wav(archive.read(f'{name}/ch01.wav'))
        if rate != SAMPLE_RATE:
            raise ValueError(f'Unexpected sample rate: {path}')
        window = 15 * SAMPLE_RATE
        result[condition] = [infer(model, samples[start:start + window], [])
                             for start in range(0, len(samples), window)]
        mixtures[condition] = []
        for wav, label in clean_pairs:
            clean, _ = read_wav(wav.read_bytes())
            regions = read_labels(label, len(clean) / SAMPLE_RATE)
            start = rng.integers(0, len(samples) - len(clean) + 1)
            noise = samples[start:start + len(clean)]
            sample_regions = [(round(a * SAMPLE_RATE), round(b * SAMPLE_RATE))
                              for a, b in regions]
            mixed = mix_at_snr(clean, noise, sample_regions, 5)
            mixtures[condition].append(infer(model, mixed, regions))
    return result, mixtures


def reverberate(clean, rir):
    size = len(clean) + len(rir) - 1
    fft_size = 1 << (size - 1).bit_length()
    wet = np.fft.irfft(np.fft.rfft(clean, fft_size) * np.fft.rfft(rir, fft_size), fft_size)
    return wet[:len(clean)]


def phone_conditions(clean, rng):
    rir = np.zeros(3201)
    rir[0] = 0.35
    taps = np.arange(160, len(rir))
    rir[taps] = rng.normal(0, 0.025, len(taps)) * np.exp(-taps / 900)
    offsets = np.arange(-128, 129)
    low, high = 300 / SAMPLE_RATE, 3400 / SAMPLE_RATE
    band = (2 * high * np.sinc(2 * high * offsets)
            - 2 * low * np.sinc(2 * low * offsets)) * np.hamming(len(offsets))
    filtered = np.convolve(np.pad(clean, (128, 128)), band, mode='valid')
    return {'clean': clean, 'quiet': clean * 0.1, 'far': reverberate(clean, rir),
            'telephone': filtered, 'clipping': np.clip(clean * 12, -1, 1)}


def impulse_noise(length, rng):
    audio = np.zeros(length)
    for start in range(SAMPLE_RATE // 2, length, SAMPLE_RATE):
        width = min(length - start, int(rng.integers(16, 320)))
        audio[start:start + width] = rng.uniform(-0.9, 0.9, width) * np.exp(
            -np.arange(width) / (width / 5))
    return audio


def proxy_regions(clean, regions, ratio):
    """Re-estimate edges within each clean utterance, with a 20 ms guard."""
    result = []
    block = SAMPLE_RATE // 100
    for onset, offset in regions:
        start, stop = round(onset * SAMPLE_RATE), round(offset * SAMPLE_RATE)
        clip = clean[start:stop]
        blocks = np.pad(clip, (0, -len(clip) % block)).reshape(-1, block)
        levels = np.sqrt(np.mean(blocks ** 2, axis=1))
        active = np.flatnonzero(levels >= max(1e-4, ratio * levels.max()))
        if active.size:
            left = start + max(0, active[0] - 2) * block
            right = min(stop, start + (active[-1] + 3) * block)
            result.append((left / SAMPLE_RATE, right / SAMPLE_RATE))
    return result


def scores(items, config):
    metrics = evaluate(items, *config)
    minutes = sum(item.sample_count for item in items) / SAMPLE_RATE / 60
    metrics.update(files=len(items), minutes=minutes)
    if all(not item.segments for item in items):
        starts = 0
        for item in items:
            predicted = predict_frames(item.probabilities, *config)
            starts += int(np.count_nonzero(predicted & ~np.r_[False, predicted[:-1]]))
        metrics.update(false_starts=starts, false_starts_per_minute=starts / minutes)
    return metrics


def infer(model, audio, regions):
    pcm = np.rint(np.clip(audio, -1, 1) * 32767).astype(np.int16)
    padded = np.pad(pcm, (0, -len(pcm) % FRAME_SIZE))
    model.reset()
    probabilities = [model.process_frame(frame) for frame in padded.reshape(-1, FRAME_SIZE)]
    return Recording(len(audio), regions, frame_labels(regions, len(audio)), probabilities)


def load_conditions(root, split, model, seed):
    rng = np.random.default_rng(seed)
    conditions = {}
    sensitivity = {}
    for wav, label in find_pairs(root / 'eval' / split / 'clean'):
        clean, rate = read_wav(wav.read_bytes())
        if rate != SAMPLE_RATE:
            raise ValueError(f'Unexpected sample rate: {wav}')
        regions = read_labels(label, len(clean) / SAMPLE_RATE)
        variants = {name: proxy_regions(clean, regions, ratio)
                    for name, ratio in [('rms_3pct', 0.03), ('rms_10pct', 0.10)]}
        for name, audio in phone_conditions(clean, rng).items():
            item = infer(model, audio, regions)
            conditions.setdefault(name, []).append(item)
            for variant, segments in variants.items():
                sensitivity.setdefault(variant, {}).setdefault(name, []).append(replace(
                    item, segments=segments, truth=frame_labels(segments, len(audio))))
    negatives = {'impulse': [infer(model, impulse_noise(15 * SAMPLE_RATE, rng), [])
                             for _ in range(8)]}
    with (root / 'noise' / 'esc50.csv').open(encoding='utf-8', newline='') as stream:
        rows = list(csv.DictReader(stream))
    for category in NOISE_CATEGORIES:
        names = {row['filename'] for row in rows if row['category'] == category}
        clips = []
        negatives[category] = []
        for path in sorted((root / 'noise' / split).glob('*.wav')):
            if path.name in names:
                samples, rate = read_wav(path.read_bytes())
                audio = resample(samples, rate)
                clips.append((path.name, audio))
                negatives[category].append(infer(model, audio, []))
        for wav, label in find_pairs(root / 'eval' / split / 'clean'):
            clean, _ = read_wav(wav.read_bytes())
            regions = read_labels(label, len(clean) / SAMPLE_RATE)
            sample_regions = [(round(a * SAMPLE_RATE), round(b * SAMPLE_RATE))
                              for a, b in regions]
            noise, _ = noise_track(clips, len(clean), rng)
            audio = mix_at_snr(clean, noise, sample_regions, 5)
            conditions.setdefault(f'{category}_5db', []).append(infer(model, audio, regions))
    print(f'Finished inference for {split}', flush=True)
    negatives['all'] = [item for group in negatives.values() for item in group]
    return conditions, negatives, sensitivity


def ambient_scores(items, config):
    metrics = scores(items, config)
    return {'files': metrics['files'], 'minutes': metrics['minutes'],
            'active_frame_fraction': metrics['false_alarm_rate'],
            'starts': metrics['false_starts'], 'starts_per_minute': metrics['false_starts_per_minute']}


def run(root, seed, demand_directory=None):
    model = EvaluationModel()
    dev, dev_negative, dev_sensitivity = load_conditions(root, 'dev', model, seed)
    chosen, _ = select_config([item for group in (*dev.values(), dev_negative['all'])
                               for item in group])
    print(f'Selected on dev: {chosen}', flush=True)
    test, test_negative, test_sensitivity = load_conditions(root, 'test', model, seed + 1)

    def compare(conditions):
        return {name: {'baseline': scores(items, BASELINE), 'selected': scores(items, chosen)}
                for name, items in conditions.items()}

    ambient, mixtures, rirs = {}, {}, {}
    if demand_directory:
        pairs = find_pairs(root / 'eval' / 'test' / 'clean')
        ambient, mixtures = demand_conditions(demand_directory, model, pairs, seed + 2)
        rirs = rir_conditions(demand_directory, model, pairs)
    return {'seed': seed, 'baseline': BASELINE, 'selected': chosen,
            'dev': compare(dev), 'test': compare(test),
            'dev_negative': compare(dev_negative), 'test_negative': compare(test_negative),
            'test_ambient': {name: {'baseline': ambient_scores(items, BASELINE),
                                    'selected': ambient_scores(items, chosen)}
                             for name, items in ambient.items()},
            'test_ambient_mixtures_5db': compare(mixtures),
            'test_external_rirs': compare(rirs),
            'dev_sensitivity': {name: compare(group) for name, group in dev_sensitivity.items()},
            'test_sensitivity': {name: compare(group) for name, group in test_sensitivity.items()}}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=PUBLIC)
    parser.add_argument('--seed', type=int, default=SEED)
    parser.add_argument('--demand-directory', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    args.output.write_text(json.dumps(run(args.root, args.seed, args.demand_directory), indent=2),
                           encoding='utf-8')
