"""Compare on-device VADs and select a low false alarm preset on held-out languages.

Every detector sees the same 16 kHz PCM16 audio. Decisions are scored on a shared
10 ms grid, so detectors with 10, 16 and 32 ms frames are treated alike.
Optional packages (webrtcvad, ten_vad) are used only when they are installed.
False alarms are also counted on noise and instrumental music, where every detection is wrong.
"""
import argparse
import json
import platform
import time
import wave
from collections import defaultdict
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np

from fetch_data import sha256
from fetch_human_vad import MANIFEST, ROOT
from firered import FireRed
from utterances import utterances
from vad_reference import SAMPLE_RATE as RATE

REPO = Path(__file__).resolve().parents[1]
MODEL = REPO / "models" / "optimized" / "silero_vad_16k.onnx"
GRID = RATE // 100
SEED = 20261224
REPLICATES = 1000
DEV = ("indic", "vox", "ami")
TEST = "viyt"
# The published labels start at 43.1 s, but the video opens with clear narration. An independent speech
# recognizer transcribes it as fluent Vietnamese, so scoring it would count correct detections as errors.
MISLABELLED = {"vi_050"}
ORIGINAL = "viyt-as-published"
NONSPEECH = Path(__file__).with_name("nonspeech_manifest.json")
# start threshold, end threshold, speech frames, silence frames
DEFAULT = (0.5, 0.35, 3, 10)
STARTS = (0.5, 0.6, 0.7, 0.8, 0.9)
GAPS = (0.15, 0.3)
HOLDS = (1, 2, 3, 4, 6, 8, 10)


def configurations():
    return [(start, round(start - gap, 2), 3, hold)
            for start in STARTS for gap in GAPS for hold in HOLDS]


def hysteresis(probabilities, config):
    """Boolean state after each frame, with the same float32 rules as the SDK."""
    start, end = float(np.float32(config[0])), float(np.float32(config[1]))
    speech, count, states = False, 0, []
    for value in np.asarray(probabilities, np.float32).tolist():
        count = count + 1 if (value < end if speech else value >= start) else 0
        if count >= config[3 if speech else 2]:
            speech, count = not speech, 0
        states.append(speech)
    return np.array(states, bool)


