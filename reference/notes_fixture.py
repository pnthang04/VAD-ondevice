"""Build the recordings and expected results that the voice notes tests use.

The audio joins FLEURS vi_vn development sentences (CC BY 4.0) with pauses. It is written to the ignored
data folder because recordings are not committed. The expected features and text come from the Python
recognizer, so the Kotlin port is compared with an independent implementation.
"""
import json
import wave

import numpy as np

import asr_impact as impact
from audit_labels import Recognizer
from fetch_data import PUBLIC
from firered import filter_banks

FOLDER = PUBLIC.parent / "notes_fixture"
FRAMES = 60     # compared feature frames, spread over the recording


def main():
    audio, _, words = next(impact.recordings("dev"))
    pcm = np.rint(np.clip(audio, -1, 32767 / 32768) * 32768).astype("<i2")
    audio = pcm.astype(np.float32) / 32768
    recognizer = Recognizer()
    # One piece without the detector: the first ten seconds of the recording.
    piece = audio[:10 * impact.RATE]
    text = "".join(token for _, token in recognizer.tokens_with_times(piece))
    features = filter_banks(np.pad(piece, (120, 280), mode="symmetric"), recognizer.filters)
    rows = np.linspace(0, len(features) - 1, FRAMES).astype(int)
    FOLDER.mkdir(parents=True, exist_ok=True)
    with wave.open(str(FOLDER / "speech.wav"), "wb") as output:
        output.setnchannels(1)
        output.setsampwidth(2)
        output.setframerate(impact.RATE)
        output.writeframes(pcm.tobytes())
    (FOLDER / "expected.json").write_text(json.dumps({
        "piece_samples": len(piece),
        "piece_text": text.replace("\u2581", " ").strip().lower(),
        "feature_frames": len(features),
        "features": {str(row): features[row].round(5).tolist() for row in rows},
        "words": words,
    }, ensure_ascii=False), encoding="utf-8", newline="\n")
    print(f"{len(audio) / impact.RATE:.1f} s, {len(words)} words:", " ".join(words))
    print("recognized:", text)


if __name__ == "__main__":
    main()
