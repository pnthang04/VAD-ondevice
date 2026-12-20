"""Offline endpoint classification and a simulated VAD-gated silence replay."""
import hashlib
import json
import platform
import subprocess
import time
from collections import defaultdict
from pathlib import Path

import numpy as np
import onnxruntime as ort
import imageio_ffmpeg

from build_eval_set import sample_sentences
from fetch_smart_turn import ROOT
from phone_eval import EvaluationModel
from smart_turn import SmartTurn, features
from vad_reference import FRAME_SIZE, SAMPLE_RATE

SEED = 20261220
DEADLINE = 800
HORIZON = 1600
BASELINES = (160, 320, 480, 640, 800, 960, 1280)
THRESHOLDS = np.arange(.1, 1., .1).round(2)


def hash_int(s):
    return int(hashlib.sha256(s.encode()).hexdigest()[:16], 16)


def official_samples():
    for path in sorted(ROOT.glob('page-*.json')):
        for row in json.loads(path.read_text(encoding='utf-8')):
            filename = ROOT / (row['id'] + '.flac')
            if hashlib.sha256(filename.read_bytes()).hexdigest() != row['sha256']:
                raise ValueError(f'Hash mismatch: {filename}')
            split = 'dev' if hash_int(row['id']) % 10 < 3 else 'test'
            yield split, row['id'], row['endpoint_bool'], filename, 'pipecat', row['dataset']


def decode(path):
    raw = subprocess.check_output([imageio_ffmpeg.get_ffmpeg_exe(), '-v', 'error', '-i',
                                   str(path), '-ac', '1', '-ar', '16000', '-f', 'f32le', '-'])
    return np.clip(np.frombuffer(raw, dtype='<f4'), -1, 1)


