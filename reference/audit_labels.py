"""Find long unlabelled stretches of the Vietnamese videos in which a speech recognizer hears words.

A gap marked as non-speech that contains fluent words is a labelling error, and scoring it would punish
detectors for being right. The check uses a Vietnamese recognizer and no voice activity detector, so it
cannot favour any detector under test. Its output is a list of intervals that scoring ignores.
"""
import argparse
import hashlib
import json
import urllib.request
from pathlib import Path

import numpy as np

from firered import filter_banks, mel_filters
from standard_eval import read_intervals, read_wav

ROOT = Path(__file__).resolve().parents[1] / "data"
MASK = Path(__file__).with_name("vi_label_mask.json")
# Zipformer transducer. The weights come from zzasdf/viet_iter3_pseudo_label (Apache-2.0).
MODEL = ("https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-vi-int8-2025-04-20/resolve/"
         "b2745a435379992ad3f299635468db0c34918e1e/")
FILES = {
    "encoder-epoch-12-avg-8.int8.onnx": "b3abdef7a660fea7faf5e076b3c7613b0fc98406707103784d018189bb522124",
    "decoder-epoch-12-avg-8.onnx": "d1d27cca84c824a8acf5ce6edf0f2c0880cfe295d2e69b95134de1707e1d9998",
    "joiner-epoch-12-avg-8.int8.onnx": "38ec49e1c18e4feb0cad4de13e25c83a866cf56f4a66f22e8ff579d591a69a46",
    "tokens.txt": "f536d03c2e95ebd2930cf0abec88e823bd17d3c1933da7ae6a82db3b80605e15",
}
RATE = 16000
MIN_GAP = 2.0       # seconds; shorter pauses are ordinary boundary disagreement
MARGIN = 0.5        # seconds next to labelled speech that never count as evidence
MIN_TOKENS = 1.5    # recognized tokens per second; fluent Vietnamese is above three


class Recognizer:
    def __init__(self, threads=4):
        import onnxruntime as ort
        folder = ROOT / "asr"
        folder.mkdir(parents=True, exist_ok=True)
        options = ort.SessionOptions()
        options.intra_op_num_threads, options.log_severity_level = threads, 3
        sessions = []
        for name, digest in FILES.items():
            path = folder / name
            if not path.exists():
                with urllib.request.urlopen(MODEL + name, timeout=120) as response:
                    path.write_bytes(response.read())
            if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
                raise OSError("checksum mismatch: " + name)
            if name.endswith(".onnx"):
                sessions.append(ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"]))
        self.encoder, self.decoder, self.joiner = sessions
        lines = (folder / "tokens.txt").read_text(encoding="utf-8").splitlines()
        self.tokens = [line.rsplit(maxsplit=1)[0] for line in lines]
        self.filters = mel_filters(high=7600)

    def predict(self, history):
        name = self.decoder.get_inputs()[0].name
        return self.decoder.run(None, {name: np.array([history[-2:]], np.int64)})[0].reshape(1, -1)

    def tokens_with_times(self, audio):
        """Greedy search over at most ten seconds. Returns (seconds, token) pairs."""
        # Frames are centred on 10 ms steps, and samples are in the range -1 to 1.
        padded = np.pad(audio, (120, 280), mode="symmetric")
        features = filter_banks(padded, self.filters).astype(np.float32)
        names = [i.name for i in self.encoder.get_inputs()]
        encoded = self.encoder.run(None, {names[0]: features[None], names[1]: np.array([len(features)], np.int64)})[0][0]
        first, second = (i.name for i in self.joiner.get_inputs())
        history, output = [0, 0], []
        state = self.predict(history)
        for step, frame in enumerate(encoded):
            best = int(self.joiner.run(None, {first: frame[None], second: state})[0].argmax())
            if best and self.tokens[best] != "<unk>":
                history.append(best)
                output.append((step * 0.04, self.tokens[best]))
                state = self.predict(history)
        return output


def gaps(segments, duration):
    end = 0.0
    for start, stop in sorted(segments):
        if start - end >= MIN_GAP:
            yield end, start
        end = max(end, stop)
    if duration - end >= MIN_GAP:
        yield end, duration


def heard(recognizer, audio, start, stop):
    """Recognized text strictly inside the gap, decoded with one second of context on both sides."""
    words = []
    low, high = start + MARGIN * (start > 0), stop - MARGIN * (stop < len(audio) / RATE)
    for left in np.arange(start, stop, 8.0):
        right = min(left + 8, stop)
        origin = max(0, left - 1)
        chunk = audio[int(origin * RATE):int((right + 1) * RATE)]
        words += [token for time, token in recognizer.tokens_with_times(chunk)
                  if max(low, left) <= origin + time < min(high, right)]
    return words, high - low


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("manifests", type=Path, nargs="+")
    args = parser.parse_args()
    recognizer = Recognizer()
    mask = json.loads(MASK.read_text(encoding="utf-8")) if MASK.exists() else {}
    for entry in [e for path in args.manifests for e in json.loads(path.read_text(encoding="utf-8"))]:
        if entry["dataset"] != "viyt":
            continue
        path = ROOT / "human_vad" / "viyt" / (entry["name"] + ".wav")
        audio, _ = read_wav(path.read_bytes())
        segments = read_intervals([path.with_suffix(".json")], "viyt", entry["name"], len(audio) / RATE)
        found = []
        for start, stop in gaps(segments, len(audio) / RATE):
            words, seconds = heard(recognizer, audio, start, stop)
            rate = len(words) / seconds
            print(f"{entry['name']} {start:.2f}-{stop:.2f} {rate:.2f} tokens/s",
                  "".join(words).replace("\u2581", " ").strip()[:90], flush=True)
            if rate >= MIN_TOKENS:
                found.append([round(float(start), 3), round(float(stop), 3)])
        mask.pop(entry["name"], None)
        if found:
            mask[entry["name"]] = found
    MASK.write_text(json.dumps(dict(sorted(mask.items())), indent=1) + "\n", encoding="utf-8", newline="\n")
    print(f"{sum(b - a for spans in mask.values() for a, b in spans):.1f} s ignored in {len(mask)} videos")


if __name__ == "__main__":
    main()
