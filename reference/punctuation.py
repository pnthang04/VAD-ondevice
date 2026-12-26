"""Restore commas, full stops, question marks and capitals in Vietnamese recognizer output.

A small transformer reads lower-case syllables and labels each one with the mark after it and its case.
Training text is the Vietnamese part of FineWeb-2 (ODC-By 1.0); its test split is only used for the test.
Run on a GPU machine:  prepare -> train -> export.  Then, anywhere with ONNX Runtime:  evaluate.
Acceptance conditions were fixed before training, see docs/protocol.md.
"""
import argparse
import json
import re
import tarfile
import time
import unicodedata
import urllib.request
import zlib
from collections import Counter
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np

CORPUS = "https://huggingface.co/datasets/HuggingFaceFW/fineweb-2/resolve/main/data/vie_Latn"
FLORES = "https://dl.fbaipublicfiles.com/nllb/flores200_dataset.tar.gz"
MARKS, CASES = ["", ",", ".", "?"], ["lower", "cap", "upper"]
IGNORED = 4                 # a mark that is not predicted, such as a colon: the position is not scored
MARK_OF = {",": 1, ";": IGNORED, ":": IGNORED, ".": 2, "!": 2, "…": 2, "?": 3, "-": IGNORED, "–": IGNORED}
KNOWN, BUCKETS = 16000, 1024    # frequent syllables, and shared slots for everything else
LENGTH = 128
EDGE_ID = 0                 # stands before the first and after the last word of a text
SEED = 20261227

DIGITS = "không một hai ba bốn năm sáu bảy tám chín".split()
TONE = re.compile(r"([ou])([\u0300\u0301\u0303\u0309\u0323])([aey])(?!\w)")
EDGE = re.compile(r"^[^\w]+|[^\w]+$")


def key(word):
    """Lower case with one spelling for the tone mark of final oa, oe and uy."""
    text = TONE.sub(r"\1\3\2", unicodedata.normalize("NFD", word.lower()))
    return unicodedata.normalize("NFC", text)


def spell(number):
    """A whole number below a billion as it is read aloud."""
    def below_thousand(n, full):
        hundreds, tens, ones = n // 100, n // 10 % 10, n % 10
        words = [DIGITS[hundreds], "trăm"] if hundreds or full else []
        if tens == 0:
            if ones:
                words += (["linh"] if words else []) + [DIGITS[ones]]
        else:
            words += ["mười"] if tens == 1 else [DIGITS[tens], "mươi"]
            if ones:
                words.append("lăm" if ones == 5 else "mốt" if ones == 1 and tens > 1 else DIGITS[ones])
        return words

    if number == 0:
        return ["không"]
    result = []
    for size, name in ((10**6, "triệu"), (10**3, "nghìn"), (1, "")):
        part, number = number // size, number % size
        if part:
            result += below_thousand(part, bool(result)) + ([name] if name else [])
    return result


def tokens(paragraph):
    """(word, mark, case) as the recognizer would hear it, or None when the text is not usable."""
    result = []
    for raw in paragraph.split():
        core = EDGE.sub("", raw)
        tail = raw[raw.rfind(core) + len(core):] if core else raw
        mark = next((MARK_OF[c] for c in tail if c in MARK_OF), 0)
        if not core:
            if mark and result:
                result[-1][1] = mark
            continue
        if core[0].isdigit():
            digits = core.replace(".", "")
            if not (digits.isdigit() and len(digits) <= 9 and digits.isascii()):
                return None
            words, case = spell(int(digits)), 0
        elif core.replace("-", "").isalpha():
            words = core.split("-")
            case = 0 if core.islower() else 2 if core.isupper() and len(core) > 1 else 1
        else:
            return None
        result += [[word, 0, case] for word in words if word]
        result[-1][1] = mark
    return result


def usable(paragraph):
    """Running prose: complete sentences, not titles, lists or shouting."""
    if not 60 <= len(paragraph) <= 4000 or paragraph.rstrip("\"”') ")[-1:] not in ".?!…":
        return None
    words = tokens(paragraph)
    if not words or len(words) < 12:
        return None
    marks = sum(mark in (1, 2, 3) for _, mark, _ in words)
    capitals = sum(case > 0 for *_, case in words)
    return words if len(words) / 40 <= marks <= len(words) / 4 and capitals <= .4 * len(words) else None


