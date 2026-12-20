"""Offline evaluation of fixed Silero configurations, with recording-level uncertainty."""
import argparse
import json
import struct
import wave
from collections import defaultdict
from itertools import chain
from pathlib import Path

import numpy as np

from build_eval_set import read_wav, SNRS
from evaluate import frame_labels, frame_end_times, predict_frames, read_labels, find_pairs
from evaluate_human_vad import CONFIGS, check_file, read_intervals
from fetch_human_vad import ROOT, MANIFEST
from fetch_data import PUBLIC, sha256
from phone_eval import EvaluationModel
from vad_reference import FRAME_SIZE as FRAME, SAMPLE_RATE as RATE

SEED = 20261220
REPLICATES = 1000


def runs(mask):
    edges = np.flatnonzero(np.diff(np.r_[False, mask, False]))
    return edges.reshape(-1, 2)


def infer(model, audio):
    model.reset()
    padded = np.pad(audio.astype(np.float32), (0, -len(audio) % FRAME))
    return np.array([model.process_frame(frame) for frame in padded.reshape(-1, FRAME)],
                    dtype=np.float32)


def frame_energy(audio):
    padded = np.pad(audio, (0, -len(audio) % FRAME))
    lengths = np.minimum(FRAME, len(audio) - np.arange(0, len(audio), FRAME))
    return np.sqrt(np.sum(padded.reshape(-1, FRAME)**2, axis=1) / lengths)


def dbfs(rms):
    return 20 * np.log10(np.maximum(rms, 1e-6))


def segment_stats(segments, pred, samples):
    # State changes at the frame end; clip open predictions at EOF.
    ends = frame_end_times(samples)
    speech = [(ends[a], ends[b] if b < len(ends) else ends[-1]) for a, b in runs(pred)]
    speech = [(a, b) for a, b in speech if b > a]
    onset, offset, prefix = [], [], []
    false_events = len(speech)
    matched = set()
    for a, b in segments:
        hits = [(i, start, end) for i, (start, end) in enumerate(speech)
                if start < b and end > a]
        if hits:
            matched.update(i for i, _, _ in hits)
            onset.append((hits[0][1] - a) * 1000)
            # EOF is a clip boundary, not an observed SPEECH_END callback.
            if hits[-1][2] < ends[-1]:
                offset.append((hits[-1][2] - b) * 1000)
            prefix.append(max(0, hits[0][1] - a) * 1000)
        else:
            prefix.append((b - a) * 1000)
    return dict(detected=len(onset), total=len(segments), false_events=false_events-len(matched),
                onset=onset, offset=offset, prefix=prefix)


def counts(truth, pred):
    return [int(np.count_nonzero(mask)) for mask in
            (truth & pred, ~truth & pred, truth & ~pred, ~truth & ~pred)]


def record_stats(segments, truth, pred, samples):
    return dict(counts=counts(truth, pred), seconds=samples/RATE,
                **segment_stats(segments, pred, samples))


def ratio(a, b):
    return float(a/b) if b else None


def summarize(records):
    tp, fp, fn, tn = np.sum([r['counts'] for r in records], axis=0)
    sums = {k: sum(r[k] for r in records) for k in ('detected', 'total', 'false_events', 'seconds')}
    out = dict(f1=ratio(2*tp, 2*tp+fp+fn), miss=ratio(fn, tp+fn), far=ratio(fp, fp+tn),
               non_speech_min=float((fp+tn)*.032/60), segment_recall=ratio(sums['detected'], sums['total']),
               false_events_per_min=ratio(sums['false_events']*60, sums['seconds']),
               **sums)
    for key in ('onset', 'offset', 'prefix'):
        values = np.concatenate([r[key] for r in records])
        out[key+'_n'] = len(values)
        out[key+'_median_ms'], out[key+'_p95_ms'] = (np.percentile(values, [50,95]).tolist()
                                                     if len(values) else [None, None])
        if key == 'prefix':
            out['prefix_affected'] = ratio(np.count_nonzero(values > 0), len(values))
    return out


def bootstrap(records):
    point = summarize(records)
    rng = np.random.default_rng(SEED)
    keys = ['f1','miss','far','segment_recall','false_events_per_min','prefix_affected'] + [
        k+'_'+q+'_ms' for k in ('onset','offset','prefix') for q in ('median','p95')]
    draws = {key: [] for key in keys}
    for indices in rng.integers(len(records), size=(REPLICATES, len(records))):
        result = summarize([records[i] for i in indices])
        for key in keys:
            if result[key] is not None:
                draws[key].append(result[key])
    return dict(**point, ci95={k: np.percentile(v, [2.5,97.5]).tolist() if v else None
                              for k,v in draws.items()}, ci_valid={k:len(v) for k,v in draws.items()})


