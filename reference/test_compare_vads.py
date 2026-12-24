import numpy as np
import pytest

import compare_vads as compare
from evaluate import predict_frames


def test_hysteresis_matches_the_reference_detector():
    values = np.random.default_rng(4).random(4000).astype(np.float32)
    for config in (compare.DEFAULT, (0.8, 0.65, 3, 4), (0.5, 0.35, 3, 1)):
        expected = predict_frames(values, config[0], config[1], config[3])
        np.testing.assert_array_equal(compare.hysteresis(values, config), expected)


def test_grid_uses_the_frame_covering_each_bin():
    np.testing.assert_array_equal(compare.to_grid([1, 2], 512, 800), [1, 1, 1, 2, 2])
    np.testing.assert_array_equal(compare.to_grid([1, 2, 3, 4, 5], 160, 800), [1, 2, 3, 4, 5])
    np.testing.assert_array_equal(compare.grid_labels([(0.01, 0.03)], 800), [0, 1, 1, 0, 0])


def test_auc_handles_order_and_ties():
    truth = np.array([False, False, True, True])
    assert compare.auc(np.array([0.1, 0.2, 0.3, 0.4]), truth) == 1
    assert compare.auc(np.array([0.4, 0.3, 0.2, 0.1]), truth) == 0
    assert compare.auc(np.full(4, 0.5), truth) == 0.5
    assert compare.auc(np.zeros(4), np.zeros(4, bool)) is None


def test_auc_does_not_overflow_on_long_recordings():
    truth = np.arange(200_000) % 2 == 1
    assert compare.auc(truth.astype(np.float32), truth) == 1


def test_rates_and_preset_change():
    before, after = np.array([90., 6, 10, 4]), np.array([80., 2, 20, 8])
    assert compare.rates(before) == pytest.approx(dict(f1=180 / 196, miss=0.1, far=0.6))
    assert compare.difference(np.array([[before, after]]), "far") == pytest.approx(-0.4)


def test_dev_error_weights_datasets_equally_and_ignores_the_test_set():
    good, bad = np.array([10., 0, 0, 10]), np.array([0., 10, 10, 0])
    rows = [("indic", [good]), ("indic", [good]), ("vox", [good]), ("ami", [bad]), ("viyt", [bad])]
    assert compare.dev_error(rows, 0) == pytest.approx(1 / 3)


def test_utterance_coverage_counts_speech_outside_the_delivered_audio():
    # Two isolated speech frames never start a turn; the later run is delivered with padding.
    probabilities = np.array([1, 1] + [0] * 60 + [1] * 10 + [0] * 50, np.float32)
    samples = len(probabilities) * compare.Silero.hop
    truth = compare.to_grid(probabilities > 0.5, compare.Silero.hop, samples)
    result = compare.coverage([("viyt", probabilities, truth, samples)], (0.5, 0.35, 3))["viyt"]
    assert result["utterances"] == 1
    assert result["speech_lost"] == pytest.approx(2 / 12, abs=0.02)


def test_mislabelled_video_only_counts_towards_the_published_labels():
    assert compare.groups("viyt", "vi_050") == [compare.ORIGINAL]
    assert compare.groups("viyt", "vi_000") == ["viyt", compare.ORIGINAL]
    assert compare.groups("ami", "vi_050") == ["ami"]


def test_false_alarms_use_the_same_durations_for_every_frame_size():
    for hop in (160, 256, 512):
        values = np.zeros(round(4 * 16000 / hop))
        values[round(16000 / hop):round(2 * 16000 / hop)] = 1
        values[round(3 * 16000 / hop):round(3.05 * 16000 / hop)] = 1
        starts, active = compare.false_alarms(values, hop)
        assert starts == 1
        assert active == pytest.approx(1 + 0.32 - 0.096, abs=0.05)


def test_alarm_rates_pool_files_from_the_same_source():
    rates = compare.alarm_rates([("a", 1, 2, 1800), ("a", 1, 2, 1800), ("b", 0, 0, 3600)])
    assert rates["sources"] == 2
    assert rates["alarms_per_hour"] == pytest.approx(1)
    assert rates["active"] == pytest.approx(4 / 7200)


def test_nonspeech_splits_are_disjoint_by_source():
    import json
    items = json.loads(compare.NONSPEECH.read_text()).values()
    owners = {}
    for item in items:
        assert owners.setdefault(item["group"], item["split"]) == item["split"]


def test_firered_filters_cover_the_band_and_silence_is_finite():
    import firered
    filters = firered.mel_filters()
    assert filters.shape == (257, 80) and filters.min() == 0 and filters.max() <= 1
    assert (filters.sum(axis=0) > 0).all()
    assert np.isfinite(firered.filter_banks(np.zeros(1600, np.int16), filters)).all()


def test_default_preset_is_part_of_the_search():
    assert compare.DEFAULT in compare.configurations()
