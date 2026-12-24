import numpy as np
import pytest

torch = pytest.importorskip("torch")
pytest.importorskip("onnx")

import compare_vads as compare
import finetune


def test_network_matches_the_packaged_model():
    rng = np.random.default_rng(3)
    envelope = np.repeat(rng.random(64), 1024)
    pcm = (rng.standard_normal(65536) * envelope * 9000).clip(-32768, 32767).astype(np.int16)
    expected = compare.Silero().scores(pcm)
    with torch.no_grad():
        actual = torch.sigmoid(finetune.load()(torch.from_numpy(pcm / np.float32(32768))[None]))[0].numpy()
    np.testing.assert_allclose(actual, expected, atol=1e-4)


def test_export_keeps_interface_and_size(tmp_path):
    model = finetune.load()
    with torch.no_grad():
        model.output.bias += 1
    path = tmp_path / "candidate.onnx"
    finetune.export(model, path)
    assert abs(path.stat().st_size - compare.MODEL.stat().st_size) < 4096
    from noisy_eval import Candidate
    pcm = (np.random.default_rng(5).standard_normal(16384) * 3000).astype(np.int16)
    before, after = compare.Silero().scores(pcm), Candidate(path).scores(pcm)
    assert (after > before).all()
    finetune.export(model, path, blend=0)
    np.testing.assert_array_equal(Candidate(path).scores(pcm), before)


def test_mixer_separates_speech_from_background():
    rng = np.random.default_rng(7)
    clips = [(rng.standard_normal(48000) * 5000).astype(np.int16)]
    sounds = {kind: [(rng.standard_normal(64000) * 5000).astype(np.int16)] for kind in ("noise", "music")}
    clean, mixed = finetune.Mixer(clips, sounds, np.random.default_rng(1)).batch(32)
    assert clean.shape == mixed.shape == (32, finetune.SAMPLES)
    assert mixed.abs().max() <= 1.0001
    assert (clean.abs().amax(dim=1) == 0).any() and (clean.abs().amax(dim=1) > 0).any()


def test_excerpts_are_spread_and_skip_silence(tmp_path):
    import wave
    for name, level in (("a", 3000), ("b", 0), ("c", 3000)):
        with wave.open(str(tmp_path / f"{name}.wav"), "wb") as audio:
            audio.setparams((1, 2, 16000, 0, "NONE", ""))
            audio.writeframes(np.full(16000 * 101, level, "<i2").tobytes())
    pieces = finetune.excerpts(tmp_path, 15)
    assert len(pieces) == 10
    assert all(len(piece) == 160000 for piece in pieces)