def fleurs_samples(split):
    archive = ROOT.parent / 'public/fleurs' / f'{split}.tar.gz'
    rng = np.random.default_rng(SEED + (split == 'test'))
    for name, audio in sample_sentences(archive, 30 if split == 'dev' else 60, rng):
        audio = np.clip(audio, -1, 1).astype(np.float32)
        # Find a low-energy cut in the middle 30% of the read sentence.
        blocks = audio[:len(audio)//160*160].reshape(-1, 160)
        low, high = int(len(blocks)*.35), int(len(blocks)*.65)
        cut = (low + np.argmin(np.mean(blocks[low:high]**2, axis=1)) + 1)*160
        yield split, name, True, audio, 'fleurs', 'read'
        yield split, name, False, audio[:cut], 'fleurs', 'read'


def score(model, audio, timings):
    cpu_start = time.process_time()
    wall_start = time.perf_counter()
    feature = features(audio)
    feature_end = time.perf_counter()
    inference_start = time.process_time()
    probability = model.session.run(None, {'input_features': feature})[0].item()
    timings.append([1000*(feature_end-wall_start), 1000*(time.perf_counter()-feature_end),
                    1000*(time.process_time()-cpu_start), 1000*(time.process_time()-inference_start)])
    return probability


def replay(sample, model, vad, timings):
    split, group, truth, source, dataset, subset = sample
    audio = decode(source) if isinstance(source, Path) else source
    raw_probability = score(model, audio, timings)
    gap = HORIZON if truth else (320,480,640,800,960,1280)[hash_int(group) % 6]
    # Align the clip boundary to a full VAD frame; at most 31.94 ms extra silence.
    padded = np.pad(audio, (0, -len(audio)%FRAME_SIZE + gap*SAMPLE_RATE//1000))
    boundary = (len(audio)+FRAME_SIZE-1)//FRAME_SIZE
    vad.reset()
    seen = False
    speech_run = silence_run = 0
    baselines = {str(ms): None for ms in BASELINES}
    candidates = []
    next_check = 0
    for index, frame in enumerate(padded.reshape(-1, FRAME_SIZE), 1):
        probability = vad.process_frame(frame)
        speech_run = speech_run + 1 if probability >= .5 else 0
        silence_run = silence_run + 1 if probability < .35 else 0
        if speech_run >= 3:
            seen = True
        if index < boundary or not seen:
            continue
        elapsed = (index-boundary)*32
        # At the hypothetical resumption instant, stop observing negatives.
        if not truth and elapsed >= gap:
            break
        for ms in BASELINES:
            if baselines[str(ms)] is None and silence_run*32 >= ms:
                baselines[str(ms)] = elapsed
        if silence_run >= 10 and elapsed >= next_check:
            candidates.append([elapsed, score(model, padded[:index*FRAME_SIZE], timings)])
            next_check = elapsed + 160
    return dict(split=split, group=group, truth=truth, source=dataset, subset=subset,
                raw_probability=raw_probability, gap_ms=gap, baselines=baselines,
                candidates=candidates, vad_seen=seen)


def decisions(records, method, threshold=None):
    if method == 'raw':
        return [0 if row['raw_probability'] > threshold else None for row in records]
    if method == 'smart':
        return [next((ms for ms, prob in row['candidates'] if prob > threshold), None) for row in records]
    return [row['baselines'][method] for row in records]


def metrics(truth, delays):
    pred = np.isfinite(delays)
    tp = np.count_nonzero(truth & pred)
    fp = np.count_nonzero(~truth & pred)
    fn = np.count_nonzero(truth & ~pred)
    tn = np.count_nonzero(~truth & ~pred)
    def div(a,b):
        return float(a/b) if b else None
    hit = delays[truth & pred]
    return dict(accuracy=div(tp+tn,len(truth)), precision=div(tp,tp+fp), recall=div(tp,tp+fn),
                f1=div(2*tp,2*tp+fp+fn), false_cut=div(fp,fp+tn),
                too_late=div(np.count_nonzero(truth & (delays>DEADLINE)),tp+fn),
                tp=int(tp), fp=int(fp), fn=int(fn), tn=int(tn),
                p50_ms=float(np.median(hit)) if len(hit) else None,
                p95_ms=float(np.percentile(hit,95)) if len(hit) else None)


def arrays(records, method, threshold=None):
    return np.asarray([row['truth'] for row in records], bool), np.asarray([
        np.inf if value is None else value for value in decisions(records, method, threshold)])


def report(records, method, threshold=None):
    truth, delays = arrays(records, method, threshold)
    result = metrics(truth, delays)
    groups = defaultdict(list)
    for i, row in enumerate(records):
        groups[row['group']].append(i)
    group_indices = list(groups.values())
    rng = np.random.default_rng(SEED)
    draws = defaultdict(list)
    for indices in rng.integers(len(groups), size=(2000,len(groups))):
        sample = np.concatenate([group_indices[i] for i in indices])
        for key, value in metrics(truth[sample], delays[sample]).items():
            if value is not None:
                draws[key].append(value)
    result['ci95'] = {key: np.percentile(values,[2.5,97.5]).tolist() for key,values in draws.items()}
    if method == 'raw':
        for key in ('too_late','p50_ms','p95_ms'):
            result.pop(key); result['ci95'].pop(key,None)
    return result


def choose(records, method):
    def rank(threshold):
        result = metrics(*arrays(records, method, threshold))
        return result['f1'], -result['false_cut'], threshold
    return float(max(THRESHOLDS, key=rank))


def choose_baseline(records):
    # Use the same endpoint F1 / false-cut ranking as for Smart Turn.
    def rank(ms):
        result = metrics(*arrays(records, str(ms)))
        return result['f1'], -result['false_cut'], -ms
    return max(BASELINES, key=rank)


def main():
    model, vad = SmartTurn(), EvaluationModel()
    model.predict(np.zeros(SAMPLE_RATE,np.float32))
    official = list(official_samples())
    results, timings = {}, []
    for split in ('dev','test'):
        records = []
        samples = [x for x in official if x[0] == split] + list(fleurs_samples(split))
        for sample in samples:
            records.append(replay(sample,model,vad,timings))
        results[split] = records
        print(split, len(records), flush=True)
        if split == 'dev':
            threshold = choose(records,'smart')
            raw_threshold = choose([r for r in records if r['source']=='pipecat'],'raw')
            baseline = choose_baseline(records)
            print('locked thresholds',threshold,raw_threshold,baseline,flush=True)
    reports = {}
    for source in ('pipecat','fleurs','all'):
        records = [r for r in results['test'] if source=='all' or r['source']==source]
        reports[source] = {method: report(records,method,threshold if method=='smart' else None)
                           for method in ['smart']+[str(ms) for ms in BASELINES]}
        reports[source]['raw'] = report(records,'raw',raw_threshold)
        reports[source]['raw_0.5'] = report(records,'raw',.5)
    payload = dict(threshold=threshold,raw_threshold=raw_threshold,baseline_ms=baseline,records=results,reports=reports,
                   timing=dict(calls=len(timings), columns=['features_wall','onnx_wall','total_cpu','onnx_cpu'],
                               percentiles_ms=np.percentile(timings,[50,95],axis=0).tolist()),
                   python=platform.python_version(),numpy=np.__version__,ort=ort.__version__,cpu=platform.processor())
    (ROOT/'results.json').write_text(json.dumps(payload,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in payload.items() if k!='records'},indent=2))


if __name__ == '__main__':
    main()