def paragraphs(path, group):
    import pyarrow.parquet as pq
    for text in pq.ParquetFile(path).read_row_group(group, columns=["text"]).column("text").to_pylist():
        for line in unicodedata.normalize("NFC", text).split("\n"):
            words = usable(line.strip())
            if words:
                yield words


def count(job):
    counter = Counter()
    for words in paragraphs(*job):
        counter.update(key(word) for word, *_ in words)
    return counter


def bucket(word):
    return 1 + KNOWN + zlib.crc32(word.encode("utf-8")) % BUCKETS


def encode(job):
    path, group, vocabulary = job
    ids, labels = [EDGE_ID], [IGNORED * 3]
    for words in paragraphs(path, group):
        for word, mark, case in words:
            k = key(word)
            ids.append(vocabulary.get(k) or bucket(k))
            labels.append(mark * 3 + case)
        ids.append(EDGE_ID)
        labels.append(IGNORED * 3)
    return np.array(ids, np.uint16), np.array(labels, np.uint8)


def prepare(folder, words, first=0):
    """Downloads one shard and stores syllable numbers and labels as flat arrays, from row group [first] on.

    An existing vocabulary is kept, so that training can continue on another part of the shard.
    """
    import pyarrow.parquet as pq
    folder.mkdir(parents=True, exist_ok=True)
    shard = folder / "train.parquet"
    if not shard.exists():
        urllib.request.urlretrieve(f"{CORPUS}/train/000_00000.parquet", folder / "part")
        (folder / "part").rename(shard)
    groups = pq.ParquetFile(shard).num_row_groups
    with ProcessPoolExecutor() as pool:
        table = folder / "vocabulary.txt"
        if not table.exists():
            frequent = Counter()
            for counter in pool.map(count, [(shard, g) for g in np.linspace(0, groups - 1, 24).astype(int)]):
                frequent.update(counter)
            listed = [word for word, _ in frequent.most_common(KNOWN)]
            table.write_text("\n".join(listed) + "\n", encoding="utf-8", newline="\n")
        listed = table.read_text(encoding="utf-8").split("\n")[:KNOWN]
        vocabulary = {word: i + 1 for i, word in enumerate(listed)}
        ids, labels, total, started = [], [], 0, time.time()
        for a, b in pool.map(encode, [(shard, g, vocabulary) for g in range(first, groups)], chunksize=1):
            ids.append(a)
            labels.append(b)
            total += len(a)
            if len(ids) % 50 == 0:
                print(f"{len(ids)}/{groups} groups, {total / 1e6:.0f}M words, {time.time() - started:.0f} s", flush=True)
            if total >= words:
                pool.shutdown(wait=False, cancel_futures=True)
                break
    np.save(folder / "ids.npy", np.concatenate(ids))
    np.save(folder / "labels.npy", np.concatenate(labels))
    print(f"stored {total / 1e6:.0f}M words", flush=True)


