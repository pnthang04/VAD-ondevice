"""Does a small noise filter in front of the Vietnamese recognizer lower the word error rate?

GTCRN (MIT, 0.5 MB) is small enough for a phone. It is tried before the recognizer, before the detector, and
before both, on the FLEURS development recordings of asr_impact.py. Condition fixed before the measurement: at
least 10% fewer word errors in noise, and at most half a point more on clean speech.
"""
import argparse
from concurrent.futures import ProcessPoolExecutor

import numpy as np

import asr_impact as impact
import compare_vads as compare
import noisy_eval as noisy
from fetch_data import PUBLIC, download
from utterances import FRAME, utterances

URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/gtcrn_simple.onnx"
MODEL = PUBLIC / "gtcrn" / "gtcrn_simple.onnx"
SIZE, DIGEST = 535638, "e77603ac0c23dac3227dd2d7135b3a585cbee2679048aecfa886657d3ae1b534"
WINDOW, HOP = 512, 256
SHAPE = np.sqrt(np.hanning(WINDOW + 1)[:WINDOW]).astype(np.float32)
CACHES = {"conv_cache": (2, 1, 16, 16, 33), "tra_cache": (2, 3, 1, 1, 16), "inter_cache": (2, 1, 33, 16)}
PRESET = impact.PRESETS["SENSITIVE"]


def start():
    global FILTER
    import onnxruntime as ort
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    FILTER = ort.InferenceSession(str(MODEL), options)
    impact.start({"SENSITIVE": (str(compare.MODEL), PRESET)})


def enhance(audio):
    """The streaming filter over a whole recording, aligned with its input."""
    padded = np.pad(audio.astype(np.float32), (HOP, WINDOW))
    frames = np.lib.stride_tricks.sliding_window_view(padded, WINDOW)[::HOP]
    spectrum = np.fft.rfft(frames * SHAPE)
    caches, clean = {name: np.zeros(shape, np.float32) for name, shape in CACHES.items()}, np.zeros_like(spectrum)
    for i, row in enumerate(spectrum):
        mixed = np.stack([row.real, row.imag], -1).astype(np.float32)[None, :, None]
        output, *state = FILTER.run(None, {"mix": mixed, **caches})
        caches, clean[i] = dict(zip(CACHES, state)), output[0, :, 0, 0] + 1j * output[0, :, 0, 1]
    result = np.zeros(len(padded), np.float32)
    for i, piece in enumerate(np.fft.irfft(clean, WINDOW) * SHAPE):
        result[i * HOP:i * HOP + WINDOW] += piece
    return result[HOP:HOP + len(audio)]


def sentences(audio):
    pcm = np.rint(np.clip(audio, -1, 32767 / 32768) * 32768).astype(np.int16)
    return [(a * FRAME, b * FRAME) for a, b, _ in utterances(impact.MODELS[str(compare.MODEL)].scores(pcm).tolist(), PRESET)]


def measure(job):
    index, condition, audio, truth, text, files = job
    if condition != "clean":
        kind, snr = condition.split("-")
        rng = np.random.default_rng([compare.SEED, index, impact.CONDITIONS.index(condition)])
        audio = noisy.mix(audio, truth, noisy.background(files[kind], len(audio), rng), int(snr))
    audio = np.asarray(audio, np.float32)
    clean = enhance(audio)
    found, found_clean = sentences(audio), sentences(clean)
    ways = {"no filter": (found, audio), "recognizer": (found, clean), "recognizer, half": (found, (audio + clean) / 2),
            "detector": (found_clean, audio), "both": (found_clean, clean)}
    return len(text), {name: sum(impact.errors(text, [w for a, b in cuts for w in impact.transcribe(sound[a:b])]))
                       for name, (cuts, sound) in ways.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    conditions = [name for name in impact.CONDITIONS if name != "nonspeech"]
    parser.add_argument("--condition", choices=conditions, nargs="+", default=conditions)
    parser.add_argument("--limit", type=int, help="use only the first recordings, for a quick check")
    parser.add_argument("--workers", type=int, default=5)
    args = parser.parse_args()
    MODEL.parent.mkdir(parents=True, exist_ok=True)
    download(URL, MODEL, SIZE, DIGEST)
    files, streams = noisy.backgrounds("dev"), list(impact.recordings("dev"))[:args.limit]
    with ProcessPoolExecutor(args.workers, initializer=start) as pool:
        for condition in args.condition:
            rows = list(pool.map(measure, [(i, condition, *stream, files) for i, stream in enumerate(streams)]))
            count = np.array([row[0] for row in rows])
            wrong = {name: np.array([row[1][name] for row in rows]) for name in rows[0][1]}
            rng = np.random.default_rng(compare.SEED)
            picks = [rng.integers(len(rows), size=len(rows)) for _ in range(compare.REPLICATES)]
            for name, value in wrong.items():
                change = np.percentile([(value - wrong["no filter"])[p].sum() / count[p].sum() for p in picks], [2.5, 97.5])
                print(f"{condition:8} {name:17} WER {value.sum() / count.sum():6.1%}  "
                      f"change {100 * change[0]:+.1f}..{100 * change[1]:+.1f} points", flush=True)


if __name__ == "__main__":
    main()
