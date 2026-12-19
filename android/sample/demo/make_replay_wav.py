"""Create a deterministic Vietnamese FLEURS dev replay WAV (CC BY 4.0)."""
import io
import tarfile
import urllib.request
import wave
import struct
import numpy as np

URL = ('https://huggingface.co/datasets/google/fleurs/resolve/'
       '70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio/dev.tar.gz')
SILENCE = np.zeros(24_000, dtype=np.int16)

def convert(member):
    raw = member.read()
    if raw[:4] != b'RIFF' or raw[8:12] != b'WAVE':
        raise ValueError('Input is not a RIFF/WAVE file')
    format_tag = channels = rate = bits = None
    payload = None
    offset = 12
    while offset + 8 <= len(raw):
        chunk_id = raw[offset:offset + 4]
        size = struct.unpack_from('<I', raw, offset + 4)[0]
        start, end = offset + 8, offset + 8 + size
        if end > len(raw):
            raise ValueError('Truncated RIFF chunk')
        if chunk_id == b'fmt ':
            if size < 16:
                raise ValueError('Invalid WAV fmt chunk')
            format_tag, channels, rate = struct.unpack_from('<HHI', raw, start)
            bits = struct.unpack_from('<H', raw, start + 14)[0]
        elif chunk_id == b'data':
            payload = raw[start:end]
        offset = end + (size & 1)
    if payload is None or format_tag is None:
        raise ValueError('WAV is missing fmt or data chunk')
    if (format_tag, bits) == (1, 16):
        samples = np.frombuffer(payload, dtype='<i2')
    elif (format_tag, bits) == (3, 32):
        samples = np.frombuffer(payload, dtype='<f4')
        if not np.isfinite(samples).all():
            raise ValueError('Float WAV contains non-finite samples')
        samples = np.rint(np.clip(samples, -1.0, 1.0) * 32767).astype(np.int16)
    else:
        raise ValueError(f'Unsupported WAV format tag {format_tag}, width {bits}')
    if channels > 1:
        samples = samples.reshape(-1, channels).astype(np.int32).mean(axis=1).astype(np.int16)
    if rate != 16_000:
        count = round(len(samples) * 16_000 / rate)
        samples = np.rint(np.interp(np.arange(count) * rate / 16_000, np.arange(len(samples)), samples)).clip(-32768, 32767).astype(np.int16)
    return samples

def main():
    with urllib.request.urlopen(URL, timeout=120) as response:
        data = response.read()
    with tarfile.open(fileobj=io.BytesIO(data), mode='r:gz') as archive:
        entries = sorted((m for m in archive.getmembers() if m.isfile() and m.name.lower().endswith('.wav')), key=lambda m: m.name)
        clips = []
        for entry in entries:
            clip = convert(archive.extractfile(entry))
            if len(clip) / 16_000 <= 6.3:
                clips.append(clip)
                if len(clips) == 3:
                    break
        if len(clips) < 3:
            raise ValueError('FLEURS dev archive contains fewer than three WAV files at most 6.3 seconds long')
    audio = np.concatenate([SILENCE, clips[0], SILENCE, clips[1], SILENCE, clips[2], SILENCE])
    duration = len(audio) / 16_000
    if not 15 <= duration <= 25:
        raise ValueError(f'Replay duration {duration:.2f}s is outside 15-25s')
    with wave.open('replay.wav', 'wb') as out:
        out.setnchannels(1); out.setsampwidth(2); out.setframerate(16_000)
        out.writeframes(audio.astype('<i2', copy=False).tobytes())
    print(f'Wrote replay.wav ({duration:.2f}s)')

if __name__ == '__main__':
    main()
