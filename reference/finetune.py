"""Teach the packaged Silero model to keep its clean-speech decisions under noise and music.

The original model listens to clean speech and provides the targets. A copy listens to the same speech
mixed with noise or music and learns to give the same answers, so no manual labels are needed. Only the
trained weights are written back into the original ONNX graph, which keeps its size, speed and interface.
Development and test recordings of docs/protocol.md are never read here. Requires PyTorch.
"""
import argparse
import json
import tarfile
import time
import wave
from pathlib import Path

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


def export(model, path):
    document = onnx.load(str(MODEL))
    trained = {"16k/" + name: value.detach().cpu().numpy() for name, value in model.named_weights()}
    for tensor in document.graph.initializer:
        if tensor.name in trained:
            value = trained.pop(tensor.name)
            assert list(value.shape) == list(tensor.dims)
            tensor.CopyFrom(numpy_helper.from_array(value, tensor.name))
    assert not trained
    onnx.checker.check_model(document)
    onnx.save(document, str(path))


def read_pcm(source):
    with wave.open(source) as audio:
        assert (audio.getframerate(), audio.getnchannels()) == (RATE, 1)
        return np.frombuffer(audio.readframes(audio.getnframes()), "<i2")


def speech():
    """FLEURS vi_vn training utterances (CC BY 4.0), read sentences by many speakers."""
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
    return clips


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


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--layers", choices=("decoder", "all"), default="all")
    parser.add_argument("--steps", type=int, default=6000)
    parser.add_argument("--batch", type=int, default=24)
    parser.add_argument("--rate", type=float, default=5e-4)
    parser.add_argument("--minutes", type=float, default=240, help="stop early after this much training time")
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    torch.manual_seed(args.seed)
    teacher, student = load().eval(), load()
    if args.layers == "decoder":
        student.convolutions.requires_grad_(False)
    trainable = [p for p in student.parameters() if p.requires_grad]
    optimizer = torch.optim.AdamW(trainable, args.rate, weight_decay=1e-4)
    schedule = torch.optim.lr_scheduler.OneCycleLR(optimizer, args.rate, total_steps=args.steps, pct_start=0.05)
    mixer = Mixer(speech(), backgrounds(), np.random.default_rng(args.seed))
    print(f"{len(mixer.clips)} utterances, {sum(map(len, mixer.sounds.values()))} backgrounds, "
          f"{sum(p.numel() for p in trainable)} trainable parameters", flush=True)
    # An average of recent weights is less sensitive to the last few batches.
    average = torch.optim.swa_utils.AveragedModel(
        student, multi_avg_fn=torch.optim.swa_utils.get_ema_multi_avg_fn(0.998))
    started, losses = time.time(), []
    for step in range(1, args.steps + 1):
        clean, mixed = mixer.batch(args.batch)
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
    args.output.parent.mkdir(parents=True, exist_ok=True)
    export(average.module, args.output)


if __name__ == "__main__":
    main()
