import wave

import pytest

from evaluate import (Recording, calculate_metrics, evaluate, find_pairs,
                      frame_labels, main, onset_delays, predict_frames, read_labels)
from vad_reference import FRAME_SIZE, SAMPLE_RATE


def test_read_labels(tmp_path):
    path = tmp_path / 'sample.txt'
    path.write_text('0.7\t0.8\n\n0.1\t0.3\tSpeech\n0.2\t0.4\n0.4\t0.5\n',
                    encoding='utf-8-sig')
    assert read_labels(path, 1.0) == [(0.1, 0.5), (0.7, 0.8)]
    path.write_text('', encoding='utf-8')
    assert read_labels(path, 1.0) == []


@pytest.mark.parametrize('line', ['0.2 0.4', '-0.1\t0.2', '0.4\t0.3',
                                  '0.3\t0.3', '0.9\t1.1', 'nan\t0.3', '0\tinf'])
def test_invalid_labels(tmp_path, line):
    path = tmp_path / 'bad.txt'
    path.write_text('\n' + line, encoding='utf-8')
    with pytest.raises(ValueError, match=r'bad\.txt:2:'):
        read_labels(path, 1.0)


def test_frame_labels_with_partial_frame():
    # Midpoints are 16, 48, and 68 ms. Region ends are exclusive.
    segments = [(0.016, 0.048), (0.066, 0.070)]
    assert frame_labels(segments, FRAME_SIZE * 2 + 128).tolist() == [True, False, True]


def test_metrics_by_hand():
    # TP=2, FP=2, FN=1, TN=2.
    metrics = calculate_metrics([1, 1, 1, 0, 0, 0, 0], [1, 0, 1, 1, 0, 0, 1])
    assert metrics == pytest.approx({
        'precision': 1 / 2,
        'recall': 2 / 3,
        'f1': 4 / 7,
        'false_alarm_rate': 2 / 4,
        'miss_rate': 1 / 3,
    })


def test_metrics_without_positive_frames():
    assert calculate_metrics([0, 0], [0, 0]) == {
        'precision': None, 'recall': None, 'f1': None,
        'false_alarm_rate': 0.0, 'miss_rate': None,
    }
    assert calculate_metrics([1, 1], [0, 0]) == {
        'precision': None, 'recall': 0.0, 'f1': 0.0,
        'false_alarm_rate': None, 'miss_rate': 1.0,
    }


def test_onset_delays_by_hand():
    # Speech decisions begin at 96 and 224 ms, with silence in between.
    predictions = [0, 0, 1, 1, 0, 0, 1, 1, 0]
    segments = [(0.010, 0.100), (0.110, 0.120), (0.160, 0.200), (0.210, 0.240)]
    delays = onset_delays(segments, predictions, FRAME_SIZE * len(predictions))
    assert delays[:2] == pytest.approx([86.0, 0.0])
    assert delays[2] is None
    assert delays[3] == pytest.approx(14.0)


def test_hysteresis_and_detection_time():
    predictions = predict_frames([0.7, 0.7, 0.7, 0.2, 0.2], 0.5, 0.35, 2)
    assert predictions.tolist() == [False, False, True, True, False]
    assert onset_delays([(0.0, 0.12)], predictions, 5 * FRAME_SIZE) == pytest.approx([96.0])
    assert onset_delays([(0.0, 0.096)], predictions, 5 * FRAME_SIZE) == [None]


def test_evaluate_aggregates_frames_and_resets_detector():
    segments_a = [(0.0, 0.110)]
    segments_b = [(0.100, 0.128)]
    samples_a = 5 * FRAME_SIZE
    samples_b = 4 * FRAME_SIZE
    recording_a = Recording(samples_a, segments_a, frame_labels(segments_a, samples_a),
                            [0.9, 0.9, 0.9, 0.1, 0.1])
    recording_b = Recording(samples_b, segments_b, frame_labels(segments_b, samples_b),
                            [0.9, 0.9, 0.9, 0.9])
    # B ends in speech; A must start with a fresh detector.
    # Pooled TP=2, FP=1, FN=2, TN=4. Onset delays are 0 and 96 ms.
    metrics = evaluate([recording_b, recording_a], 0.5, 0.35, 1)
    assert metrics == pytest.approx({
        'precision': 2 / 3, 'recall': 1 / 2, 'f1': 4 / 7,
        'false_alarm_rate': 1 / 5, 'miss_rate': 1 / 2,
        'mean_delay_ms': 48.0, 'detected_segments': 2, 'total_segments': 2,
    })


def test_missing_pairs(tmp_path):
    with pytest.raises(ValueError, match='no evaluation performed'):
        find_pairs(tmp_path)
    (tmp_path / 'missing.wav').touch()
    with pytest.raises(ValueError, match='missing'):
        find_pairs(tmp_path)


def test_cli_real_model(tmp_path, capsys):
    pytest.importorskip('onnxruntime')
    # Synthetic silence with an artificial label exercises the pipeline only.
    with wave.open(str(tmp_path / 'sample.wav'), 'wb') as wav:
        wav.setparams((1, 2, SAMPLE_RATE, 0, 'NONE', 'not compressed'))
        wav.writeframes(bytes((FRAME_SIZE * 5 + 128) * 2))
    (tmp_path / 'sample.txt').write_text('0.032\t0.128\n', encoding='utf-8')
    main([str(tmp_path), '--start-thresholds', '0.5', '0.6',
          '--end-thresholds', '0.35', '--min-silence-ms', '100', '320'])
    lines = capsys.readouterr().out.splitlines()
    assert 'Files: 1 | Frames: 6' in lines[0]
    rows = [line.split() for line in lines[3:]]
    assert [row[:3] for row in rows] == [
        ['0.5', '0.35', '128'], ['0.5', '0.35', '320'],
        ['0.6', '0.35', '128'], ['0.6', '0.35', '320'],
    ]
    assert all(row[-1].endswith('/1') for row in rows)