def gap_features(segments, samples):
    ends = frame_end_times(samples)
    mids = (np.r_[0, ends[:-1]] + ends)/2
    duration = samples/RATE
    length = np.zeros(len(mids))
    distance = np.full(len(mids), np.inf)
    previous = 0
    for a, b in segments + [(duration, duration)]:
        mask = (mids >= previous) & (mids < a)
        length[mask] = a - previous
        # Only actual speech boundaries, not the recording endpoints.
        if previous > 0:
            distance[mask] = mids[mask] - previous
        if a < duration:
            distance[mask] = np.minimum(distance[mask], a - mids[mask])
        previous = b
    return length, distance


def diagnose(segments, truth, probabilities, pred, energy, samples, config, name):
    start, end, _ = config
    length, distance = gap_features(segments, samples)
    fp = ~truth & pred
    fast = predict_frames(probabilities, start, end, 1)
    low = probabilities < np.float32(end)
    rows = []
    gap_bins = np.where(length < .320, 0, np.where(length <= 1, 1, 2))
    dist_bins = np.digitize(distance, [.096, .250, .500, 1.0])
    for g in range(3):
        for d in range(5):
            mask = ~truth & (gap_bins == g) & (dist_bins == d)
            wrong = mask & fp
            rows.append([g,d,int(mask.sum()),int(wrong.sum()),int((wrong & low).sum()),
                         int((wrong & ~low & (probabilities < np.float32(start))).sum()),
                         int((wrong & (probabilities >= np.float32(start))).sum()),
                         int((wrong & ~fast).sum())])
    ends = frame_end_times(samples)
    longest = [dict(file=name, start_s=float(0 if a==0 else ends[a-1]),
                    duration_s=float(ends[b-1]-(0 if a==0 else ends[a-1]))) for a,b in runs(fp)]
    shifts = {}
    for shift in (-2,-1,-.5,-.25,0,.25,.5,1,2):
        moved = [(max(0,a+shift),min(samples/RATE,b+shift)) for a,b in segments]
        moved = [(a,b) for a,b in moved if a<b]
        shifted = frame_labels(moved, samples)
        shifts[str(shift)] = counts(shifted,pred)
    return dict(rows=rows, longest=longest, shifts=shifts,
                energy=dict(speech=dbfs(energy[truth]), non_speech=dbfs(energy[~truth]),
                            fp=dbfs(energy[fp]), tn=dbfs(energy[~truth & ~pred])))


def aggregate_diagnostics(items):
    rows = np.sum([x['rows'] for x in items], axis=0)
    rows[:, :2] = np.array(items[0]['rows'])[:, :2]
    energy = {}
    for k in items[0]['energy']:
        values = np.concatenate([x['energy'][k] for x in items])
        energy[k] = dict(n=len(values), percentiles_dbfs=np.percentile(values,[10,50,90]).tolist(),
                         below_minus60=ratio(np.count_nonzero(values < -60),len(values))) if len(values) else None
    return dict(rows=rows.tolist(), energy=energy,
                longest=sorted([r for x in items for r in x['longest']],
                               key=lambda r:-r['duration_s'])[:20],
                shifts={k:np.sum([x['shifts'][k] for x in items],axis=0).tolist() for k in items[0]['shifts']})


def android_fir(pcm, rate):
    """Equivalent time-indexed convolution to Kotlin PolyphaseFir at 44.1/48 kHz."""
    half = (rate*3+1999)//2000
    phases = 1 if rate % RATE == 0 else 160
    x = np.arange(2*half+2)[None,:] - half - np.arange(phases+1)[:,None]/phases
    cutoff = 7000/rate
    taps = np.where(abs(x)<=half, (0.42+0.5*np.cos(np.pi*x/half)+0.08*np.cos(2*np.pi*x/half))
                    *2*cutoff*np.sinc(2*cutoff*x), 0)
    taps /= taps.sum(axis=1,keepdims=True)
    # After integer lag is removed Kotlin reads ceil(output time) backwards.
    # Zero history and ceil output count implement the same EOF policy.
    count = (len(pcm)*RATE+rate-1)//rate
    output = np.empty(count,dtype=np.float32)
    history = np.pad(pcm,(taps.shape[1],1))
    offsets = np.arange(taps.shape[1])
    for first in range(0,count,8192):
        time = np.arange(first,min(first+8192,count),dtype=np.int64)*rate
        # Kotlin looks backwards from ceil(output time); fraction is ceil-time.
        index = (time+RATE-1)//RATE
        phase_index = ((-time)%RATE)*phases//RATE
        values = history[index[:,None]+taps.shape[1]-offsets]
        output[first:first+len(time)] = np.clip(np.einsum('ij,ij->i', values,taps[phase_index])/32768,-1,1)
    return output