def to_grid(values, hop, samples):
    """Value of the detector frame that covers the middle of each 10 ms bin."""
    middles = np.arange(GRID // 2, samples, GRID)
    return np.asarray(values)[np.minimum(middles // hop, len(values) - 1)]


def grid_labels(segments, samples):
    middles = np.arange(GRID // 2, samples, GRID) / RATE
    truth = np.zeros(len(middles), bool)
    for start, end in segments:
        first, last = np.searchsorted(middles, [start, end])
        truth[first:last] = True
    return truth


def auc(scores, truth):
    """Area under the ROC curve with ties handled by average ranks."""
    positives, negatives = float(np.count_nonzero(truth)), float(np.count_nonzero(~truth))
    if not positives or not negatives:
        return None
    _, inverse, sizes = np.unique(scores, return_inverse=True, return_counts=True)
    ranks = np.cumsum(sizes) - (sizes - 1) / 2
    return float((ranks[inverse][truth].sum() - positives * (positives + 1) / 2)
                 / (positives * negatives))


def counts(truth, prediction):
    return np.array([np.count_nonzero(truth & prediction), np.count_nonzero(~truth & prediction),
                     np.count_nonzero(truth & ~prediction), np.count_nonzero(~truth & ~prediction)],
                    dtype=float)


def rates(total):
    tp, fp, fn, tn = total
    return dict(f1=2 * tp / (2 * tp + fp + fn), miss=fn / (tp + fn), far=fp / (fp + tn))


def interval(rows, statistic):
    """Percentile interval that resamples whole recordings."""
    rows = np.asarray(rows)
    picks = np.random.default_rng(SEED).integers(len(rows), size=(REPLICATES, len(rows)))
    return np.percentile([statistic(rows[pick]) for pick in picks], [2.5, 97.5]).tolist()


class Silero:
    hop = 512

    def __init__(self):
        import onnxruntime as ort
        options = ort.SessionOptions()
        options.intra_op_num_threads = options.inter_op_num_threads = 1
        self.session = ort.InferenceSession(str(MODEL), options, providers=["CPUExecutionProvider"])

    def scores(self, pcm):
        state = np.zeros((2, 1, 128), np.float32)
        window = np.zeros((1, 576), np.float32)
        output = []
        for frame in frames(pcm, self.hop):
            window[0, :64] = window[0, -64:]
            window[0, 64:] = frame / np.float32(32768)
            probability, state = self.session.run(None, {"input": window, "state": state})
            output.append(probability.item())
        return np.array(output, np.float32)


class Ten:
    hop = 256

    def __init__(self):
        from ten_vad import TenVad
        self.create = TenVad

    def scores(self, pcm):
        detector = self.create(self.hop, 0.5)
        return np.array([detector.process(frame)[0] for frame in frames(pcm, self.hop)], np.float32)


class WebRtc:
    hop = 160

    def __init__(self, mode):
        from webrtcvad import Vad
        self.create, self.mode = Vad, mode

    def scores(self, pcm):
        detector = self.create(self.mode)
        return np.array([detector.is_speech(frame.tobytes(), RATE)
                         for frame in frames(pcm, self.hop)], np.float32)


def frames(pcm, size):
    return np.pad(pcm, (0, -len(pcm) % size)).astype(np.int16).reshape(-1, size)


def detectors():
    factories = {"silero": Silero, "ten": Ten, "firered": FireRed}
    factories.update({f"webrtc-{mode}": (lambda mode=mode: WebRtc(mode)) for mode in range(4)})
    available, missing = {}, []
    for name, factory in factories.items():
        try:
            available[name] = factory()
        except (ImportError, OSError) as error:
            missing.append(f"{name}: {type(error).__name__}")
    return available, missing


def recordings():
    from standard_eval import human_pairs
    for group, path, audio, segments in human_pairs():
        pcm = np.rint(np.clip(audio, -1, 32767 / 32768) * 32768).astype(np.int16)
        yield group, path.stem, pcm, grid_labels(segments, len(pcm))


def groups(group, name):
    """Datasets that a recording counts towards."""
    if group != TEST:
        return [group]
    return [ORIGINAL] if name in MISLABELLED else [TEST, ORIGINAL]


def nonspeech(splits):
    for name, item in json.loads(NONSPEECH.read_text()).items():
        path = ROOT.parent / "nonspeech" / item["split"] / (name + ".wav")
        # Ambient recordings may contain distant voices, so they cannot prove a false alarm.
        if item["split"] in splits and item["kind"] != "ambient":
            with wave.open(str(path)) as audio:
                yield item, np.frombuffer(audio.readframes(item["samples"]), "<i2")


def false_alarms(values, hop, threshold=0.5):
    """Started turns and seconds in speech, with the same 96 ms onset and 320 ms release for every detector."""
    onset, release = round(0.096 * RATE / hop), round(0.32 * RATE / hop)
    states = hysteresis(values, (threshold, threshold - 0.15, onset, release))
    starts = np.count_nonzero(np.diff(states.astype(np.int8), prepend=0) == 1)
    return starts, np.count_nonzero(states) * hop / RATE


def alarm_rates(rows):
    """rows: source group, starts, seconds in speech, seconds of audio. Sources are resampled as a whole."""
    totals = defaultdict(lambda: np.zeros(3))
    for source, *values in rows:
        totals[source] += values
    totals = np.array(list(totals.values()))
    starts, active, seconds = totals.sum(axis=0)
    return dict(hours=seconds / 3600, sources=len(totals), alarms_per_hour=3600 * starts / seconds,
                alarms_per_hour_ci95=interval(totals, lambda r: 3600 * r[:, 0].sum() / r[:, 2].sum()),
                active=active / seconds)


def dev_error(rows, config_index):
    """Mean over datasets of (miss + false alarm rate) / 2, so each dataset counts once."""
    errors = []
    for group in DEV:
        total = rates(np.sum([row[config_index] for g, row in rows if g == group], axis=0))
        errors.append((total["miss"] + total["far"]) / 2)
    return float(np.mean(errors))


def sweep(item):
    group, probabilities, truth, samples = item
    return group, [counts(truth, to_grid(hysteresis(probabilities, config), Silero.hop, samples))
                   for config in configurations()]


def coverage(records, vad):
    """Labelled speech left out of the utterances that the SDK would deliver, per dataset."""
    totals = defaultdict(lambda: np.zeros(3))
    for group, probabilities, truth, samples in records:
        kept = np.zeros(len(probabilities), bool)
        spans = utterances(probabilities.tolist(), vad)
        for first, last, _ in spans:
            kept[first:last] = True
        kept = to_grid(kept, Silero.hop, samples)
        totals[group] += np.count_nonzero(truth & ~kept), np.count_nonzero(truth), len(spans)
    return {group: dict(speech_lost=lost / speech, utterances=int(count))
            for group, (lost, speech, count) in totals.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "comparison.json")
    parser.add_argument("--require", nargs="*", default=[], help="fail when a detector is missing")
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--nonspeech", nargs="*", default=[], metavar="SPLIT",
                        help="splits of reference/nonspeech_manifest.json to score, for example train dev")
    args = parser.parse_args()
    available, missing = detectors()
    unmet = [name for name in args.require if name not in available]
    if unmet:
        raise SystemExit(f"Missing detectors: {unmet}; {missing}")

    scores, records, elapsed, seconds = defaultdict(list), [], defaultdict(float), 0
    for group, name, pcm, truth in recordings():
        seconds += len(pcm) / RATE
        for detector, instance in available.items():
            started = time.perf_counter()
            raw = instance.scores(pcm)
            elapsed[detector] += time.perf_counter() - started
            for dataset in groups(group, name):
                scores[detector, dataset].append((to_grid(raw, instance.hop, len(pcm)), truth))
                if detector == "silero":
                    records.append((dataset, raw, truth, len(pcm)))
        print(group, name, flush=True)

    result = dict(
        manifest_sha256=sha256(MANIFEST), model_sha256=sha256(MODEL), grid_ms=10, seed=SEED,
        replicates=REPLICATES, audio_minutes=seconds / 60, unavailable=missing,
        platform=platform.platform(), machine=platform.machine(), detectors={}, presets={})
    for detector in available:
        entry = dict(real_time_factor=elapsed[detector] / seconds, datasets={})
        for group in (TEST, ORIGINAL, *DEV):
            items = scores[detector, group]
            rows = [counts(truth, value >= 0.5) for value, truth in items]
            entry["datasets"][group] = dict(
                recordings=len(items), **rates(np.sum(rows, axis=0)),
                f1_ci95=interval(rows, lambda r: rates(r.sum(axis=0))["f1"]),
                far_ci95=interval(rows, lambda r: rates(r.sum(axis=0))["far"]),
                auc=None if detector.startswith("webrtc") else
                auc(np.concatenate([v for v, _ in items]), np.concatenate([t for _, t in items])))
        result["detectors"][detector] = entry

    configs = configurations()
    with ProcessPoolExecutor(args.workers) as pool:
        rows = list(pool.map(sweep, records))
    errors = [dev_error(rows, index) for index in range(len(configs))]
    chosen = int(np.argmin(errors))
    baseline = configs.index(DEFAULT)
    for name, index in (("default", baseline), ("precise", chosen)):
        result["presets"][name] = dict(
            config=configs[index], dev_error=errors[index],
            datasets={group: rates(np.sum([row[index] for g, row in rows if g == group], axis=0))
                      for group in (TEST, ORIGINAL, *DEV)})
    # Paired by recording: both presets are evaluated on the same resampled files.
    pairs = [np.stack([row[baseline], row[chosen]]) for group, row in rows if group == TEST]
    result["presets"]["change_on_test"] = {
        key: dict(value=float(difference(np.array(pairs), key)),
                  ci95=interval(pairs, lambda r, key=key: difference(r, key)))
        for key in ("f1", "miss", "far")}
    result["utterances"] = {name: coverage(records, configs[index][:3])
                            for name, index in (("default", baseline), ("precise", chosen))}
    if args.nonspeech:
        alarms = defaultdict(list)
        for item, pcm in nonspeech(args.nonspeech):
            for detector, instance in available.items():
                values = instance.scores(pcm)
                alarms[detector, item["kind"]].append(
                    (item["group"], *false_alarms(values, instance.hop), len(pcm) / RATE))
                if detector == "silero":
                    states = hysteresis(values, configs[chosen])
                    alarms["silero-precise", item["kind"]].append(
                        (item["group"], np.count_nonzero(np.diff(states.astype(np.int8), prepend=0) == 1),
                         np.count_nonzero(states) * instance.hop / RATE, len(pcm) / RATE))
        result["nonspeech"] = dict(splits=args.nonspeech, manifest_sha256=sha256(NONSPEECH), detectors={
            f"{detector}/{kind}": alarm_rates(rows) for (detector, kind), rows in sorted(alarms.items())})
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(args.output)


def difference(pairs, key):
    before, after = pairs.sum(axis=0)
    return rates(after)[key] - rates(before)[key]


if __name__ == "__main__":
    main()
