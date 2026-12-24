"""How much does the detector in front of a Vietnamese recognizer change what it writes?

Read sentences with human transcripts (FLEURS vi_vn, CC BY 4.0) are joined with pauses, mixed with noise
or music, cut into utterances by each configuration exactly as the SDK does, and transcribed. Recordings
without speech show how many words the recognizer invents. Tune on --split dev; test confirms once.
"""
import argparse
import json
import re
import tarfile
import unicodedata
import wave
from concurrent.futures import ProcessPoolExecutor

import numpy as np

import compare_vads as compare
import noisy_eval as noisy
from audit_labels import FILES, Recognizer
from fetch_data import ARCHIVES, FLEURS, PUBLIC, download, sha256
from standard_eval import read_wav
from utterances import FRAME, utterances

RATE = compare.RATE
TRANSCRIPTS = {
    "dev": (247001, "c9bc17cede9765b1c75cb7a608f7066cb6bb6f8245cc75d721a5217a5dffb414"),
    "test": (613728, "eb744c2be5f677b49c35527d428a4f647294bd0f67abd790c296e91efaaffb93"),
}
SENTENCES = 3               # per simulated recording
PAUSE = (1.5, 4.0)          # seconds before, between and after sentences
WINDOW = 10 * RATE          # the recognizer reads at most this much at once
SILENT_SECONDS = 30         # taken from each recording without speech
CONDITIONS = ["clean", "noise-5", "noise-0", "music-5", "music-0", "nonspeech"]
PRESETS = {"DEFAULT": (.5, .35, 3), "SENSITIVE": (.25, .15, 3), "PRECISE": (.8, .65, 3)}


def words(text):
    """Lower-case words without punctuation, with one spelling for the placement of tone marks."""
    text = unicodedata.normalize("NFD", text.lower())
    # Move a tone mark from the first to the second vowel of final oa, oe and uy.
    text = re.sub(r"([ou])([\u0300\u0301\u0303\u0309\u0323])([aey])(?!\w)", r"\1\3\2", text)
    return re.findall(r"\w+", unicodedata.normalize("NFC", text))


def errors(reference, hypothesis):
    """Substituted, deleted and inserted words of a minimum edit alignment."""
    row = [(j, 0, 0, j) for j in range(len(hypothesis) + 1)]
    for i, expected in enumerate(reference, 1):
        last, row[0] = row[0], (i, 0, i, 0)
        for j, word in enumerate(hypothesis, 1):
            cost, sub, gone, extra = last
            wrong = expected != word
            choices = [(cost + wrong, sub + wrong, gone, extra)]
            cost, sub, gone, extra = row[j]
            choices.append((cost + 1, sub, gone + 1, extra))
            cost, sub, gone, extra = row[j - 1]
            choices.append((cost + 1, sub, gone, extra + 1))
            last, row[j] = row[j], min(choices, key=lambda choice: choice[0])
    return row[-1][1:]


def recordings(split):
    """Simulated recordings as (audio, speech mask on the 10 ms grid, words). One reader per sentence."""
    folder = PUBLIC / "fleurs"
    folder.mkdir(parents=True, exist_ok=True)
    archive, table = folder / f"{split}.tar.gz", folder / f"{split}.tsv"
    download(f"{FLEURS}/{split}.tar.gz", archive, *ARCHIVES[split])
    download(f"{FLEURS.rsplit('/', 1)[0]}/{split}.tsv", table, *TRANSCRIPTS[split])
    rng, chosen = np.random.default_rng(compare.SEED), {}
    lines = [line.split("\t") for line in table.read_text(encoding="utf-8").splitlines()]
    for i in rng.permutation(len(lines)):
        number, name, _, text = lines[i][:4]
        if not re.search(r"\d", text):  # digits can be read aloud in several ways
            chosen.setdefault(number, (name, words(text)))
    wanted, audio = {name for name, _ in chosen.values()}, {}
    with tarfile.open(archive, "r|gz") as source:
        for member in source:
            name = member.name.rsplit("/", 1)[-1]
            if name in wanted:
                audio[name] = np.asarray(read_wav(source.extractfile(member).read())[0], np.float32)
    items = list(chosen.values())
    for i in range(0, len(items) - SENTENCES + 1, SENTENCES):
        parts, truth, text = [], [], []

        def pause():
            bins = int(rng.uniform(*PAUSE) * 100)
            parts.append(np.zeros(bins * compare.GRID, np.float32))
            truth.append(np.zeros(bins, bool))

        for name, spoken in items[i:i + SENTENCES]:
            pause()
            bins = len(audio[name]) // compare.GRID
            parts.append(audio[name][:bins * compare.GRID])
            truth.append(np.ones(bins, bool))
            text += spoken
        pause()
        yield np.concatenate(parts), np.concatenate(truth), text


def start(arms):
    global RECOGNIZER, MODELS, ARMS
    RECOGNIZER, ARMS = Recognizer(threads=1), arms
    MODELS = {path: noisy.Candidate(path) for path, _ in arms.values() if path}


