"""Render a deterministic Silero VAD demo from one FLEURS dev utterance."""
import io
import tarfile
import wave
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from build_eval_set import read_wav, resample, trim_sentence
from hysteresis import VadEventDetector
from vad_reference import FRAME_SIZE, SAMPLE_RATE, VadReference

ROOT = Path(__file__).resolve().parent.parent
SOURCE = '10629394448273158255.wav'


def main():
    with tarfile.open(ROOT / 'data/public/fleurs/dev.tar.gz', 'r:gz') as archive:
        member = archive.getmember('dev/' + SOURCE)
        samples, rate = read_wav(archive.extractfile(member).read())
    speech = trim_sentence(resample(samples, rate))
    pcm = np.concatenate((np.zeros(SAMPLE_RATE // 2), speech, np.zeros(SAMPLE_RATE)))
    pcm = np.clip(pcm, -1, 1)
    padded = np.pad(pcm, (0, (-len(pcm)) % FRAME_SIZE))
    model = VadReference()
    probs = [model.process_frame((frame * 32768).astype(np.int16))
             for frame in padded.reshape(-1, FRAME_SIZE)]
    detector = VadEventDetector()
    active = []
    for p in probs:
        detector.feed(p)
        active.append(detector.speech)

    width, height = 1200, 700
    image = Image.new('RGB', (width, height), '#ffffff')
    draw = ImageDraw.Draw(image)
    font = ImageFont.truetype('arial.ttf', 20)
    small = ImageFont.truetype('arial.ttf', 15)
    draw.text((65, 25), 'Silero VAD tren tieng Viet (FLEURS)', fill='#172033', font=font)
    left, right = 90, 1145
    duration = len(pcm) / SAMPLE_RATE
    def x(t): return int(left + t / duration * (right-left))
    for y, label in [(180, 'Waveform'), (475, 'Probability')]:
        draw.text((15, y-15), label, fill='#172033', font=small)
    # Actual waveform envelope, 2 ms bins.
    center = 290
    bin_size = 32
    env = pcm[:len(pcm)//bin_size*bin_size].reshape(-1, bin_size)
    for i, part in enumerate(env):
        xx = x(i * bin_size / SAMPLE_RATE)
        amp = float(np.max(np.abs(part))) * 105
        draw.line((xx, center-amp, xx, center+amp), fill='#3478c5', width=1)
    chart_top, chart_bottom = 390, 600
    for threshold, color in ((0.5, '#d34b4b'), (0.35, '#e39b35')):
        yy = int(chart_bottom - threshold * (chart_bottom-chart_top))
        draw.line((left, yy, right, yy), fill=color, width=2)
    for i, p in enumerate(probs):
        xx = x(i * FRAME_SIZE / SAMPLE_RATE)
        yy = int(chart_bottom - p * (chart_bottom-chart_top))
        draw.ellipse((xx-2, yy-2, xx+2, yy+2), fill='#6941a5')
    frame_ms = FRAME_SIZE * 1000 / SAMPLE_RATE
    begin = None
    for i, state in enumerate(active + [False]):
        if state and begin is None: begin = i
        if not state and begin is not None:
            draw.rectangle((x(begin*FRAME_SIZE/SAMPLE_RATE), 625,
                            x(i*FRAME_SIZE/SAMPLE_RATE), 648), fill='#3a9d72')
            begin = None
    for sec in np.arange(0, duration, 1):
        xx = x(sec)
        draw.line((xx, 605, xx, 612), fill='#333333')
        draw.text((xx-8, 655), str(int(sec)), fill='#333333', font=small)
    draw.text((left, 680), 'Thoi gian (giay) | doan xanh: hysteresis dang phat hien | nguong bat 0.50 / tat 0.35', fill='#333333', font=small)
    out = ROOT / 'docs/images/vad-demo.png'
    out.parent.mkdir(parents=True, exist_ok=True)
    image.save(out)
    print(f'{out}: {len(pcm)} samples, {len(probs)} frames, {frame_ms:g} ms/frame')


if __name__ == '__main__': main()
