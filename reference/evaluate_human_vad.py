"""Score fixed streaming VAD configurations on human-checked time intervals."""
import argparse
import json
import math
from collections import defaultdict
from pathlib import Path
from xml.etree import ElementTree

import numpy as np
import onnxruntime as ort

from build_eval_set import read_wav
from evaluate import frame_labels, predict_frames
from fetch_data import sha256
from fetch_human_vad import MANIFEST, ROOT
from phone_eval import EvaluationModel
from vad_reference import FRAME_SIZE, SAMPLE_RATE

CONFIGS = ((0.50, 0.35, 10), (0.25, 0.15, 15))
COLLARS = (0.0, 0.25)


def merge_segments(segments, duration, end_tolerance=0.001):
    """Validate, then union all speakers' intervals on the audio time axis."""
    merged = []
    for start, end in sorted(segments):
        if not (math.isfinite(start) and math.isfinite(end)
                and 0 <= start < end <= duration + end_tolerance and start < duration):
            raise ValueError(f"Invalid speech interval {start}, {end} for {duration}s")
        end = min(end, duration)
        if merged and start <= merged[-1][1]:
            merged[-1] = (merged[-1][0], max(end, merged[-1][1]))
        else:
            merged.append((start, end))
    return merged


def read_intervals(paths, dataset, name, duration):
    segments = []
    for path in paths:
        if dataset in ("viyt", "indic"):
            data = json.loads(path.read_text(encoding="utf-8"))
            if dataset == "viyt":
                starts, ends = data["timestamps_start"], data["timestamps_end"]
                if len(starts) != len(ends) or len(starts) != len(data["speaker"]):
                    raise ValueError("Mismatched speaker/start/end arrays")
                segments.extend(zip(starts, ends))
            else:
                segments.extend(data["segments"])
        elif dataset == "vox":
            for line in path.read_text(encoding="utf-8").splitlines():
                if not line.strip():
                    continue
                fields = line.split()
                if len(fields) != 10 or fields[:3] != ["SPEAKER", name, "1"]:
                    raise ValueError(f"Invalid RTTM row: {line}")
                start, length = map(float, fields[3:5])
                segments.append((start, start + length))
        elif dataset == "ami":
            for segment in ElementTree.parse(path).getroot().findall("segment"):
                segments.append((float(segment.attrib["transcriber_start"]),
                                 float(segment.attrib["transcriber_end"])))
        else:
            raise ValueError(f"Unrecognized dataset: {dataset}")
    return merge_segments(segments, duration, 0.1 if dataset == "vox" else 0.001)


def collar_mask(segments, sample_count, collar):
    """Exclude reference union boundaries within +/- collar seconds."""
    starts = np.arange(0, sample_count, FRAME_SIZE)
    mids = (starts + np.minimum(starts + FRAME_SIZE, sample_count)) / (2 * SAMPLE_RATE)
    keep = np.ones(len(mids), dtype=bool)
    if collar:
        duration = sample_count / SAMPLE_RATE
        for segment in segments:
            for boundary in segment:
                if 0 < boundary < duration:
                    first = np.searchsorted(mids, boundary - collar, side="left")
                    last = np.searchsorted(mids, boundary + collar, side="right")
                    keep[first:last] = False
    return keep


def check_file(path, expected):
    if path.stat().st_size != expected["size"] or sha256(path) != expected["sha256"]:
        raise ValueError(f"Size or SHA-256 mismatch: {path}")


def score_record(model, root, entry):
    dataset, name = entry["dataset"], entry["name"]
    folder = root / dataset
    wav = folder / f"{name}.wav"
    check_file(wav, entry["audio"])
    paths = ([folder / f"{name}.json"] if "row" in entry else
             [folder / f"{name}.{i}{Path(label).suffix}"
              for i, label in enumerate(entry["label_paths"])])
    for path, info in zip(paths, entry["labels"], strict=True):
        check_file(path, info)
    audio, rate = read_wav(wav.read_bytes())
    if rate != SAMPLE_RATE:
        raise ValueError(f"Expected native 16 kHz: {wav}")
    segments = read_intervals(paths, dataset, name, len(audio) / rate)
    truth = frame_labels(segments, len(audio))
    # Model accepts normalized float32, including original PCM16 / 32768.
    clipped = int(np.count_nonzero(np.abs(audio) > 1))
    padded = np.pad(np.clip(audio, -1, 1).astype(np.float32),
                    (0, -len(audio) % FRAME_SIZE))
    model.reset()
    probs = [model.process_frame(frame) for frame in padded.reshape(-1, FRAME_SIZE)]
    results = []
    for collar in COLLARS:
        mask = collar_mask(segments, len(audio), collar)
        for start, end, silence in CONFIGS:
            pred = predict_frames(probs, start, end, silence)
            results.append(dict(collar=collar, config=[start, end, silence * 32],
                                tp=int(np.count_nonzero(truth & pred & mask)),
                                fp=int(np.count_nonzero(~truth & pred & mask)),
                                fn=int(np.count_nonzero(truth & ~pred & mask)),
                                tn=int(np.count_nonzero(~truth & ~pred & mask)),
                                excluded=int(np.count_nonzero(~mask))))
    return dict(dataset=dataset, name=name, samples=len(audio), frames=len(truth),
                clipped_samples=clipped, scores=results)


def aggregate(records):
    groups = defaultdict(list)
    for record in records:
        groups[record["dataset"]].append(record)
    summary = {}
    for dataset, items in groups.items():
        scores = []
        for index, sample in enumerate(items[0]["scores"]):
            counts = {key: sum(rec["scores"][index][key] for rec in items)
                      for key in ("tp", "fp", "fn", "tn", "excluded")}
            tp, fp, fn, tn = (counts[k] for k in ("tp", "fp", "fn", "tn"))
            def divide(a, b):
                return a / b if b else None
            scores.append(dict(collar=sample["collar"], config=sample["config"],
                               **counts, f1=divide(2*tp, 2*tp+fp+fn),
                               miss_rate=divide(fn, tp+fn), false_alarm_rate=divide(fp, fp+tn)))
        summary[dataset] = dict(files=len(items),
                                seconds=sum(r["samples"] for r in items)/SAMPLE_RATE,
                                frames=sum(r["frames"] for r in items), scores=scores)
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    args = parser.parse_args()
    entries = json.loads(MANIFEST.read_text(encoding="utf-8"))
    model = EvaluationModel()
    records = []
    for entry in entries:
        record = score_record(model, args.root, entry)
        records.append(record)
        print(f'{record["dataset"]}/{record["name"]}: {record["samples"]/SAMPLE_RATE:.2f}s',
              flush=True)
    result = dict(model_sha256=sha256(ROOT.parents[1] / "models" / "silero_vad.onnx"),
                  onnxruntime=ort.__version__, numpy=np.__version__, records=records,
                  summary=aggregate(records))
    (args.root / "results.json").write_text(json.dumps(result, indent=2)+"\n", encoding="utf-8")
    print(json.dumps(result["summary"], indent=2))


if __name__ == "__main__":
    main()