def transcribe(audio):
    text = ""
    for i in range(0, len(audio), WINDOW):
        piece = audio[i:i + WINDOW]
        if len(piece) >= RATE // 5:
            text += "".join(token for _, token in RECOGNIZER.tokens_with_times(piece)) + " "
    return words(text.replace("\u2581", " "))


def hear(audio):
    """Words and transcribed samples with no detector (fixed windows) and with each configuration."""
    heard = {"none": (transcribe(audio), len(audio))}
    pcm = np.rint(np.clip(audio, -1, 32767 / 32768) * 32768).astype(np.int16)
    scores = {path: model.scores(pcm).tolist() for path, model in MODELS.items()}
    for name, (path, preset) in ARMS.items():
        pieces = [audio[a * FRAME:b * FRAME] for a, b, _ in utterances(scores[path], preset)]
        heard[name] = [w for piece in pieces for w in transcribe(piece)], sum(map(len, pieces))
    return heard


def speech(job):
    index, condition, audio, truth, text, files = job
    if condition != "clean":
        kind, snr = condition.split("-")
        rng = np.random.default_rng([compare.SEED, index, CONDITIONS.index(condition)])
        audio = noisy.mix(audio, truth, noisy.background(files[kind], len(audio), rng), int(snr))
    return len(text), {name: [*errors(text, heard), size] for name, (heard, size) in hear(audio).items()}, len(audio)


def silent(job):
    kind, path = job
    with wave.open(str(path)) as source:
        audio = np.frombuffer(source.readframes(SILENT_SECONDS * RATE), "<i2") / 32768
    return kind, len(audio) / RATE, {name: [len(heard), size / RATE] for name, (heard, size) in hear(audio).items()}


def summarize_speech(rows):
    """Pooled rates, with paired intervals over recordings against the default configuration."""
    count = np.array([row[0] for row in rows])
    wrong = {name: np.array([row[1][name][:3] for row in rows]) for name in rows[0][1]}
    rng = np.random.default_rng(compare.SEED)
    picks = [rng.integers(len(rows), size=len(rows)) for _ in range(compare.REPLICATES)]
    result = {}
    for name, value in wrong.items():
        change = [(value[p].sum() - wrong["DEFAULT"][p].sum()) / count[p].sum() for p in picks]
        sub, gone, extra = (value.sum(0) / count.sum()).tolist()
        result[name] = dict(wer=sub + gone + extra, substituted=sub, deleted=gone, inserted=extra,
                            wer_change_ci95=np.percentile(change, [2.5, 97.5]).tolist(),
                            transcribed=sum(row[1][name][3] for row in rows) / sum(row[2] for row in rows))
    return dict(recordings=len(rows), words=int(count.sum()), minutes=sum(row[2] for row in rows) / RATE / 60,
                configurations=result)


def summarize_silent(rows):
    result = {}
    for kind in sorted({row[0] for row in rows}):
        chosen = [row for row in rows if row[0] == kind]
        seconds = sum(row[1] for row in chosen)
        result[kind] = dict(recordings=len(chosen), minutes=seconds / 60, configurations={
            name: dict(words_per_minute=60 * sum(row[2][name][0] for row in chosen) / seconds,
                       transcribed=sum(row[2][name][1] for row in chosen) / seconds) for name in chosen[0][2]})
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--split", choices=("dev", "test"), default="dev")
    parser.add_argument("--condition", choices=CONDITIONS, nargs="+", default=CONDITIONS)
    parser.add_argument("--candidate", help="also try this model with the default configuration")
    parser.add_argument("--limit", type=int, help="use only the first recordings, for a quick check")
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--output")
    args = parser.parse_args()
    arms = {name: (str(compare.MODEL), preset) for name, preset in PRESETS.items()}
    if args.candidate:
        arms["candidate"] = (args.candidate, PRESETS["DEFAULT"])
    files = noisy.backgrounds(args.split)
    Recognizer()  # download once, before the workers start
    result = dict(split=args.split, seed=compare.SEED, model_sha256=sha256(compare.MODEL), recognizer=FILES, conditions={})
    streams = list(recordings(args.split))[:args.limit] if set(args.condition) - {"nonspeech"} else []
    with ProcessPoolExecutor(args.workers, initializer=start, initargs=(arms,)) as pool:
        for condition in args.condition:
            if condition == "nonspeech":
                jobs = [(kind, path) for kind, paths in files.items() for path in paths[:args.limit]]
                entry = summarize_silent(list(pool.map(silent, jobs, chunksize=2)))
            else:
                entry = summarize_speech(list(pool.map(
                    speech, [(i, condition, *stream, files) for i, stream in enumerate(streams)])))
            result["conditions"][condition] = entry
            print(condition, json.dumps(entry), flush=True)
    if args.output:
        with open(args.output, "w", newline="\n") as output:
            output.write(json.dumps(result, indent=1) + "\n")


if __name__ == "__main__":
    main()
