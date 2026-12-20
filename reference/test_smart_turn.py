"""Fixed synthetic inputs for checking the upstream Whisper NumPy path."""
from hashlib import sha256
from pathlib import Path

import numpy as np
import pytest

from smart_turn import MODEL, MODEL_SHA256, features, SmartTurn


def inputs():
    rng = np.random.default_rng(12345)
    t = np.arange(23000) / 16000
    return [np.zeros(0, np.float32),
            (.4 * np.sin(2*np.pi*440*t) + .1 * np.sin(2*np.pi*2100*t)).astype(np.float32),
            rng.uniform(-.5, .5, 139123).astype(np.float32),
            np.r_[np.zeros(4000), .2, np.zeros(1000)].astype(np.float32)]


FIXTURE = Path(__file__).with_name('smart_turn_whisper_parity.npz')
# Quantized ORT kernels/graph fusion differ across runtimes and CPUs.
# See docs/evaluation.md for the measured differences (up to 0.028985).
PROBABILITY_ATOL = 0.04


def test_upstream_parity():
    with np.load(FIXTURE) as expected:
        for i, audio in enumerate(inputs()):
            actual = features(audio)
            assert actual.shape == (1, 80, 800) and actual.dtype == np.float32
            assert actual.flags.c_contiguous
            np.testing.assert_allclose(actual, expected[f'features_{i}'],
                                       atol=1e-5, rtol=0, err_msg=f'Input {i}')


def test_model_probability_parity():
    if not MODEL.is_file():
        pytest.skip('Smart Turn evaluation model absent; run '
                    'python reference/fetch_smart_turn.py --model-only')
    assert sha256(MODEL.read_bytes()).hexdigest() == MODEL_SHA256
    model = SmartTurn()
    with np.load(FIXTURE) as expected:
        for i, audio in enumerate(inputs()):
            golden = expected[f'probability_{i}'].item()
            # Keep a golden probability check using the frozen upstream features.
            reference = model.session.run(
                None, {'input_features': expected[f'features_{i}']}
            )[0].item()
            assert reference == pytest.approx(golden, abs=PROBABILITY_ATOL, rel=0)
            actual = model.predict(audio)
            assert 0 <= actual <= 1
            assert actual == pytest.approx(golden, abs=PROBABILITY_ATOL, rel=0)
            assert actual == pytest.approx(reference, abs=PROBABILITY_ATOL, rel=0)


def test_last_eight_seconds():
    audio = inputs()[2]
    np.testing.assert_array_equal(features(audio), features(audio[-128000:]))


def test_invalid_input():
    with pytest.raises(ValueError):
        features([np.nan])
    with pytest.raises(ValueError):
        features([[0]])
