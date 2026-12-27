import json
from pathlib import Path

import pytest

import punctuation as p

ROOT = Path(__file__).resolve().parents[1]


@pytest.fixture(scope="module")
def model():
    return p.Punctuator(ROOT / "models" / "punctuation")


def write(words, marks, cases):
    return " ".join((word.capitalize() if case == 1 else word.upper() if case == 2 else word) + p.MARKS[mark]
                    for word, mark, case in zip(words, marks, cases))


def test_examples_shared_with_the_app(model):
    examples = json.loads((ROOT / "reference" / "punctuation.json").read_text(encoding="utf-8"))
    assert any(len(spoken.split()) > p.LENGTH for spoken in examples)
    for spoken, written in examples.items():
        assert write(spoken.split(), *model(spoken.split())) == written


@pytest.mark.parametrize("count", [0, 1, 125, 126, 127, 128, 129, 222, 223, 400])
def test_every_word_gets_one_label(model, count):
    marks, cases = model(["một", "hai"] * (count // 2) + ["ba"] * (count % 2))
    assert len(marks) == len(cases) == count


def test_labels_of_written_text():
    assert p.tokens("Chị Lan ơi, 25 bạn ở UBND đến chưa?") == [
        ["Chị", 0, 1], ["Lan", 0, 1], ["ơi", 1, 0], ["hai", 0, 0], ["mươi", 0, 0], ["lăm", 0, 0], ["bạn", 0, 0],
        ["ở", 0, 0], ["UBND", 0, 2], ["đến", 0, 0], ["chưa", 3, 0]]


def test_micro_f1_counts_a_wrong_mark_twice():
    import numpy as np
    assert p.scores(np.array([1, 2, 0, 0]), np.array([1, 1, 0, 0]), 4) == .5
