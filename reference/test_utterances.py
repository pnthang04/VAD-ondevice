import json
from pathlib import Path

import pytest

from utterances import make_vectors, utterances

VECTORS = Path(__file__).resolve().parents[1] / "testvectors" / "utterances" / "segmenter.json"


def test_padding_and_short_pause():
    probabilities = [0] * 20 + [1] * 10 + [0] * 39 + [1] * 5 + [0] * 60
    # Speech starts at frame 20 with 8 frames of pre-roll. The 39 frame pause stays inside
    # the turn, and 6 frames of post-roll follow the last speech frame.
    assert utterances(probabilities) == [[12, 80, "SILENCE"]]
    assert utterances(probabilities, end_silence_ms=1248) == [[12, 36, "SILENCE"], [61, 80, "SILENCE"]]


def test_stream_end_keeps_open_speech():
    assert utterances([0] * 3 + [1] * 5) == [[0, 8, "STREAM_END"]]
    assert utterances([1, 1]) == []


def test_maximum_length_continues_without_a_gap():
    result = utterances([1] * 70, max_duration_ms=1000)
    assert result == [[0, 32, "MAX_LENGTH"], [32, 64, "MAX_LENGTH"], [64, 70, "STREAM_END"]]


def test_silence_after_maximum_length_is_not_an_utterance():
    assert utterances([1] * 32 + [0] * 60, max_duration_ms=1000) == [[0, 32, "MAX_LENGTH"]]


@pytest.mark.parametrize("case", make_vectors())
def test_utterances_are_ordered_bounded_and_do_not_overlap(case):
    spans = case["utterances"]
    assert spans and all(start < end for start, end, _ in spans)
    assert all(left[1] <= right[0] for left, right in zip(spans, spans[1:]))
    assert all(end - start <= -(-case["max_duration_ms"] // 32) for start, end, _ in spans)


def test_committed_vectors_match_the_reference():
    assert json.loads(VECTORS.read_text()) == json.loads(json.dumps(make_vectors()))
