"""Teach the packaged Silero model to keep its clean-speech decisions under noise and music.

The original model listens to clean speech and provides the targets. A copy listens to the same speech
mixed with noise or music and learns to give the same answers, so no manual labels are needed. Only the
trained weights are written back into the original ONNX graph, which keeps its size, speed and interface.
Blending the trained weights with the original ones keeps the clean-speech behaviour that fine-tuning
partly forgets. Development and test recordings of docs/protocol.md are never read here. Requires PyTorch.
"""
import argparse
import json
import tarfile
import threading
import time
import wave
from pathlib import Path
from queue import Queue

import numpy as np
import onnx
import torch
from onnx import numpy_helper
from torch import nn

from compare_vads import MODEL, NONSPEECH, RATE
from fetch_data import download
from standard_eval import read_wav

ROOT = Path(__file__).resolve().parents[1] / "data"
FLEURS = ("https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/"
          "data/vi_vn/audio/train.tar.gz")
FLEURS_SIZE, FLEURS_SHA256 = 1607278457, "016a568afc1909cfaf9efb1a2fc2f1d3311e646d9b52d05dc2e84ac0c17c34ce"
FRAME, CONTEXT = 512, 64
SECONDS = 16
SAMPLES = SECONDS * RATE // FRAME * FRAME


class Vad(nn.Module):
    """The 16 kHz Silero network, with frames as a batch dimension in the encoder."""

    def __init__(self, weights):
        super().__init__()
        self.register_buffer("basis", weights["stft.forward_basis_buffer"])
        self.convolutions = nn.ModuleList()
        for index, stride in enumerate((1, 2, 2, 1)):
            weight = weights[f"encoder.{index}.reparam_conv.weight"]
            layer = nn.Conv1d(weight.shape[1], weight.shape[0], 3, stride=stride, padding=1)
            layer.weight.data = weight
            layer.bias.data = weights[f"encoder.{index}.reparam_conv.bias"]
            self.convolutions.append(layer)
        self.rnn = nn.LSTM(128, 128, batch_first=True)
        for name in ("weight_ih", "weight_hh", "bias_ih", "bias_hh"):
            getattr(self.rnn, name + "_l0").data = weights["decoder.rnn." + name]
        self.output = nn.Conv1d(128, 1, 1)
        self.output.weight.data = weights["decoder.decoder.2.weight"]
        self.output.bias.data = weights["decoder.decoder.2.bias"]

    def forward(self, audio):
        """audio: batch x samples, a multiple of 512. Returns one logit per frame."""
        batch = len(audio)
        windows = nn.functional.pad(audio, (CONTEXT, 0)).unfold(1, FRAME + CONTEXT, FRAME)
        x = windows.reshape(-1, 1, FRAME + CONTEXT)
        x = nn.functional.pad(x, (0, CONTEXT), mode="reflect")
        real, imaginary = nn.functional.conv1d(x, self.basis, stride=128).chunk(2, dim=1)
        x = torch.sqrt(real ** 2 + imaginary ** 2 + 1e-12)
        for layer in self.convolutions:
            x = torch.relu(layer(x))
        x, _ = self.rnn(x[:, :, 0].reshape(batch, -1, 128))
        return self.output(torch.relu(x).transpose(1, 2))[:, 0]

    def named_weights(self):
        for index, layer in enumerate(self.convolutions):
            yield f"encoder.{index}.reparam_conv.weight", layer.weight
            yield f"encoder.{index}.reparam_conv.bias", layer.bias
        for name in ("weight_ih", "weight_hh", "bias_ih", "bias_hh"):
            yield "decoder.rnn." + name, getattr(self.rnn, name + "_l0")
        yield "decoder.decoder.2.weight", self.output.weight
        yield "decoder.decoder.2.bias", self.output.bias


def load(path=MODEL):
    graph = onnx.load(str(path)).graph
    return Vad({t.name.removeprefix("16k/"): torch.from_numpy(numpy_helper.to_array(t).copy())
                for t in graph.initializer})


