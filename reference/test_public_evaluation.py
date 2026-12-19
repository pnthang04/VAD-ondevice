import io
import struct
import wave

import numpy as np
import pytest

from build_eval_set import (
    concatenate_sentences, mix_at_snr, noise_track, read_wav, resample,
    rms, trim_sentence, write_pair,
)
from evaluate import read_labels, frame_labels
from fetch_data import download, select_noise, NOISE_CATEGORIES
from tune_eval import BASELINE, CONFIGS, select_config
from evaluate import Recording


def test_float_wav_and_pcm_pair(tmp_path):
    samples = np.array([0, 0.25, -0.5], dtype='<f4')
    fmt = struct.pack('<HHIIHH', 3, 1, 16000, 64000, 4, 32)
    chunks = b'fmt ' + struct.pack('<I', len(fmt)) + fmt
    chunks += b'data' + struct.pack('<I', samples.nbytes) + samples.tobytes()
    raw = b'RIFF' + struct.pack('<I', len(chunks) + 4) + b'WAVE' + chunks
    decoded, rate = read_wav(raw)
    np.testing.assert_array_equal(decoded, samples)
    assert rate == 16000
    write_pair(tmp_path, 'sample', np.ones(1024) * 0.25, [(0, 512)])
    with wave.open(str(tmp_path / 'sample.wav'), 'rb') as wav:
        assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)
        assert wav.getnframes() == 1024
    labels = read_labels(tmp_path / 'sample.txt', 1024 / 16000)
    np.testing.assert_array_equal(frame_labels(labels, 1024), [True, False])


def test_trim_and_deterministic_gaps():
    sentence = np.concatenate((np.zeros(1600), np.ones(3200) * 0.1, np.zeros(1600)))
    trimmed = trim_sentence(sentence)
    assert len(trimmed) == 3840
    assert rms(trimmed) == pytest.approx(0.06)
    with pytest.raises(ValueError, match='No active'):
        trim_sentence(np.zeros(320))
    readings = [trimmed, trimmed * -1, trimmed]
    clean, regions = concatenate_sentences(readings, np.random.default_rng(7))
    second, second_regions = concatenate_sentences(readings, np.random.default_rng(7))
    np.testing.assert_array_equal(clean, second)
    assert regions == second_regions
    mask = np.zeros(len(clean), dtype=bool)
    for (start, end), reading in zip(regions, readings):
        np.testing.assert_array_equal(clean[start:end], reading)
        mask[start:end] = True
    assert not np.any(clean[~mask])
    assert regions[0][0] == 16000
    assert len(clean) - regions[-1][1] == 19200


@pytest.mark.parametrize('snr_db', [20, 10, 5, 0])
def test_snr_uses_speech_regions(snr_db):
    clean = np.zeros(2000)
    clean[500:1500] = 0.06
    noise = np.linspace(-0.1, 0.1, len(clean))
    regions = [(500, 1500)]
    mixed = mix_at_snr(clean, noise, regions, snr_db)
    actual = 20 * np.log10(rms(clean[500:1500]) / rms((mixed - clean)[500:1500]))
    assert actual == pytest.approx(snr_db)
    assert np.max(np.abs(mixed)) <= 0.99
    np.testing.assert_array_equal(mix_at_snr(clean, noise, regions, None), clean)


def test_noise_track_and_resample():
    clips = [('a', np.ones(1000)), ('b', np.arange(1000) + 1.)]
    first, names = noise_track(clips, 5000, np.random.default_rng(4))
    second, other_names = noise_track(clips, 5000, np.random.default_rng(4))
    assert names == other_names
    np.testing.assert_array_equal(first, second)
    assert len(first) == 5000
    np.testing.assert_allclose(resample(np.ones(4410), 44100), 1)
    assert len(resample(np.ones(4410), 44100)) == 1600


def test_noise_selection_uses_separate_sources():
    rows = [dict(filename=f'{fold}-{category}-{source}-{take}.wav', fold=fold,
                 category=category, esc10='True', src_file=f'{fold}-{category}-{source}')
            for fold in ('1', '2') for category in NOISE_CATEGORIES
            for source in ('1', '2') for take in ('A', 'B')]
    first, second = select_noise(rows, '1'), select_noise(rows, '2')
    assert len(first) == len(second) == 8
    assert set(first).isdisjoint(second)
    assert all(name.endswith('-A.wav') for name in first + second)


def test_download_limit_and_atomic_retry(tmp_path, monkeypatch):
    destination = tmp_path / 'asset'
    monkeypatch.setattr('urllib.request.urlopen', lambda *args, **kwargs: io.BytesIO(b'abc'))
    with pytest.raises(ValueError, match='exceeds'):
        download('https://example.com', destination, 2)
    assert not destination.exists()
    assert not destination.with_suffix('.part').exists()
    download('https://example.com', destination, 3)
    assert destination.read_bytes() == b'abc'


def test_dev_selection_includes_baseline_and_valid_thresholds():
    assert BASELINE in CONFIGS
    assert all(end <= start for start, end, _ in CONFIGS)
    probs = [0.0] * 10 + [0.4] * 20 + [0.0] * 20
    truth = np.array([False] * 10 + [True] * 20 + [False] * 20)
    record = Recording(50 * 512, [(0.32, 0.96)], truth, probs)
    selected, rows = select_config([record])
    assert selected == rows[0]['config']
    assert selected[0] <= 0.4
    assert rows[0]['f1'] > next(row['f1'] for row in rows if row['config'] == BASELINE)
