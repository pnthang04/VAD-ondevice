"""Reference implementation of the SDK utterance segmenter, on frame indices."""
from hysteresis import VadEventDetector, _float32

FRAME = 512


def frames(milliseconds):
    return -(-milliseconds * 16 // FRAME)


def utterances(probabilities, vad=(0.5, 0.35, 3), pre_roll_ms=256, post_roll_ms=192,
               end_silence_ms=1280, max_duration_ms=30_000):
    """Return [first frame, last frame + 1, reason] for each utterance."""
    start, end, speech_frames = vad
    pre, post, limit = map(frames, (pre_roll_ms, post_roll_ms, max_duration_ms))
    history = pre + speech_frames - 1
    detector = VadEventDetector(start, end, speech_frames, frames(end_silence_ms))
    result = []
    first, voiced, active = 0, None, False

    def take(stop, reason):
        nonlocal first, voiced
        if voiced is not None:
            last = stop if reason == "MAX_LENGTH" else min(stop, voiced + post)
            result.append([first, last, reason])
            first = last
        voiced = None
        first = max(first, stop - history)

    for index, probability in enumerate(probabilities):
        event, stop = detector.feed(probability), index + 1
        if event == "SPEECH_START":
            active, voiced = True, stop
        elif event == "SPEECH_END":
            active = False
            take(stop, "SILENCE")
        elif active:
            if _float32(probability) >= _float32(end):
                voiced = stop
        else:
            first = max(first, stop - history)
        if active and stop - first >= limit:
            take(stop, "MAX_LENGTH")
    if active:
        take(len(probabilities), "STREAM_END")
    return result


def make_vectors():
    """Cases shared with the Android tests. Probabilities follow a seeded on/off pattern."""
    import random
    cases = []
    for seed, config in enumerate((
            {}, dict(pre_roll_ms=0, post_roll_ms=0, end_silence_ms=320),
            dict(vad=(0.8, 0.65, 3), end_silence_ms=640),
            dict(vad=(0.25, 0.15, 1), pre_roll_ms=1000, post_roll_ms=960, end_silence_ms=96),
            dict(end_silence_ms=4000, max_duration_ms=1000))):
        generator = random.Random(seed)
        probabilities = []
        while len(probabilities) < 700:
            low, high = generator.choice(((0, 0.12), (0, 0.4), (0.3, 0.7), (0.6, 1), (0.85, 1)))
            probabilities += [round(generator.uniform(low, high), 3)
                              for _ in range(generator.randint(1, 45))]
        settings = dict(vad=(0.5, 0.35, 3), pre_roll_ms=256, post_roll_ms=192,
                        end_silence_ms=1280, max_duration_ms=30_000)
        settings.update(config)
        cases.append(dict(settings, probabilities=probabilities,
                          utterances=utterances(probabilities, **settings)))
    return cases


if __name__ == "__main__":
    import json
    from pathlib import Path
    path = Path(__file__).resolve().parents[1] / "testvectors" / "utterances" / "segmenter.json"
    path.parent.mkdir(exist_ok=True)
    path.write_text(json.dumps(make_vectors(), separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")
    print(path)