def export(model, path, blend=1.0, threshold=0.5):
    """Write the model. blend is the share of trained weights, the rest comes from the original.

    threshold is the operating point found on development data. The output is shifted so that it becomes
    0.5, which lets the presets of the SDK stay as they are.
    """
    document = onnx.load(str(MODEL))
    trained = {"16k/" + name: value.detach().cpu().numpy() for name, value in model.named_weights()}
    for tensor in document.graph.initializer:
        if tensor.name in trained:
            value, original = trained.pop(tensor.name), numpy_helper.to_array(tensor)
            assert value.shape == original.shape
            value = (blend * value + (1 - blend) * original).astype(original.dtype)
            if tensor.name.endswith("decoder.decoder.2.bias"):
                value = value - np.float32(np.log(threshold / (1 - threshold)))
            tensor.CopyFrom(numpy_helper.from_array(value, tensor.name))
    assert not trained
    onnx.checker.check_model(document)
    onnx.save(document, str(path))


def read_pcm(source):
    with wave.open(source) as audio:
        assert (audio.getframerate(), audio.getnchannels()) == (RATE, 1)
        return np.frombuffer(audio.readframes(audio.getnframes()), "<i2")


def speech(extra=None):
    """FLEURS vi_vn training utterances (CC BY 4.0), read sentences by many speakers.

    extra is a folder of longer 16 kHz recordings, cut into ten-second pieces.
    """
    archive = ROOT / "public" / "fleurs" / "vi_train.tar.gz"
    download(FLEURS, archive, FLEURS_SIZE, FLEURS_SHA256)
    clips = []
    with tarfile.open(archive) as files:
        for member in files:
            if member.name.endswith(".wav"):
                audio, rate = read_wav(files.extractfile(member).read())
                assert rate == RATE
                peak = np.abs(audio).max()
                if peak > 0.01:
                    clips.append((audio / peak * 32000).astype(np.int16))
    if extra:
        clips += excerpts(extra, len(clips) // 2)
    return clips


def excerpts(folder, count):
    """Ten-second pieces spread evenly over a folder. Vietnamese must stay the majority of the speech."""
    places = []
    for path in sorted(folder.glob("*.wav")):
        with wave.open(str(path)) as audio:
            places += [(path, start) for start in range(0, audio.getnframes() - 10 * RATE, 10 * RATE)]
    pieces, current = [], None
    for path, start in places[::max(1, len(places) // count)]:
        if path != current:
            pcm, current = read_pcm(str(path)), path
        piece = pcm[start:start + 10 * RATE].copy()
        if np.abs(piece).max() > 300:
            pieces.append(piece)
    return pieces


def backgrounds():
    items = json.loads(NONSPEECH.read_text())
    sounds = {"noise": [], "music": []}
    for name, item in sorted(items.items()):
        if item["split"] == "train" and item["kind"] in sounds:
            pcm = read_pcm(str(ROOT / "nonspeech" / "train" / (name + ".wav")))
            if np.abs(pcm).max() > 100:
                sounds[item["kind"]].append(pcm)
    return sounds


def unit(audio):
    return audio / max(1e-6, float(np.sqrt(np.mean(audio ** 2))))


class Mixer:
    """Endless random examples: clean speech, the background to add, and whether speech is present."""

    def __init__(self, clips, sounds, rng):
        self.clips, self.sounds, self.rng = clips, sounds, rng

    def background(self):
        files = self.sounds["music" if self.rng.random() < 0.5 else "noise"]
        parts, total = [], 0
        while total < SAMPLES:
            pcm = files[self.rng.integers(len(files))]
            start = self.rng.integers(max(1, len(pcm) - RATE))
            part = pcm[start:start + SAMPLES - total].astype(np.float32)
            if len(part) and np.abs(part).max() > 10:
                parts.append(unit(part))
                total += len(part)
        return np.concatenate(parts)[:SAMPLES]

    def example(self):
        rng, speech = self.rng, np.zeros(SAMPLES, np.float32)
        level = 10 ** (rng.uniform(-38, -14) / 20)
        if rng.random() < 0.12:  # background alone keeps false alarms in check
            return speech, self.background() * level
        at, spans = int(rng.uniform(0, 3) * RATE), []
        while at < SAMPLES - RATE:
            clip = self.clips[rng.integers(len(self.clips))]
            part = clip[:SAMPLES - at].astype(np.float32)
            speech[at:at + len(part)] = unit(part) * 10 ** (rng.uniform(-3, 3) / 20)
            spans.append((at, at + len(part)))
            at += len(part) + int(rng.exponential(1.2) * RATE)
        speech += rng.standard_normal(SAMPLES).astype(np.float32) * 10 ** (rng.uniform(-60, -40) / 20)
        if rng.random() < 0.15:
            return speech * level, np.zeros(SAMPLES, np.float32)
        ratio = rng.uniform(-5, 20)
        return speech * level, self.background() * level * 10 ** (-ratio / 20)

    def batch(self, size):
        pairs = [self.example() for _ in range(size)]
        clean = np.stack([a for a, _ in pairs])
        mixed = clean + np.stack([b for _, b in pairs])
        scale = np.maximum(1, np.abs(mixed).max(axis=1, keepdims=True))
        return torch.from_numpy(clean), torch.from_numpy(mixed / scale)


def batches(clips, sounds, size, seed, workers):
    """Mix ahead of time in threads. Batches keep a fixed order, so a seed gives the same data."""
    queues = [Queue(maxsize=4) for _ in range(workers)]

    def fill(index):
        mixer = Mixer(clips, sounds, np.random.default_rng([seed, index]))
        while True:
            queues[index].put(mixer.batch(size))

    for index in range(workers):
        threading.Thread(target=fill, args=(index,), daemon=True).start()
    while True:
        for queue in queues:
            yield queue.get()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--layers", choices=("decoder", "all"), default="all")
    parser.add_argument("--steps", type=int, default=6000)
    parser.add_argument("--batch", type=int, default=24)
    parser.add_argument("--rate", type=float, default=5e-4)
    parser.add_argument("--minutes", type=float, default=240, help="stop early after this much training time")
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--device", default="cuda" if torch.cuda.is_available() else "cpu")
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--extra-speech", type=Path, help="folder with additional 16 kHz speech recordings")
    parser.add_argument("--blend", type=float, nargs="+", default=[1.0],
                        help="share of trained weights; one file per value")
    parser.add_argument("--threshold", type=float, default=0.5, help="output that should become 0.5")
    parser.add_argument("--output", type=Path, required=True, help="folder for the candidates")
    args = parser.parse_args()
    torch.manual_seed(args.seed)
    teacher, student = load().eval().to(args.device), load().to(args.device)
    if args.layers == "decoder":
        student.convolutions.requires_grad_(False)
    trainable = [p for p in student.parameters() if p.requires_grad]
    optimizer = torch.optim.AdamW(trainable, args.rate, weight_decay=1e-4)
    schedule = torch.optim.lr_scheduler.OneCycleLR(optimizer, args.rate, total_steps=args.steps, pct_start=0.05)
    clips, sounds = speech(args.extra_speech), backgrounds()
    examples = batches(clips, sounds, args.batch, args.seed, args.workers)
    print(f"{len(clips)} utterances, {sum(map(len, sounds.values()))} backgrounds, {args.device}, "
          f"{sum(p.numel() for p in trainable)} trainable parameters", flush=True)
    # An average of recent weights is less sensitive to the last few batches.
    average = torch.optim.swa_utils.AveragedModel(
        student, multi_avg_fn=torch.optim.swa_utils.get_ema_multi_avg_fn(0.998))
    started, losses = time.time(), []
    for step in range(1, args.steps + 1):
        clean, mixed = (part.to(args.device) for part in next(examples))
        with torch.no_grad():
            target = torch.sigmoid(teacher(clean))
        loss = nn.functional.binary_cross_entropy_with_logits(student(mixed), target)
        optimizer.zero_grad()
        loss.backward()
        nn.utils.clip_grad_norm_(trainable, 1.0)
        optimizer.step()
        schedule.step()
        average.update_parameters(student)
        losses.append(loss.item())
        if step % 100 == 0:
            print(f"step {step} loss {np.mean(losses[-100:]):.4f} minutes {(time.time() - started) / 60:.1f}",
                  flush=True)
        if time.time() - started > args.minutes * 60:
            print("time limit reached", flush=True)
            break
    args.output.mkdir(parents=True, exist_ok=True)
    for blend in args.blend:
        export(average.module, args.output / f"blend-{round(blend * 100)}.onnx", blend, args.threshold)


if __name__ == "__main__":
    main()
