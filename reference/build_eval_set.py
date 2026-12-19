"""Build deterministic labeled speech/noise mixtures from local public audio."""

import argparse
import json
import struct
import tarfile
import wave
from pathlib import Path

import numpy as np

from fetch_data import PUBLIC
from vad_reference import SAMPLE_RATE

SEED = 20261219
SPLIT_COUNTS = {'dev': 48, 'test': 72}
SNRS = {'clean': None, '20db': 20, '10db': 10, '5db': 5, '0db': 0}
SENTENCES_PER_RECORDING = 3


def read_wav(data):
    """Decode the mono PCM16 and IEEE float32 WAV formats used by these sources."""
    if data[:4] != b'RIFF' or data[8:12] != b'WAVE':
        raise ValueError('Expected RIFF/WAVE')
    chunks = {}
    offset = 12
    while offset + 8 <= len(data):
        tag, size = struct.unpack_from('<4sI', data, offset)
        start = offset + 8
        if start + size > len(data):
            raise ValueError('Truncated WAV chunk')
        chunks[tag] = data[start:start + size]
        offset = start + size + size % 2
    kind, channels, rate, _, _, bits = struct.unpack_from('<HHIIHH', chunks[b'fmt '])
    if channels != 1 or rate <= 0:
        raise ValueError('Expected mono WAV')
    if (kind, bits) == (3, 32):
        samples = np.frombuffer(chunks[b'data'], dtype='<f4').astype(np.float64)
    elif (kind, bits) == (1, 16):
        samples = np.frombuffer(chunks[b'data'], dtype='<i2').astype(np.float64) / 32768
    else:
        raise ValueError(f'Unsupported WAV format: {kind}/{bits}')
    if not len(samples) or not np.isfinite(samples).all():
        raise ValueError('Empty or non-finite audio')
    return samples, rate


def resample(samples, rate):
    if rate == SAMPLE_RATE:
        return samples
    if rate > SAMPLE_RATE:
        # Windowed-sinc low-pass filter before downsampling.
        offsets = np.arange(-64, 65)
        cutoff = 0.45 * SAMPLE_RATE / rate
        kernel = 2 * cutoff * np.sinc(2 * cutoff * offsets) * np.hamming(len(offsets))
        samples = np.convolve(np.pad(samples, (64, 64), mode='edge'),
                              kernel / kernel.sum(), mode='valid')
    positions = np.arange(round(len(samples) * SAMPLE_RATE / rate)) * rate / SAMPLE_RATE
    return np.interp(positions, np.arange(len(samples)), samples)


def rms(samples):
    return float(np.sqrt(np.mean(samples ** 2)))


def trim_sentence(samples):
    """Estimate utterance boundaries from clean 10 ms RMS, with 20 ms guard."""
    block = SAMPLE_RATE // 100
    padded = np.pad(samples, (0, (-len(samples)) % block))
    levels = np.sqrt(np.mean(padded.reshape(-1, block) ** 2, axis=1))
    active = np.flatnonzero(levels >= max(1e-4, float(levels.max()) * 0.01))
    if not len(active):
        raise ValueError('No active audio in sentence')
    first = max(0, (active[0] - 2) * block)
    last = min(len(samples), (active[-1] + 3) * block)
    trimmed = samples[first:last]
    return trimmed * (0.06 / rms(trimmed))


def sample_sentences(archive_path, count, rng):
    with tarfile.open(archive_path, 'r:gz') as archive:
        members = sorted((m for m in archive.getmembers()
                          if m.isfile() and m.name.lower().endswith('.wav')),
                         key=lambda m: m.name)
        if len(members) < count:
            raise ValueError(f'Not enough WAV files in {archive_path}')
        chosen = rng.choice(len(members), size=count, replace=False)
        selected = [members[index] for index in chosen]
        decoded = {}
        for member in sorted(selected, key=lambda m: m.offset):
            with archive.extractfile(member) as stream:
                samples, rate = read_wav(stream.read())
            decoded[member.name] = trim_sentence(resample(samples, rate))
    return [(member.name, decoded[member.name]) for member in selected]


