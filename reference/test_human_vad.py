import json

import numpy as np
import pytest

import fetch_human_vad
from evaluate_human_vad import collar_mask, merge_segments, read_intervals
from fetch_human_vad import INDIC, REVISIONS, row_payload


def test_rttm_union(tmp_path):
    path = tmp_path / "x.rttm"
    path.write_text("SPEAKER x 1 0.2 0.4 <NA> <NA> A <NA> <NA>\n"
                    "SPEAKER x 1 0.5 0.3 <NA> <NA> B <NA> <NA>\n"
                    "SPEAKER x 1 1.0 0.2 <NA> <NA> A <NA> <NA>\n")
    assert np.allclose(read_intervals([path], "vox", "x", 2),
                       [(0.2, 0.8), (1, 1.2)])
    with pytest.raises(ValueError):
        read_intervals([path], "vox", "wrong", 2)


def test_viyt_and_indic(tmp_path):
    path = tmp_path / "labels.json"
    path.write_text('{"timestamps_start":[0,0.4],"timestamps_end":[0.5,1],'
                    '"speaker":["A","B"]}')
    assert read_intervals([path], "viyt", "x", 1) == [(0, 1)]
    path.write_text('{"timestamps_start":[0],"timestamps_end":[],"speaker":["A"]}')
    with pytest.raises(ValueError):
        read_intervals([path], "viyt", "x", 1)
    path.write_text('{"segments":[[0.2,0.5],[0.4,0.6]]}')
    assert read_intervals([path], "indic", "x", 1) == [(0.2, 0.6)]


def test_ami(tmp_path):
    path = tmp_path / "segments.xml"
    path.write_text('<root><segment transcriber_start="0.1" transcriber_end="0.3"/>'
                    '<segment transcriber_start="0.3" transcriber_end="0.7"/></root>')
    assert read_intervals([path], "ami", "x", 1) == [(0.1, 0.7)]


@pytest.mark.parametrize("region", [(-0.1, 0.5), (0.5, 0.5), (0.1, 1.01),
                                    (float("nan"), 0.5)])
def test_bad_timing(region):
    with pytest.raises(ValueError):
        merge_segments([region], 1)


def test_collar_uses_union_and_actual_final_midpoint():
    segments = merge_segments([(0, 0.05), (0.03, 0.08)], 0.09)
    assert collar_mask(segments, 1440, 0).tolist() == [True, True, True]
    assert collar_mask(segments, 1440, 0.01).tolist() == [True, True, False]


def test_vox_roundoff_at_eof(tmp_path):
    path = tmp_path / "x.rttm"
    path.write_text("SPEAKER x 1 0.2 0.89 <NA> <NA> A <NA> <NA>\n")
    assert read_intervals([path], "vox", "x", 1) == [(0.2, 1)]
    path.write_text("SPEAKER x 1 0.2 0.91 <NA> <NA> A <NA> <NA>\n")
    with pytest.raises(ValueError):
        read_intervals([path], "vox", "x", 1)


def test_indic_standalone_non_speech_tags():
    item = {"truncated_cells": [], "row": {
        "audio": [{"src": f"https://datasets-server.huggingface.co/a/{REVISIONS[INDIC]}/file.wav"}],
        "recording_id": "a", "sample_id": "b", "language": "Hindi",
        "dataset_type": "Near field", "num_segments": 4,
        "annotated_transcript": [
            {"start_time": 0, "end_time": 1, "transcript": "<noise>"},
            {"start_time": 1, "end_time": 2, "transcript": "<unintelligible>"},
            {"start_time": 2, "end_time": 3, "transcript": "<background_speech>"},
            {"start_time": 3, "end_time": 4, "transcript": "word <laughter>"},
        ],
    }}
    _, _, payload = row_payload(INDIC, item)
    labels = json.loads(payload)
    assert labels["segments"] == [[1, 2], [2, 3], [3, 4]]
    assert labels["excluded_non_speech_segments"] == 1


def test_failed_downloads_are_retried_and_lasting_failures_are_reported(monkeypatch, tmp_path):
    calls = []

    def fetch(entry, root):
        calls.append(entry["name"])
        if entry["name"] == "gone" or (entry["name"] == "flaky" and calls.count("flaky") < 3):
            raise OSError("connection reset")
        return entry

    monkeypatch.setattr(fetch_human_vad, "fetch_record", fetch)
    entries = [{"name": name} for name in ("good", "flaky", "gone")]
    successful, failures = fetch_human_vad.fetch_all(entries, tmp_path, attempts=4, wait=0)
    assert [entry["name"] for entry in successful] == ["good", "flaky"]
    assert failures == ["gone"]
    assert (calls.count("good"), calls.count("flaky"), calls.count("gone")) == (1, 3, 4)