def network(width=256, layers=6, heads=4):
    import torch
    from torch import nn

    class Block(nn.Module):
        def __init__(self):
            super().__init__()
            self.first, self.second = nn.LayerNorm(width), nn.LayerNorm(width)
            self.query, self.output = nn.Linear(width, 3 * width), nn.Linear(width, width)
            self.wide, self.narrow = nn.Linear(width, 4 * width), nn.Linear(4 * width, width)
            self.drop = nn.Dropout(.1)

        def forward(self, x, real):
            batch, length, _ = x.shape
            q, k, v = self.query(self.first(x)).view(batch, length, 3, heads, width // heads).permute(2, 0, 3, 1, 4)
            if torch.onnx.is_in_onnx_export():
                attended = torch.softmax(q @ k.transpose(-1, -2) / (width // heads) ** .5, -1) @ v
            else:
                attended = nn.functional.scaled_dot_product_attention(q, k, v, attn_mask=real)
            x = x + self.drop(self.output(attended.transpose(1, 2).reshape(batch, length, width)))
            return x + self.drop(self.narrow(nn.functional.gelu(self.wide(self.second(x)))))

    class Punctuator(nn.Module):
        def __init__(self):
            super().__init__()
            self.words, self.places = nn.Embedding(1 + KNOWN + BUCKETS, width), nn.Embedding(LENGTH, width)
            self.blocks, self.norm = nn.ModuleList(Block() for _ in range(layers)), nn.LayerNorm(width)
            self.mark, self.case = nn.Linear(width, len(MARKS)), nn.Linear(width, len(CASES))
            nn.init.normal_(self.words.weight, std=.02)
            nn.init.normal_(self.places.weight, std=.02)

        def forward(self, ids, real=None):
            x = self.words(ids) + self.places(torch.arange(ids.shape[1], device=ids.device))
            for block in self.blocks:
                x = block(x, real)
            x = self.norm(x)
            return self.mark(x), self.case(x)

    return Punctuator()


def scores(truth, guess, classes):
    """Micro F1 over the classes other than 0. A wrong class is both a miss and a false alarm."""
    hit = sum(int(((truth == c) & (guess == c)).sum()) for c in range(1, classes))
    given, wanted = int((guess > 0).sum()), int((truth > 0).sum())
    return 2 * hit / max(given + wanted, 1)


def train(folder, minutes, batch=384, peak=1.5e-3, start=None, pause=2):
    """Trains for a fixed time, from the weights in [start] if given.

    The state is saved every [pause] minutes, and a second call continues from it.
    """
    import torch
    device = "cuda" if torch.cuda.is_available() else "cpu"
    half = lambda: torch.autocast("cuda", torch.float16, enabled=device == "cuda")
    checked = 8000 if device == "cuda" else 1000
    torch.manual_seed(SEED)
    ids, labels = np.load(folder / "ids.npy", mmap_mode="r"), np.load(folder / "labels.npy", mmap_mode="r")
    held = 2_000_000    # the end of the shard selects nothing but shows progress
    model = network().to(device)
    print(f"{sum(p.numel() for p in model.parameters()) / 1e6:.1f}M parameters, {len(ids) / 1e6:.0f}M words", flush=True)
    decay = [p for p in model.parameters() if p.ndim > 1]
    optimizer = torch.optim.AdamW([{"params": decay, "weight_decay": .01},
                                   {"params": [p for p in model.parameters() if p.ndim < 2], "weight_decay": 0}],
                                  lr=peak, betas=(.9, .98), fused=True)
    scaler = torch.amp.GradScaler(enabled=device == "cuda")
    loss_of = torch.nn.functional.cross_entropy

    def windows(starts):
        rows = starts[:, None] + np.arange(LENGTH)
        x = torch.from_numpy(ids[rows].astype(np.int64)).to(device, non_blocking=True)
        y = torch.from_numpy(labels[rows].astype(np.int64)).to(device, non_blocking=True)
        # Half of the windows begin with a text and show nothing of the next one, as in use.
        closed = (x == EDGE_ID).cumsum(1) - (x == EDGE_ID).long()
        real = (closed < 2) | (x[:, :1] != EDGE_ID)
        x = torch.where(real, x, EDGE_ID)
        mark = torch.where(real & (x != EDGE_ID), y // 3, IGNORED)
        case = torch.where(real & (x != EDGE_ID), y % 3, -100)
        return x, mark, case, real[:, None, None]

    edges = np.flatnonzero(ids[:-LENGTH] == EDGE_ID)
    seen_edges, held_edges = edges[edges < len(ids) - held - LENGTH], edges[edges >= len(ids) - held]

    def check():
        model.eval()
        found = []
        with torch.no_grad(), half():
            for begin in np.array_split(held_edges[:checked], 20):
                x, mark, case, real = windows(begin)
                a, b = model(x, real)
                found.append(torch.stack([mark, a.argmax(-1), case, b.argmax(-1)]).flatten(1).cpu().numpy())
        model.train()
        mark, mark_guess, case, case_guess = np.concatenate(found, 1)
        seen = mark != IGNORED
        return scores(mark[seen], mark_guess[seen], 4), scores(case[case >= 0], case_guess[case >= 0], 3)

    state, step, earlier = folder / "state.pt", 0, 0
    if start and not state.exists():
        model.load_state_dict(torch.load(start, map_location=device))
    if state.exists():
        saved = torch.load(state, map_location=device)
        model.load_state_dict(saved["model"])
        optimizer.load_state_dict(saved["optimizer"])
        scaler.load_state_dict(saved["scaler"])
        step, earlier = saved["step"], saved["seconds"]
        print(f"continuing after step {step}, {earlier / 60:.0f} min", flush=True)
    rng = np.random.default_rng([SEED, step])
    started, last = time.time() - earlier, 0
    while (spent := (time.time() - started) / 60 / minutes) < 1:
        rate = float(peak * min(1, (step + 1) / 1000) * max(.02, .5 * (1 + np.cos(np.pi * spent))))
        for group in optimizer.param_groups:
            group["lr"] = rate
        begin = rng.integers(0, len(ids) - held - LENGTH, batch)
        begin[::2] = rng.choice(seen_edges, len(begin[::2]))
        x, mark, case, real = windows(begin)
        # The recognizer mishears some words, so the labels must not depend on every one of them.
        noise = (torch.rand(x.shape, device=device) < .03) & (x != EDGE_ID)
        x = torch.where(noise, torch.randint(1, 1 + KNOWN + BUCKETS, x.shape, device=device), x)
        with half():
            a, b = model(x, real)
            loss = loss_of(a.flatten(0, 1), mark.flatten(), ignore_index=IGNORED) + loss_of(b.flatten(0, 1), case.flatten())
        scaler.scale(loss).backward()
        scaler.unscale_(optimizer)
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1)
        scaler.step(optimizer)
        scaler.update()
        optimizer.zero_grad(set_to_none=True)
        step += 1
        if time.time() - last > 60 * pause:
            last = time.time()
            print(f"{spent * minutes:.0f} min step {step} loss {loss.item():.4f} dev mark/case F1 %.4f %.4f" % check(), flush=True)
            torch.save({"model": model.state_dict(), "optimizer": optimizer.state_dict(), "scaler": scaler.state_dict(),
                        "step": step, "seconds": time.time() - started}, folder / "part.pt")
            (folder / "part.pt").replace(state)
    torch.save(model.state_dict(), folder / "model.pt")
    print("done step %d dev mark/case F1 %.4f %.4f" % (step, *check()), flush=True)


def export(folder):
    import torch
    from onnxruntime.quantization import QuantType, quantize_dynamic
    model = network()
    model.load_state_dict(torch.load(folder / "model.pt", map_location="cpu"))
    model.eval()
    sample = torch.randint(1, KNOWN, (1, 40))
    torch.onnx.export(model, (sample,), str(folder / "float.onnx"), input_names=["ids"], output_names=["mark", "case"],
                      dynamic_axes={name: {1: "words"} for name in ("ids", "mark", "case")}, opset_version=17, dynamo=False)
    quantize_dynamic(folder / "float.onnx", folder / "punctuation.onnx", weight_type=QuantType.QInt8,
                     op_types_to_quantize=["MatMul", "Gather"], per_channel=True)
    for name in ("float.onnx", "punctuation.onnx"):
        print(name, f"{(folder / name).stat().st_size / 1e6:.1f} MB")


class Punctuator:
    def __init__(self, folder, name="punctuation.onnx", threads=1):
        import onnxruntime as ort
        options = ort.SessionOptions()
        options.intra_op_num_threads = threads
        self.session = ort.InferenceSession(str(Path(folder) / name), options, providers=["CPUExecutionProvider"])
        listed = (Path(folder) / "vocabulary.txt").read_text(encoding="utf-8").split("\n")[:KNOWN]
        self.vocabulary = {word: i + 1 for i, word in enumerate(listed)}

    def __call__(self, words, overlap=32):
        """The mark and the case of every word. Long texts are read in overlapping windows."""
        ids = [EDGE_ID, *(self.vocabulary.get(k) or bucket(k) for k in map(key, words)), EDGE_ID]
        marks, cases = np.zeros(len(ids), int), np.zeros(len(ids), int)
        begin = 0
        while begin < len(ids):
            end = min(begin + LENGTH, len(ids))
            a, b = self.session.run(None, {"ids": np.array([ids[begin:end]], np.int64)})
            skip = overlap // 2 if begin else 0
            marks[begin + skip:end], cases[begin + skip:end] = a[0].argmax(-1)[skip:], b[0].argmax(-1)[skip:]
            if end == len(ids):
                break
            begin = end - overlap
        return marks[1:-1], cases[1:-1]


def test_texts(folder, limit=1500):
    """Held-out paragraphs as lists of (word, mark, case): web text, and translated news and travel articles.

    This is the test data of the second round. The first round used the 1,500 paragraphs before these and devtest.
    """
    import pyarrow.parquet as pq
    web = folder / "test.parquet"
    if not web.exists():
        urllib.request.urlretrieve(f"{CORPUS}/test/000_00000.parquet", web)
    archive = folder / "flores.tar.gz"
    if not archive.exists():
        urllib.request.urlretrieve(FLORES, archive)
    rng, found = np.random.default_rng(SEED), []
    for group in range(pq.ParquetFile(web).num_row_groups):
        found += [words for words in paragraphs(web, group) if len(words) <= LENGTH]
    chosen = [found[i] for i in rng.permutation(len(found))[limit:2 * limit]]
    with tarfile.open(archive) as source:
        members = {m.name.rsplit("/", 1)[-1]: m for m in source.getmembers()}
        read = lambda name: source.extractfile(members[name]).read().decode("utf-8").splitlines()
        sentences, meta = read("vie_Latn.dev"), read("metadata_dev.tsv")[1:]
    articles = {}
    for sentence, row in zip(sentences, meta):
        words = tokens(unicodedata.normalize("NFC", sentence))
        if words:
            articles.setdefault(row.split("\t")[0], []).extend(words)
    return {"web": chosen, "flores": list(articles.values())}


def evaluate(folder, reference=None):
    systems = {"small": Punctuator(folder)}
    if reference:
        systems["reference"] = LargeModel(reference)
    result = {}
    for name, texts in test_texts(folder).items():
        for system, model in systems.items():
            started, found = time.time(), []
            for words in texts:
                marks, cases = model([word for word, *_ in words])
                found.append(np.array([[m for _, m, _ in words], marks, [c for *_, c in words], cases]))
            mark, mark_guess, case, case_guess = np.concatenate(found, 1)
            seen = mark != IGNORED
            result[f"{name}/{system}"] = dict(
                texts=len(texts), words=len(mark), mark_f1=scores(mark[seen], mark_guess[seen], 4),
                case_f1=scores(case, case_guess, 3), seconds=round(time.time() - started, 1),
                **{f"{label}_f1": scores((mark[seen] == c).astype(int), (mark_guess[seen] == c).astype(int), 2)
                   for c, label in ((1, "comma"), (2, "stop"), (3, "question"))})
            print(name, system, json.dumps(result[f"{name}/{system}"]), flush=True)
    return result


class LargeModel:
    """The 140M-parameter multilingual model that sets the bar, reduced to the same marks."""
    def __init__(self, name):
        import torch
        from transformers import AutoModelForTokenClassification, AutoTokenizer
        self.torch, self.tokenizer = torch, AutoTokenizer.from_pretrained(name)
        self.device = "cuda" if torch.cuda.is_available() else "cpu"
        self.model = AutoModelForTokenClassification.from_pretrained(name).eval().to(self.device)

    def __call__(self, words):
        marks, cases = np.zeros(len(words), int), np.zeros(len(words), int)
        for begin in range(0, len(words), 200):
            part = [word.lower() for word in words[max(0, begin - 40):begin + 240]]
            ends = np.cumsum([len(word) + 1 for word in part]) - 1
            batch = self.tokenizer(" ".join(part), return_offsets_mapping=True, return_tensors="pt")
            offsets = batch.pop("offset_mapping")[0].tolist()
            with self.torch.no_grad():
                labels = self.model(**batch.to(self.device)).logits[0].argmax(-1).tolist()
            at = {end: self.model.config.id2label[label] for (start, end), label in zip(offsets, labels) if end > start}
            for i, end in enumerate(ends):
                place = max(0, begin - 40) + i
                if begin <= place < min(begin + 200, len(words)):
                    mark, case = at.get(int(end), "0|lower").split("|")
                    marks[place] = {",": 1, ".": 2, "?": 3}.get(mark, 0)
                    cases[place] = {"lower": 0, "Cap": 1, "UPPER": 2}[case]
        return marks, cases


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("step", choices=("prepare", "train", "export", "evaluate"))
    parser.add_argument("--folder", type=Path, default=Path("data/punctuation"))
    parser.add_argument("--words", type=float, default=500e6, help="training words to prepare")
    parser.add_argument("--first", type=int, default=0, help="first row group to prepare")
    parser.add_argument("--minutes", type=float, default=75, help="training time")
    parser.add_argument("--peak", type=float, default=1.5e-3, help="highest learning rate")
    parser.add_argument("--batch", type=int, default=384)
    parser.add_argument("--pause", type=float, default=2, help="minutes between checks")
    parser.add_argument("--start", type=Path, help="weights to begin the training with")
    parser.add_argument("--reference", help="also score this Hugging Face model")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if args.step == "prepare":
        prepare(args.folder, args.words, args.first)
    elif args.step == "train":
        train(args.folder, args.minutes, args.batch, args.peak, args.start, args.pause)
    elif args.step == "export":
        export(args.folder)
    else:
        result = evaluate(args.folder, args.reference)
        if args.output:
            args.output.write_text(json.dumps(result, indent=1) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
