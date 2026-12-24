import json

import numpy as np
import pytest

import audit_labels
import noisy_eval as noisy


def test_scored_ignores_boundaries_and_labelling_errors():
    truth = np.zeros(400, bool)
    truth[100:200] = True
    keep = noisy.scored(truth, [(3, 3.5)])
    assert not keep[80:120].any() and not keep[180:220].any()
    assert keep[:79].all() and keep[121:179].all() and keep[221:300].all()
    assert not keep[300:370].any() and keep[370:].all()


def test_mix_reaches_the_requested_ratio_over_speech_only():
    truth = np.r_[np.ones(100, bool), np.zeros(100, bool)]
    speech = np.r_[np.full(16000, 0.1), np.zeros(16000)]
    noise = np.random.default_rng(1).standard_normal(32000)
    noise /= np.sqrt(np.mean(noise ** 2))
    added = noisy.mix(speech, truth, noise, 10) - speech
    assert 20 * np.log10(0.1 / np.sqrt(np.mean(added ** 2))) == pytest.approx(10, abs=0.01)


def test_matched_threshold_keeps_false_alarms_at_the_target():
    values = np.arange(100, dtype=np.float32) / 100
    rows = [("a", ("clean", None), np.zeros(100, bool), {"x": values})]
    threshold = noisy.matched_threshold(rows, "x", 0.05)
    assert np.mean(values >= threshold) == pytest.approx(0.05)


def test_gaps_skip_short_pauses_and_include_both_ends():
    assert list(audit_labels.gaps([(3, 4), (5, 6), (3.5, 4.5)], 9)) == [(0.0, 3), (6, 9)]


def test_development_and_test_videos_are_disjoint():
    dev, test = ({e["name"] for e in json.loads(noisy.MANIFESTS[s].read_text()) if e["dataset"] == "viyt"}
                 for s in ("dev", "test"))
    assert len(dev) == 20 and len(test) == 80 and not dev & test


def test_firered_features_match_the_official_library():
    knf = pytest.importorskip("kaldi_native_fbank")
    import firered
    options = knf.FbankOptions()
    options.frame_opts.samp_freq = 16000
    options.frame_opts.dither = 0
    options.frame_opts.snip_edges = True
    options.mel_opts.num_bins = 80
    pcm = (np.random.default_rng(2).standard_normal(16000) * np.linspace(5, 6000, 16000)).astype(np.int16)
    official = knf.OnlineFbank(options)
    official.accept_waveform(16000, pcm.astype(np.float32).tolist())
    expected = np.stack([official.get_frame(i) for i in range(official.num_frames_ready)])
    np.testing.assert_allclose(firered.filter_banks(pcm, firered.mel_filters()), expected, atol=2e-3)