def replay(audio, rate):
    n = len(audio)*rate//RATE
    positions = np.arange(n,dtype=np.float64)*RATE/rate
    pcm = np.rint(np.clip(np.interp(positions,np.arange(len(audio)),audio),-1,32767/32768)*32768).astype(np.int16)
    return android_fir(pcm,rate)


def human_pairs():
    for entry in json.loads(MANIFEST.read_text(encoding='utf-8')):
        group,name = entry['dataset'],entry['name']
        folder = ROOT/group
        wav = folder/f'{name}.wav'
        check_file(wav,entry['audio'])
        paths = ([folder/f'{name}.json'] if 'row' in entry else
                 [folder/f'{name}.{i}{Path(label).suffix}' for i,label in enumerate(entry['label_paths'])])
        for path, info in zip(paths,entry['labels'],strict=True):
            check_file(path,info)
        audio,rate = read_wav(wav.read_bytes())
        assert rate == RATE
        segments = read_intervals(paths,group,name,len(audio)/RATE)
        if group == 'viyt':
            try:
                with wave.open(str(wav),'rb') as source:
                    assert source.getframerate()==RATE and source.getnchannels()==1 and source.getsampwidth()==2
                    independent = np.frombuffer(source.readframes(source.getnframes()),dtype='<i2')/32768
            except wave.Error:
                # Python 3.12 wave supports PCM only. Read float WAV through an
                # independent streaming chunk traversal and verify block alignment.
                with wav.open('rb') as source:
                    assert source.read(12)[8:] == b'WAVE'
                    fmt = None
                    while header := source.read(8):
                        tag, size = struct.unpack('<4sI',header)
                        chunk = source.read(size)
                        source.read(size % 2)
                        if tag == b'fmt ':
                            fmt = struct.unpack_from('<HHIIHH',chunk)
                        if tag == b'data':
                            assert fmt == (3,1,RATE,RATE*4,4,32)
                            independent = np.frombuffer(chunk,dtype='<f4').astype(float)
                            break
            np.testing.assert_array_equal(audio,independent)
            raw = json.loads(paths[0].read_text(encoding='utf-8'))
            mids = (np.arange(0,len(audio),FRAME)+np.minimum(np.arange(0,len(audio),FRAME)+FRAME,len(audio)))/(2*RATE)
            direct = np.zeros(len(mids),bool)
            for a,b in zip(raw['timestamps_start'],raw['timestamps_end']):
                direct |= (mids>=a)&(mids<b)
            np.testing.assert_array_equal(direct,frame_labels(segments,len(audio)))
        yield group,wav,audio,segments


def fleurs_pairs(split):
    for condition in SNRS:
        for wav,label in find_pairs(PUBLIC/'eval'/split/condition):
            audio,rate = read_wav(wav.read_bytes())
            assert rate == RATE
            yield condition,wav,audio,read_labels(label,len(audio)/RATE)


