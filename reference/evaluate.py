import argparse
import wave
from dataclasses import dataclass
from itertools import product
from pathlib import Path

import numpy as np

from hysteresis import VadEventDetector
from vad_reference import FRAME_SIZE, SAMPLE_RATE, VadReference

FRAME_MS = FRAME_SIZE * 1000 // SAMPLE_RATE


def read_labels(path, duration):
    """Read Audacity region labels and return their sorted, merged union."""
    segments = []
    with Path(path).open(encoding='utf-8-sig') as labels:
        for line_number, line in enumerate(labels, 1):
            if not line.strip():
                continue
            fields = line.rstrip('\r\n').split('\t')
            try:
                if len(fields) not in (2, 3):
                    raise ValueError('expected two times and an optional label')
                start, end = map(float, fields[:2])
                # Audacity may round the final timestamp to microseconds.
                if not 0 <= start < end <= duration + 1e-6 or start >= duration:
                    raise ValueError('expected 0 <= start < end <= audio duration')
                segments.append((start, min(end, duration)))
            except ValueError as error:
                raise ValueError(f'{path}:{line_number}: {error}') from error

    merged = []
    for start, end in sorted(segments):
        if merged and start <= merged[-1][1]:
            merged[-1] = (merged[-1][0], max(end, merged[-1][1]))
        else:
            merged.append((start, end))
    return merged


def frame_end_times(sample_count):
    return np.minimum(np.arange(FRAME_SIZE, sample_count + FRAME_SIZE, FRAME_SIZE),
                      sample_count) / SAMPLE_RATE


def frame_labels(segments, sample_count):
    """A frame is speech if its actual audio midpoint is inside a region."""
    starts = np.arange(0, sample_count, FRAME_SIZE)
    ends = np.minimum(starts + FRAME_SIZE, sample_count)
    midpoints = (starts + ends) / (2 * SAMPLE_RATE)
    labels = np.zeros(len(starts), dtype=bool)
    for start, end in segments:
        first, last = np.searchsorted(midpoints, [start, end])
        labels[first:last] = True
    return labels


def predict_frames(probabilities, start_threshold, end_threshold, min_silence_frames):
    detector = VadEventDetector(start_threshold=start_threshold,
                                end_threshold=end_threshold,
                                min_silence_frames=min_silence_frames)
    predictions = []
    for probability in probabilities:
        detector.feed(probability)
        predictions.append(detector.speech)
    return np.asarray(predictions, dtype=bool)


def calculate_metrics(truth, predictions):
    truth = np.asarray(truth, dtype=bool)
    predictions = np.asarray(predictions, dtype=bool)
    if truth.shape != predictions.shape:
        raise ValueError('truth and predictions must have the same shape')
    tp = int(np.count_nonzero(truth & predictions))
    fp = int(np.count_nonzero(~truth & predictions))
    fn = int(np.count_nonzero(truth & ~predictions))
    tn = int(np.count_nonzero(~truth & ~predictions))

    def divide(numerator, denominator):
        return numerator / denominator if denominator else None

    return {
        'precision': divide(tp, tp + fp),
        'recall': divide(tp, tp + fn),
        'f1': divide(2 * tp, 2 * tp + fp + fn),
        'false_alarm_rate': divide(fp, fp + tn),
        'miss_rate': divide(fn, fn + tp),
    }


def onset_delays(segments, predictions, sample_count):
    """Return delay in ms for each region, or None if never detected in it."""
    ends = frame_end_times(sample_count)
    predictions = np.asarray(predictions, dtype=bool)
    if predictions.shape != ends.shape:
        raise ValueError('predictions must match the number of audio frames')
    previous = np.zeros_like(predictions)
    previous[1:] = predictions[:-1]
    speech_starts = ends[predictions & ~previous]
    delays = []
    for start, end in segments:
        last_decision = np.searchsorted(ends, start, side='right') - 1
        if last_decision >= 0 and predictions[last_decision]:
            delays.append(0.0)
            continue
        next_start = np.searchsorted(speech_starts, start)
        if next_start < len(speech_starts) and speech_starts[next_start] < end:
            delays.append((speech_starts[next_start] - start) * 1000)
        else:
            delays.append(None)
    return delays


@dataclass
class Recording:
    sample_count: int
    segments: list
    truth: np.ndarray
    probabilities: list


