"""Vietnamese speech under noise and music, following docs/protocol.md.

Development results may be used freely. The test split exists to judge one finished candidate:
run it only after the candidate and its threshold are fixed.
"""
import argparse
import json
import wave
from collections import defaultdict
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np

import compare_vads as compare
from audit_labels import MASK
from fetch_data import sha256
from fetch_human_vad import MANIFEST, ROOT
from standard_eval import read_intervals, read_wav

RATE = compare.RATE
HERE = Path(__file__).resolve().parent
MANIFESTS = {"dev": MANIFEST, "test": HERE / "vi_test_manifest.json"}
CONDITIONS = [("clean", None)] + [(kind, snr) for kind in ("noise", "music") for snr in (10, 5, 0)]
HARD = [(kind, snr) for kind in ("noise", "music") for snr in (5, 0)]
COLLAR = 20  # grid bins of 10 ms ignored on both sides of a label boundary
REFERENCE = "silero"


class Candidate(compare.Silero):
    """A model with the Silero interface, given on the command line."""

    def __init__(self, path):
        import onnxruntime as ort
        options = ort.SessionOptions()
        options.intra_op_num_threads = options.inter_op_num_threads = 1
        self.session = ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])


def distance_to(flags):
    """Bins between each position and the nearest true value."""
    index, far = np.arange(len(flags)), 10 ** 9
    before = np.maximum.accumulate(np.where(flags, index, -far))
    after = np.minimum.accumulate(np.where(flags, index, far)[::-1])[::-1]
    return np.minimum(index - before, after - index)


def scored(truth, ignored):
    """Bins that count: away from label boundaries and outside known labelling errors."""
    inside = np.where(truth, distance_to(~truth), distance_to(truth)) > COLLAR
    for start, stop in ignored:
        inside[int(start * 100):int(np.ceil(stop * 100)) + COLLAR] = False
    return inside


def backgrounds(split):
    files = defaultdict(list)
    for name, item in sorted(json.loads(compare.NONSPEECH.read_text()).items()):
        if item["split"] == split and item["kind"] != "ambient" and item["samples"] >= 2 * RATE:
            files[item["kind"]].append(ROOT.parent / "nonspeech" / split / (name + ".wav"))
    return dict(files)


def background(files, length, rng):
    """Random recordings joined at equal loudness."""
    parts, total = [], 0
    while total < length:
        with wave.open(str(files[rng.integers(len(files))])) as audio:
            pcm = np.frombuffer(audio.readframes(audio.getnframes()), "<i2") / 32768
        level = np.sqrt(np.mean(pcm ** 2))
        if level > 1e-4:
            parts.append(pcm / level)
            total += len(pcm)
    return np.concatenate(parts)[:length]


def mix(speech, truth, noise, snr):
    """Add noise at a ratio measured over labelled speech only, then avoid clipping."""
    active = np.pad(np.repeat(truth, compare.GRID), (0, compare.GRID))[:len(speech)]
    level = np.sqrt(np.mean(speech[active] ** 2))
    mixed = speech + noise * level * 10 ** (-snr / 20)
    return mixed / max(1, np.abs(mixed).max())


def start(candidates):
    global DETECTORS
    DETECTORS, _ = compare.detectors()
    DETECTORS.update({name: Candidate(path) for name, path in candidates.items()})


def evaluate(job):
    row, name, condition, files, ignored = job
    path = ROOT / "viyt" / (name + ".wav")
    audio, _ = read_wav(path.read_bytes())
    truth = compare.grid_labels(
        read_intervals([path.with_suffix(".json")], "viyt", name, len(audio) / RATE), len(audio))
    kind, snr = condition
    if snr is not None:
        rng = np.random.default_rng([compare.SEED, row, CONDITIONS.index(condition)])
        audio = mix(audio, truth, background(files[kind], len(audio), rng), snr)
    pcm = np.rint(np.clip(audio, -1, 32767 / 32768) * 32768).astype(np.int16)
    keep = scored(truth, ignored)
    return name, condition, truth[keep], {
        detector: compare.to_grid(instance.scores(pcm), instance.hop, len(pcm))[keep].astype(np.float32)
        for detector, instance in DETECTORS.items()}


def listen(item):
    """Scores of every detector on one recording without speech."""
    kind, source, path = item
    with wave.open(str(path)) as audio:
        pcm = np.frombuffer(audio.readframes(audio.getnframes()), "<i2")
    return kind, source, len(pcm) / RATE, {name: (instance.scores(pcm), instance.hop)
                                           for name, instance in DETECTORS.items()}


def matched_threshold(rows, detector, target):
    """Lowest threshold whose false alarm rate over all conditions does not exceed the target."""
    values = np.sort(np.concatenate([scores[detector][~truth] for _, _, truth, scores in rows]))[::-1]
    allowed = int(target * len(values))
    return float(np.nextafter(values[allowed], np.float32(2)))


