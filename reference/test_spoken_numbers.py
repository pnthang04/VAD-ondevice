import json
import random
from pathlib import Path

import pytest

from punctuation import spell
from spoken_numbers import write_numbers

# The Kotlin port is tested on the same examples.
EXAMPLES = json.loads(Path(__file__).with_name("spoken_numbers.json").read_text(encoding="utf-8"))


@pytest.mark.parametrize("spoken, written", EXAMPLES.items())
def test_examples(spoken, written):
    assert write_numbers(spoken) == written


def test_every_number_that_is_read_aloud_is_written_back():
    numbers = [*range(10, 10_000), *random.Random(1).sample(range(10_000, 10**9), 10_000)]
    for number in numbers:
        text = write_numbers(" ".join(spell(number)))
        assert int(text.replace(".", "").replace(" triệu", "000000")) == number
