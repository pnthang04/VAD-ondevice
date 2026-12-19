"""Create a deterministic Vietnamese FLEURS dev replay WAV (CC BY 4.0)."""
import io
import tarfile
import urllib.request
import wave
import numpy as np

URL = ('https://huggingface.co/datasets/google/fleurs/resolve/'
       '70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio/dev.tar.gz')
SILENCE = np.zeros(24_000, dtype=np.int16)

def convert(member):
    with wave.open(io.BytesIO(member.read()), 'rb') as src:
        channels, rate, width, frames = src.getnchannels(), src.getframerate(), src.getsampwidth(), src.getnframes()
        if width != 2:
            raise ValueError(f'Expected PCM16 source, got {width * 8}-bit audio')
        samples = np.frombuffer(src.readframes(frames), dtype='<i2')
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
        if len(entries) < 3:
            raise ValueError('FLEURS dev archive contains fewer than three WAV files')
        clips = [convert(archive.extractfile(m)) for m in entries[:3]]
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