def evaluate_manual(model, labels_directory, audio_directory):
    """Score corrected TXT labels, with original WAVs optionally in another folder."""
    records = defaultdict(list)
    labels = sorted(labels_directory.glob('*.txt'))
    if not labels:
        raise ValueError('No TXT labels found')
    for label in labels:
        wav = audio_directory / (label.stem + '.wav')
        audio, rate = read_wav(wav.read_bytes())
        if rate != RATE:
            raise ValueError(f'Expected 16 kHz: {wav}')
        segments = read_labels(label, len(audio)/RATE)
        truth = frame_labels(segments, len(audio))
        probabilities = infer(model, np.clip(audio, -1, 1))
        for name, config in zip('AB', CONFIGS):
            pred = predict_frames(probabilities, *config)
            records[name].append(record_stats(segments, truth, pred, len(audio)))
    return dict(files=len(labels), seed=SEED, replicates=REPLICATES,
                model_sha256=sha256(ROOT.parents[1]/'models'/'silero_vad.onnx'),
                scores={name: bootstrap(items) for name, items in records.items()})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output',type=Path)
    parser.add_argument('--manual-labels',type=Path)
    parser.add_argument('--audio-directory',type=Path)
    args = parser.parse_args()
    model = EvaluationModel()
    if args.manual_labels:
        if args.output is None:
            parser.error('--manual-labels requires a separate --output path')
        result = evaluate_manual(model, args.manual_labels, args.audio_directory or args.manual_labels)
        args.output.write_text(json.dumps(result, indent=2)+'\n', encoding='utf-8')
        print(args.output, flush=True)
        return
    if args.audio_directory:
        parser.error('--audio-directory requires --manual-labels')
    args.output = args.output or ROOT/'standard_results.json'
    # Fixed energy grid; dev only. Direct threshold per 32 ms frame, no hysteresis.
    grid = np.arange(-80,-9,2)
    dev_counts = np.zeros((len(grid),4),dtype=np.int64)
    for _,_,audio,segments in fleurs_pairs('dev'):
        truth = frame_labels(segments,len(audio))
        levels = dbfs(frame_energy(audio))
        for i,threshold in enumerate(grid):
            dev_counts[i] += counts(truth,levels>=threshold)
    dev_f1 = 2*dev_counts[:,0]/(2*dev_counts[:,0]+dev_counts[:,1]+dev_counts[:,2])
    threshold = int(grid[np.argmax(dev_f1)])
    print('Energy threshold:',threshold,flush=True)
    previous = json.loads((ROOT/'results.json').read_text(encoding='utf-8'))
    assert sha256(ROOT.parents[1]/'models'/'silero_vad.onnx') == previous['model_sha256']
    prior = {(r['dataset'],r['name']):r for r in previous['records']}
    metrics,diagnostics,resampling = defaultdict(list),defaultdict(list),defaultdict(list)
    for group,wav,audio,segments in chain(human_pairs(),fleurs_pairs('test')):
        samples = len(audio)
        audio = np.clip(audio,-1,1)
        truth = frame_labels(segments,samples)
        energy = frame_energy(audio)
        probs = infer(model,audio)
        name = str(wav.relative_to(ROOT.parents[1]))
        preds = {label:predict_frames(probs,*config) for label,config in zip('AB',CONFIGS)}
        preds['energy'] = dbfs(energy)>=threshold
        for label,pred in preds.items():
            stat = record_stats(segments,truth,pred,samples)
            metrics[group,label].append(stat)
            if group in ('viyt','clean') and label in 'AB':
                diagnostics[group,label].append(diagnose(segments,truth,probs,pred,energy,samples,
                                                          CONFIGS['AB'.index(label)],name))
            if (group,wav.stem) in prior and label in 'AB':
                old = prior[group,wav.stem]['scores']['AB'.index(label)]
                assert stat['counts']==[old[k] for k in ('tp','fp','fn','tn')], name
        if group in ('viyt','clean'):
            for rate in (44100,48000):
                signal = replay(audio,rate)
                assert len(signal)==samples
                rp = infer(model,signal)
                for label,config in zip('AB',CONFIGS):
                    pred = predict_frames(rp,*config)
                    resampling[group,rate,label].append(dict(**record_stats(segments,truth,pred,samples),
                        probability_abs_sum=float(np.abs(rp-probs).sum()),frames=len(rp),
                        changed_frames=int(np.count_nonzero(pred!=preds[label]))))
        print(group,wav.stem,flush=True)
    result = dict(seed=SEED,replicates=REPLICATES,model_sha256=previous['model_sha256'],
                  energy_threshold_dbfs=threshold,energy_dev_grid=dict(zip(map(str,grid),dev_f1.tolist())),
                  scores={},diagnostics={},resampling={})
    for (group,label),records in metrics.items():
        result['scores'].setdefault(group,{})[label] = bootstrap(records)
    for (group,label),records in diagnostics.items():
        result['diagnostics'].setdefault(group,{})[label] = aggregate_diagnostics(records)
    for (group,rate,label),records in resampling.items():
        result['resampling'].setdefault(group,{}).setdefault(str(rate),{})[label] = dict(
            **summarize(records), probability_mae=sum(r['probability_abs_sum'] for r in records)/sum(r['frames'] for r in records),
            changed_frames=sum(r['changed_frames'] for r in records))
    args.output.write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8')
    # Review copies of original intervals as evaluate.py-compatible labels, no audio duplication.
    review = args.output.parent/'review_labels'
    review.mkdir(exist_ok=True)
    for group,wav,audio,segments in human_pairs():
        if group=='viyt':
            (review/f'{wav.stem}.txt').write_text(''.join(f'{a:.9f}\t{b:.9f}\tspeech\n' for a,b in segments),encoding='utf-8')
    print(args.output,flush=True)


if __name__ == '__main__':
    main()
