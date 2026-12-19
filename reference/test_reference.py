import json
from pathlib import Path

import numpy as np
import pytest
from hysteresis import VadEventDetector
from vad_reference import VadReference

class FakeSession:
    def run(self, outputs, inputs):
        self.last = inputs
        return np.array([[0.4]], dtype=np.float32), inputs['state'] + 1

def test_frame_state_and_reset():
    model = VadReference.__new__(VadReference)
    model.session = FakeSession()
    model.reset()
    with pytest.raises(ValueError):
        model.process_frame(np.zeros(511))
    frame = np.arange(512, dtype=np.float32) / 512
    model.process_frame(frame)
    assert np.all(model.state == 1)
    model.process_frame(np.zeros(512, dtype=np.float32))
    np.testing.assert_array_equal(model.session.last['input'][0, :64], frame[-64:])
    assert np.all(model.state == 2)
    model.reset()
    assert not model.state.any() and not model.context.any()

def test_hysteresis():
    detector = VadEventDetector()
    probabilities = [0.5, 0.5, 0.49, 0.5, 0.5, 0.5] + [0.34] * 9 + [0.35] + [0.34] * 10
    events = [(i, event) for i, p in enumerate(probabilities) if (event := detector.feed(p))]
    assert events == [(5, 'SPEECH_START'), (25, 'SPEECH_END')]

def test_real_model():
    pytest.importorskip('onnxruntime')
    model = VadReference()
    p = model.process_frame(np.zeros(512, dtype=np.float32))
    assert 0 <= p <= 1
    assert np.any(model.state != 0)
    model.reset()
    assert not model.state.any() and not model.context.any()


def test_hysteresis_json_vectors():
    vector_dir = Path(__file__).resolve().parents[1] / "testvectors" / "hysteresis"
    vectors = sorted(vector_dir.glob("*.json"))
    assert vectors, "no hysteresis test vectors found"
    for vector_path in vectors:
        vector = json.loads(vector_path.read_text(encoding="utf-8"))
        detector = VadEventDetector(**vector["parameters"])
        actual = [
            {"frame": frame, "event": event}
            for frame, probability in enumerate(vector["probabilities"])
            if (event := detector.feed(probability)) is not None
        ]
        assert actual == vector["events"], vector_path.name


def test_hysteresis_float32_threshold_edges_and_interrupted_runs():
    start = np.float32(0.5)
    end = np.float32(0.35)
    params = dict(start_threshold=0.5, end_threshold=0.35, min_speech_frames=3, min_silence_frames=3)
    detector = VadEventDetector(**params)
    below_start = float(np.nextafter(start, np.float32(-np.inf)))
    below_end = float(np.nextafter(end, np.float32(-np.inf)))
    probabilities = [below_start, start, start, start, end, below_end, below_end, below_end]
    events = [(i, event) for i, p in enumerate(probabilities) if (event := detector.feed(float(p)))]
    assert events == [(3, "SPEECH_START"), (7, "SPEECH_END")]

    detector.reset()
    for probability in [start, start]:
        assert detector.feed(float(probability)) is None
    detector.reset()
    assert detector.feed(float(start)) is None
    assert detector.feed(float(start)) is None
    assert detector.feed(float(start)) == "SPEECH_START"


def test_custom_thresholds_and_decimal_probabilities():
    detector = VadEventDetector(start_threshold=0.6, end_threshold=0.2, min_speech_frames=2, min_silence_frames=2)
    probabilities = [0.5999999, 0.6, 0.6, 0.20000001, 0.19999999, 0.19999999]
    events = [(i, event) for i, p in enumerate(probabilities) if (event := detector.feed(p))]
    assert events == [(2, "SPEECH_START"), (5, "SPEECH_END")]