def tally(rows, detector, threshold):
    """Per video and condition: missed bins, speech bins, false alarm bins, non-speech bins."""
    table = {}
    for name, condition, truth, scores in rows:
        hit = scores[detector] >= threshold
        table[name, condition] = np.array([np.count_nonzero(truth & ~hit), np.count_nonzero(truth),
                                           np.count_nonzero(~truth & hit), np.count_nonzero(~truth)])
    return table


def summary(table, names):
    """Pooled rates; hard_miss averages the four conditions at 5 and 0 dB with equal weight."""
    total = {condition: np.sum([table[name, condition] for name in names], axis=0) for condition in CONDITIONS}
    miss = {condition: value[0] / value[1] for condition, value in total.items()}
    pooled = np.sum(list(total.values()), axis=0)
    return dict(hard_miss=float(np.mean([miss[c] for c in HARD])), clean_miss=float(miss["clean", None]),
                false_alarm=float(pooled[2] / pooled[3]))


def label(condition):
    return condition[0] if condition[1] is None else f"{condition[0]}-{condition[1]}db"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--split", choices=("dev", "test"), default="dev")
    parser.add_argument("--candidate", nargs=2, action="append", default=[], metavar=("NAME", "ONNX"))
    parser.add_argument("--thresholds", type=Path, help="development result whose thresholds the test must use")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--workers", type=int, default=4)
    args = parser.parse_args()
    if (args.split == "test") != bool(args.thresholds):
        parser.error("--thresholds is required for the test split and only allowed there")

    candidates = dict(args.candidate)
    entries = [e for e in json.loads(MANIFESTS[args.split].read_text()) if e["dataset"] == "viyt"]
    mask, files = json.loads(MASK.read_text()), backgrounds(args.split)
    jobs = [(e["row"], e["name"], condition, files, mask.get(e["name"], []))
            for condition in CONDITIONS for e in entries]
    compare.detectors()  # download missing baselines once, before the workers start
    with ProcessPoolExecutor(args.workers, initializer=start, initargs=(candidates,)) as pool:
        rows = list(pool.map(evaluate, jobs, chunksize=4))
        sources = json.loads(compare.NONSPEECH.read_text())
        silent = list(pool.map(listen, [(kind, sources[path.stem]["group"], path)
                                        for kind, paths in files.items() for path in paths], chunksize=4))
    detectors = list(rows[0][3])
    names = [e["name"] for e in entries]

    if args.thresholds:
        thresholds = {name: json.loads(args.thresholds.read_text())["detectors"][name]["threshold"]
                      for name in detectors}
    else:
        target = summary(tally(rows, REFERENCE, 0.5), names)["false_alarm"]
        # WebRTC only answers yes or no, so its operating point cannot be moved.
        thresholds = {name: 0.5 if name.startswith("webrtc") or name == REFERENCE
                      else matched_threshold(rows, name, target) for name in detectors}

    tables = {name: tally(rows, name, thresholds[name]) for name in detectors}
    rng = np.random.default_rng(compare.SEED)
    picks = [[names[i] for i in rng.integers(len(names), size=len(names))] for _ in range(compare.REPLICATES)]
    base = [summary(tables[REFERENCE], pick) for pick in picks]
    result = dict(split=args.split, videos=len(names), collar_ms=COLLAR * 10, seed=compare.SEED,
                  sha256={p.name: sha256(p) for p in (MANIFESTS[args.split], MASK, compare.NONSPEECH)}, detectors={})
    for name in detectors:
        resampled = [summary(tables[name], pick) for pick in picks]
        entry = dict(threshold=thresholds[name], **summary(tables[name], names), conditions={}, change_ci95={})
        if name in candidates:
            entry["sha256"] = sha256(Path(candidates[name]))
        for key in ("hard_miss", "clean_miss", "false_alarm"):
            change = [a[key] - b[key] for a, b in zip(resampled, base)]
            entry["change_ci95"][key] = np.percentile(change, [2.5, 97.5]).tolist()
        for condition in CONDITIONS:
            truth = np.concatenate([r[2] for r in rows if r[1] == condition])
            values = np.concatenate([r[3][name] for r in rows if r[1] == condition])
            hit = values >= thresholds[name]
            entry["conditions"][label(condition)] = dict(
                miss=float(np.mean(~hit[truth])), false_alarm=float(np.mean(hit[~truth])),
                auc=None if name.startswith("webrtc") else compare.auc(values, truth))
        # Turns started per hour on recordings without any speech, at the same threshold.
        entry["alarms"] = {kind: compare.alarm_rates([
            (source, *compare.false_alarms(scores[name][0], scores[name][1], thresholds[name]), seconds)
            for k, source, seconds, scores in silent if k == kind]) for kind in files}
        result["detectors"][name] = entry
        print(f"{name:12s} thr {thresholds[name]:.3f} hard miss {entry['hard_miss']:.4f} "
              f"clean miss {entry['clean_miss']:.4f} false alarm {entry['false_alarm']:.4f} alarms/h "
              + " ".join(f"{kind} {value['alarms_per_hour']:.1f}" for kind, value in entry["alarms"].items()), flush=True)
    args.output.write_text(json.dumps(result, indent=1) + "\n", newline="\n")


if __name__ == "__main__":
    main()
