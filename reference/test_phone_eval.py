import numpy as np

from evaluate import Recording
from phone_eval import ambient_scores, impulse_noise, phone_conditions, proxy_regions, reverberate, scores


def test_phone_conditions_are_reproducible_and_keep_timing():
    time = np.arange(16000) / 16000
    clean = 0.2 * np.sin(2 * np.pi * 6000 * time)
    first = phone_conditions(clean, np.random.default_rng(4))
    second = phone_conditions(clean, np.random.default_rng(4))
    for name, samples in first.items():
        np.testing.assert_array_equal(samples, second[name])
        assert len(samples) == len(clean)
    np.testing.assert_allclose(first['quiet'], clean * 0.1)
    assert np.max(np.abs(first['clipping'])) == 1
    assert np.max(np.abs(first['telephone'][256:-256])) < 0.001
    assert not np.array_equal(first['far'], phone_conditions(clean, np.random.default_rng(5))['far'])


def test_impulses_and_proxy_edges():
    noise = impulse_noise(16000, np.random.default_rng(6))
    np.testing.assert_array_equal(noise, impulse_noise(16000, np.random.default_rng(6)))
    assert not noise[:8000].any() and noise[8000:].any()
    clean = np.zeros(16000)
    clean[3200:4800] = 0.05
    clean[6400:8000] = 1
    assert proxy_regions(clean, [(0, 1)], 0.03) == [(0.18, 0.52)]
    assert proxy_regions(clean, [(0, 1)], 0.10) == [(0.38, 0.52)]


def test_false_starts_reset_between_negative_clips():
    item = Recording(6 * 512, [], np.zeros(6, dtype=bool), [0.8] * 6)
    metrics = scores([item, item], (0.5, 0.35, 10))
    assert metrics['false_starts'] == 2
    assert metrics['false_alarm_rate'] == 4 / 6
    assert metrics['false_starts_per_minute'] == 2 / (12 * 0.032 / 60)


def test_reverberation_is_causal_and_keeps_the_source_duration():
    clean = np.array([0.0, 1.0, 0.0, 0.0])
    np.testing.assert_allclose(reverberate(clean, np.array([1.0, 0.5, 0.25, 0.125])),
                               [0.0, 1.0, 0.5, 0.25], atol=1e-15)


def test_ambient_activation_has_no_false_alarm_label():
    item = Recording(6 * 512, [], np.zeros(6, dtype=bool), [0.8] * 6)
    metrics = ambient_scores([item], (0.5, 0.35, 10))
    assert 'false_alarm_rate' not in metrics
    assert metrics['starts'] == 1
    assert metrics['active_frame_fraction'] == 4 / 6
