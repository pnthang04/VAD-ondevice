import json
import wave
from pathlib import Path
import numpy as np
from hysteresis import VadEventDetector
from vad_reference import VadReference, SAMPLE_RATE

ROOT = Path(__file__).resolve().parent.parent

def main():
    directory = ROOT / 'testvectors'
    directory.mkdir(exist_ok=True)
    rng = np.random.default_rng(42)
    model = VadReference()
    for name, frequency in [('synthetic_low', 220), ('synthetic_high', 440)]:
        t = np.arange(SAMPLE_RATE, dtype=np.float64) / SAMPLE_RATE
        signal = 0.2 * np.sin(2 * np.pi * frequency * t) + 0.02 * rng.standard_normal(len(t))
        samples = np.concatenate((np.zeros(SAMPLE_RATE // 2), signal, np.zeros(SAMPLE_RATE // 2)))
        pcm = np.round(np.clip(samples, -1, 1) * 32767).astype('<i2')
        path = directory / (name + '.wav')
        with wave.open(str(path), 'wb') as wav:
            wav.setparams ( (1, 2, SAMPLE_RATE, 0, 'NONE', 'not compressed') )
            wav.writeframes(pcm.tobytes())
        probabilities = model.process_file(path)
        detector = VadEventDetector()
        events = []
        for index, probability in enumerate(probabilities):
            event = detector.feed(probability)
            if event:
                events.append({'frame': index, 'event': event})
        data = {'sample_rate': SAMPLE_RATE, 'frame_size': 512, 'final_frame': 'zero-padded', 'probabilities': probabilities, 'events': events, 'parameters': {'start_threshold': 0.5, 'end_threshold': 0.35, 'min_speech_frames': 3, 'min_silence_frames': 10, 'padding_ms': 0}}
        (directory / (name + '.json')).write_text(json.dumps(data, indent=2) + '\n', encoding='utf-8')

if __name__ == '__main__':
    main()
