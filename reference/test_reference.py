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