def concatenate_sentences(sentences, rng):
    """Insert known silent intervals and return sample-index speech regions."""
    parts = [np.zeros(SAMPLE_RATE)]
    offset = SAMPLE_RATE
    regions = []
    for index, sentence in enumerate(sentences):
        parts.append(sentence)
        regions.append((offset, offset + len(sentence)))
        offset += len(sentence)
        gap_ms = 1200 if index == len(sentences) - 1 else int(rng.integers(200, 1501))
        silence = np.zeros(gap_ms * SAMPLE_RATE // 1000)
        parts.append(silence)
        offset += len(silence)
    return np.concatenate(parts), regions


def noise_track(clips, length, rng):
    """Join randomly chosen noise clips with a 20 ms crossfade."""
    overlap = SAMPLE_RATE // 50
    track = np.empty(0)
    sources = []
    while len(track) < length:
        name, clip = clips[int(rng.integers(len(clips)))]
        if len(clip) <= overlap or rms(clip) == 0:
            raise ValueError(f'Invalid noise clip: {name}')
        clip = clip / rms(clip)
        if len(track):
            fade = np.linspace(0, 1, overlap)
            blend = track[-overlap:] * (1 - fade) + clip[:overlap] * fade
            track = np.concatenate((track[:-overlap], blend, clip[overlap:]))
        else:
            track = clip.copy()
        sources.append(name)
    return track[:length], sources


def mix_at_snr(clean, noise, regions, snr_db):
    """Use RMS over reference speech regions; apply common peak gain if needed."""
    if snr_db is None:
        mixed = clean.copy()
    else:
        speech = np.concatenate([clean[start:end] for start, end in regions])
        active_noise = np.concatenate([noise[start:end] for start, end in regions])
        noise_rms = rms(active_noise)
        if noise_rms == 0:
            raise ValueError('Noise has no energy within speech regions')
        gain = rms(speech) / (noise_rms * 10 ** (snr_db / 20))
        mixed = clean + noise * gain
    return mixed * min(1.0, 0.99 / max(0.99, float(np.max(np.abs(mixed)))))


def write_pair(directory, name, samples, regions):
    directory.mkdir(parents=True, exist_ok=True)
    pcm = np.rint(samples * 32767).astype('<i2')
    with wave.open(str(directory / f'{name}.wav'), 'wb') as wav:
        wav.setparams((1, 2, SAMPLE_RATE, 0, 'NONE', 'not compressed'))
        wav.writeframes(pcm.tobytes())
    (directory / f'{name}.txt').write_text(
        ''.join(f'{start / SAMPLE_RATE:.8f}\t{end / SAMPLE_RATE:.8f}\n'
                for start, end in regions), encoding='utf-8')


def build(root):
    manifest = {'seed': SEED, 'splits': {}}
    for split, count in SPLIT_COUNTS.items():
        rng = np.random.default_rng(SEED + list(SPLIT_COUNTS).index(split))
        sentences = sample_sentences(root / 'fleurs' / f'{split}.tar.gz', count, rng)
        clips = []
        for path in sorted((root / 'noise' / split).glob('*.wav')):
            samples, rate = read_wav(path.read_bytes())
            clips.append((path.name, resample(samples, rate)))
        if not clips:
            raise ValueError(f'No noise clips for {split}')
        entries = []
        for offset in range(0, count, SENTENCES_PER_RECORDING):
            group = sentences[offset:offset + SENTENCES_PER_RECORDING]
            clean, regions = concatenate_sentences([samples for _, samples in group], rng)
            noise, sources = noise_track(clips, len(clean), rng)
            name = f'{offset // SENTENCES_PER_RECORDING:03d}'
            for condition, snr in SNRS.items():
                mixed = mix_at_snr(clean, noise, regions, snr)
                write_pair(root / 'eval' / split / condition, name, mixed, regions)
            entries.append({'name': name, 'speech': [name for name, _ in group],
                            'noise': sources, 'samples': len(clean), 'regions': regions})
        manifest['splits'][split] = entries
        print(f'{split}: {count} sentences, {len(entries)} recordings per condition', flush=True)
    (root / 'eval' / 'manifest.json').write_text(
        json.dumps(manifest, indent=2), encoding='utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=PUBLIC)
    build(parser.parse_args().root)
