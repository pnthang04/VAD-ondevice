import numpy as np
import pytest

import asr_impact as impact


def test_words_ignore_case_punctuation_and_tone_placement():
    assert impact.words("Hoà bình, KHOẺ!") == impact.words("hòa bình khỏe")
    assert impact.words("Thuỷ") == impact.words("thủy")
    assert impact.words("hoàn toàn") == ["hoàn", "toàn"]


@pytest.mark.parametrize("heard, expected", [
    ("a b c d", (0, 0, 0)), ("a x c d", (1, 0, 0)), ("a d", (0, 2, 0)), ("a b c d e", (0, 0, 1)), ("", (0, 4, 0))])
def test_errors_count_each_kind(heard, expected):
    assert tuple(impact.errors("a b c d".split(), heard.split())) == expected


def test_summary_pools_words_and_compares_with_the_default():
    rows = [(10, {"DEFAULT": [1, 1, 0, 50], "SENSITIVE": [0, 1, 0, 80]}, 100),
            (30, {"DEFAULT": [3, 3, 0, 50], "SENSITIVE": [0, 3, 0, 80]}, 100)]
    result = impact.summarize_speech(rows)["configurations"]
    assert result["DEFAULT"]["wer"] == pytest.approx(0.2)
    assert result["DEFAULT"]["wer_change_ci95"] == [0, 0]
    assert result["SENSITIVE"]["wer_change_ci95"] == pytest.approx([-0.1, -0.1])
    assert result["SENSITIVE"]["transcribed"] == pytest.approx(0.8)


def test_invented_words_are_counted_per_minute():
    rows = [("noise", 30.0, {"none": [4, 30.0]}), ("noise", 30.0, {"none": [0, 30.0]})]
    result = impact.summarize_silent(rows)["noise"]["configurations"]["none"]
    assert result == dict(words_per_minute=4, transcribed=1)


def test_presets_match_the_sdk():
    from pathlib import Path
    import re
    source = (Path(__file__).parents[1] / "android/vad/src/main/java/io/github/pnthang04/vad/VadConfig.kt").read_text(encoding="utf-8")
    for name in ("PRECISE", "SENSITIVE"):
        start, end, frames = re.search(name + r": VadConfig = VadConfig\(([\d.]+)f, ([\d.]+)f, (\d+)", source).groups()
        assert impact.PRESETS[name] == (float(start), float(end), int(frames))
