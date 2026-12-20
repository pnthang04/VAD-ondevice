"""Generate PNG install icons and speech samples without checked-in binaries."""
from pathlib import Path
import struct
import subprocess
import sys
import wave
import zlib


def png_chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def icon(size):
    trace = [(40, 96), (58, 96), (70, 69), (84, 124), (101, 50), (116, 132), (128, 96), (152, 96)]

    def near(x, y, a, b):
        dx, dy = b[0] - a[0], b[1] - a[1]
        fraction = max(0, min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / (dx * dx + dy * dy)))
        return (x - a[0] - fraction * dx) ** 2 + (y - a[1] - fraction * dy) ** 2 <= 16

    rows = bytearray()
    for row in range(size):
        rows.append(0)
        for col in range(size):
            x, y = (col + .5) * 192 / size, (row + .5) * 192 / size
            trace_pixel = 35 < x < 157 and 45 < y < 137 and any(
                near(x, y, a, b) for a, b in zip(trace, trace[1:])
            )
            rows.extend((131, 234, 196) if trace_pixel else (16, 76, 65))
    header = struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", header) + png_chunk(b"IDAT", zlib.compress(rows)) + png_chunk(b"IEND", b"")


def sample(path, sentences):
    silence = bytes(16000 * 2)
    with wave.open(str(path), "wb") as output:
        output.setparams((1, 2, 16000, 0, "NONE", "not compressed"))
        output.writeframes(silence[:16000])
        for line in sentences:
            wav = subprocess.check_output(["espeak-ng", "-v", "vi", "-s", "145", "--stdout", line])
            pcm = subprocess.check_output(
                ["ffmpeg", "-loglevel", "error", "-i", "pipe:0", "-ac", "1", "-ar", "16000", "-f", "s16le", "pipe:1"],
                input=wav,
            )
            output.writeframes(pcm)
            output.writeframes(silence)


if __name__ == "__main__":
    dist = Path(sys.argv[1])
    for dimension in (192, 512):
        (dist / f"icon-{dimension}.png").write_bytes(icon(dimension))
    sample(dist / "sample-studio.wav", [
        "Xin chào, đây là phòng thu của tôi.",
        "Giữa hai câu có một khoảng lặng.",
        "Bạn có thể nghe lại từng đoạn nói.",
    ])
    sample(dist / "sample-morning.wav", [
        "Sáng nay tôi mở cửa sổ.",
        "Tôi pha một tách trà và nghe tiếng mưa.",
    ])