def find_pairs(directory):
    if not directory.is_dir():
        raise ValueError(f'Not a directory: {directory}')
    wavs = {path.stem: path for path in directory.iterdir()
            if path.is_file() and path.suffix.lower() == '.wav'}
    labels = {path.stem: path for path in directory.iterdir()
              if path.is_file() and path.suffix.lower() == '.txt'}
    if wavs.keys() != labels.keys():
        raise ValueError('Missing paired files for: ' + ', '.join(sorted(wavs.keys() ^ labels.keys())))
    if not wavs:
        raise ValueError('No WAV/TXT pairs found; no evaluation performed.')
    return [(wavs[name], labels[name]) for name in sorted(wavs)]


def load_recording(model, wav_path, label_path):
    try:
        with wave.open(str(wav_path), 'rb') as wav:
            if (wav.getnchannels(), wav.getframerate(), wav.getsampwidth(),
                    wav.getcomptype()) != (1, SAMPLE_RATE, 2, 'NONE'):
                raise ValueError('WAV must be 16 kHz mono PCM16')
            sample_count = wav.getnframes()
            if not sample_count:
                raise ValueError('WAV is empty')
    except (ValueError, wave.Error, EOFError) as error:
        raise ValueError(f'{wav_path}: {error}') from error
    segments = read_labels(label_path, sample_count / SAMPLE_RATE)
    truth = frame_labels(segments, sample_count)
    probabilities = model.process_file(wav_path)
    if len(probabilities) != len(truth):
        raise ValueError(f'{wav_path}: frame count does not match WAV header')
    return Recording(sample_count, segments, truth, probabilities)


def evaluate(recordings, start_threshold, end_threshold, min_silence_frames):
    predictions = []
    delays = []
    for recording in recordings:
        predicted = predict_frames(recording.probabilities, start_threshold,
                                   end_threshold, min_silence_frames)
        predictions.append(predicted)
        delays.extend(onset_delays(recording.segments, predicted, recording.sample_count))
    metrics = calculate_metrics(np.concatenate([item.truth for item in recordings]),
                                np.concatenate(predictions))
    detected = [delay for delay in delays if delay is not None]
    metrics['mean_delay_ms'] = sum(detected) / len(detected) if detected else None
    metrics['detected_segments'] = len(detected)
    metrics['total_segments'] = len(delays)
    return metrics


def format_metric(value, precision=3):
    return 'N/A' if value is None else f'{value:.{precision}f}'


def main(argv=None):
    parser = argparse.ArgumentParser(description='Evaluate Silero VAD on labeled WAV files.')
    parser.add_argument('directory', type=Path, help='Directory with WAV/TXT pairs')
    parser.add_argument('--start-thresholds', nargs='+', type=float, default=[0.5])
    parser.add_argument('--end-thresholds', nargs='+', type=float, default=[0.35])
    parser.add_argument('--min-silence-ms', nargs='+', type=int, default=[320])
    args = parser.parse_args(argv)

    if any(not 0 <= threshold <= 1 for threshold in args.start_thresholds + args.end_thresholds):
        parser.error('thresholds must be in [0, 1]')
    if any(ms <= 0 for ms in args.min_silence_ms):
        parser.error('min silence must be positive')
    silence_frames = sorted({(ms + FRAME_MS - 1) // FRAME_MS for ms in args.min_silence_ms})
    configs = [(start, end, frames) for start, end, frames in
               product(args.start_thresholds, args.end_thresholds, silence_frames) if end <= start]
    if not configs:
        parser.error('at least one combination must have end threshold <= start threshold')

    try:
        pairs = find_pairs(args.directory)
        model = VadReference()
        recordings = [load_recording(model, wav, labels) for wav, labels in pairs]
    except (OSError, ValueError, wave.Error, EOFError) as error:
        parser.error(str(error))

    total_frames = sum(len(item.truth) for item in recordings)
    print(f'Files: {len(recordings)} | Frames: {total_frames} | Frame duration: {FRAME_MS} ms')
    print('Rates are fractions; delay is mean onset delay among detected segments.')
    print(f'{"Start":>7} {"End":>7} {"Sil(ms)":>8} {"Prec":>7} {"Recall":>7} '
          f'{"F1":>7} {"FAR":>7} {"Miss":>7} {"Delay(ms)":>10} {"Detected/All":>14}')
    for start, end, frames in configs:
        metrics = evaluate(recordings, start, end, frames)
        rates = [format_metric(metrics[key]) for key in
                 ('precision', 'recall', 'f1', 'false_alarm_rate', 'miss_rate')]
        delay = format_metric(metrics['mean_delay_ms'], precision=1)
        detected = f'{metrics["detected_segments"]}/{metrics["total_segments"]}'
        print(f'{start:7g} {end:7g} {frames * FRAME_MS:8d} '
              + ' '.join(f'{rate:>7}' for rate in rates)
              + f' {delay:>10} {detected:>14}')


if __name__ == '__main__':
    main()
