"""Compare Silero ONNX session configurations and optimized model files."""
import argparse
import hashlib
import json
import time
import wave
from pathlib import Path

import numpy as np

from evaluate import find_pairs, frame_labels, read_labels, calculate_metrics, predict_frames
from hysteresis import VadEventDetector
from vad_reference import FRAME_SIZE, SAMPLE_RATE

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_TEST = ROOT / 'data/public/eval/test'


def configs():
    # Include ORT defaults (equivalent to ENABLE_ALL) plus graph optimization levels.
    import onnxruntime as ort
    for level_name, level in [('baseline_default_all', ort.GraphOptimizationLevel.ORT_ENABLE_ALL),
                              ('disable', ort.GraphOptimizationLevel.ORT_DISABLE_ALL),
                              ('basic', ort.GraphOptimizationLevel.ORT_ENABLE_BASIC),
                              ('extended', ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED)]:
        yield level_name, level, True, True, True
    yield 'android_like', ort.GraphOptimizationLevel.ORT_ENABLE_ALL, True, True, False
    yield 'arena_off', ort.GraphOptimizationLevel.ORT_ENABLE_ALL, False, True, True
    yield 'pattern_off', ort.GraphOptimizationLevel.ORT_ENABLE_ALL, True, False, True


def session_options(level, arena, pattern, spinning):
    import onnxruntime as ort
    opts = ort.SessionOptions()
    opts.graph_optimization_level = level
    opts.intra_op_num_threads = opts.inter_op_num_threads = 1
    opts.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    opts.enable_cpu_mem_arena = arena
    opts.enable_mem_pattern = pattern
    opts.add_session_config_entry('session.intra_op.allow_spinning', '1' if spinning else '0')
    return opts


def check_vectors(session):
    vectors = []
    use_sr = any(item.name == 'sr' for item in session.get_inputs())
    for vector_path in sorted((ROOT / 'testvectors').glob('*.json')):
        spec = json.loads(vector_path.read_text(encoding='utf-8'))
        with wave.open(str(vector_path.with_suffix('.wav')), 'rb') as wav:
            pcm = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2')
        state = np.zeros((2, 1, 128), np.float32)
        context = np.zeros((1, 64), np.float32)
        probabilities, events = [], []
        detector = VadEventDetector()
        for index, start in enumerate(range(0, len(pcm), FRAME_SIZE)):
            frame = pcm[start:start + FRAME_SIZE].astype(np.float32) / 32768
            frame = np.pad(frame, (0, FRAME_SIZE - len(frame)))
            audio = np.concatenate((context, frame.reshape(1, -1)), axis=1)
            inputs = {'input': audio, 'state': state}
            if use_sr:
                inputs['sr'] = np.array(SAMPLE_RATE, dtype=np.int64)
            probability, state = session.run(None, inputs)
            context = audio[:, -64:].copy()
            probabilities.append(float(probability.item()))
            event = detector.feed(probabilities[-1])
            if event:
                events.append({'frame': index, 'event': event})
        expected = spec['probabilities']
        if len(expected) != len(probabilities):
            raise ValueError(f'Frame count mismatch: {vector_path}')
        delta = np.abs(np.asarray(probabilities) - expected)
        vectors.append({'name': vector_path.stem, 'frames': len(probabilities),
                        'max_abs_error': float(delta.max()),
                        'count_abs_ge_1e-3': int(np.count_nonzero(delta >= 1e-3)),
                        'events_match': events == spec['events']})
    return vectors


def run_model(path, opt, wavs, latency_paths, repetitions):
    import onnxruntime as ort
    session = ort.InferenceSession(str(path), sess_options=opt, providers=['CPUExecutionProvider'])
    zero_state = np.zeros((2, 1, 128), dtype=np.float32)
    audio = np.zeros((1, 576), dtype=np.float32)
    sr = np.array(SAMPLE_RATE, dtype=np.int64)
    use_sr = any(item.name == 'sr' for item in session.get_inputs())

    def feed(x, state):
        inputs = {'input': x, 'state': state}
        if use_sr:
            inputs['sr'] = sr
        return inputs

    for _ in range(100):
        session.run(None, feed(audio, zero_state))
    latency = []
    for wav_path, _ in wavs:
        if wav_path not in latency_paths:
            continue
        with wave.open(str(wav_path), 'rb') as w:
            data = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2')
        state = zero_state.copy()
        context = np.zeros((1, 64), np.float32)
        for start in range(0, len(data), FRAME_SIZE):
            frame = data[start:start + FRAME_SIZE].astype(np.float32) / 32768
            if len(frame) < FRAME_SIZE:
                frame = np.pad(frame, (0, FRAME_SIZE-len(frame)))
            x = np.concatenate((context, frame.reshape(1, -1)), axis=1)
            for _ in range(repetitions):
                t = time.perf_counter_ns()
                session.run(None, feed(x, state))
                latency.append((time.perf_counter_ns()-t)/1e6)
            _, state = session.run(None, feed(x, state))
            context = x[:, -64:].copy()
    # Full accuracy evaluation, reset state/context per independent recording.
    all_probs, all_truth, all_snr = [], [], []
    for wav_path, label_path in wavs:
        with wave.open(str(wav_path), 'rb') as w:
            if (w.getnchannels(), w.getframerate(), w.getsampwidth(), w.getcomptype()) != (1, SAMPLE_RATE, 2, 'NONE'):
                raise ValueError(f'Invalid WAV format: {wav_path}')
            pcm = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2')
        truth = frame_labels(read_labels(label_path, len(pcm)/SAMPLE_RATE), len(pcm))
        state = zero_state.copy(); context = np.zeros((1, 64), np.float32); probs=[]
        for start in range(0, len(pcm), FRAME_SIZE):
            frame = pcm[start:start+FRAME_SIZE].astype(np.float32)/32768
            if len(frame)<FRAME_SIZE: frame=np.pad(frame,(0,FRAME_SIZE-len(frame)))
            x=np.concatenate((context,frame.reshape(1,-1)),axis=1)
            p,state=session.run(None,feed(x,state))
            probs.append(float(p.item())); context=x[:,-64:].copy()
        all_probs.append(np.asarray(probs)); all_truth.append(truth)
        if len(probs) != len(truth) or not np.isfinite(probs).all() or np.any((all_probs[-1] < 0) | (all_probs[-1] > 1)):
            raise ValueError(f'Invalid frame probabilities: {wav_path}')
        all_snr.append(wav_path.parent.name)
    preds=[predict_frames(p,.5,.35,10) for p in all_probs]
    metrics=calculate_metrics(np.concatenate(all_truth),np.concatenate(preds))
    by_snr={}
    for snr in sorted(set(all_snr)):
        ids=[i for i,value in enumerate(all_snr) if value==snr]
        by_snr[snr]={'metrics':calculate_metrics(np.concatenate([all_truth[i] for i in ids]),np.concatenate([preds[i] for i in ids])),
                     'frames':int(sum(len(all_truth[i]) for i in ids))}
    flat=np.concatenate(all_probs)
    return {'probabilities':all_probs,'predictions':preds,'metrics':metrics,'per_snr':by_snr,'frames':sum(map(len,all_truth)), 'probability':{
        'max':float(flat.max()),'mean':float(flat.mean())},
        'latency_ms':{'p50':float(np.percentile(latency,50)) if latency else None,
                      'p95':float(np.percentile(latency,95)) if latency else None,
                      'calls':len(latency)}, 'session':session}


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--data',type=Path,default=DEFAULT_TEST)
    parser.add_argument('--latency-files',type=int,default=3)
    parser.add_argument('--repetitions',type=int,default=3)
    parser.add_argument('--output',type=Path,default=ROOT/'data/results/stage-1-results.json')
    parser.add_argument('--variants-only', action='store_true', help='Skip extra baseline session configurations')
    parser.add_argument('--models', nargs='+', help='Restrict optimized models by filename stem')
    args=parser.parse_args()
    import onnxruntime as ort
    base=ROOT/'models/silero_vad.onnx'
    models=[('baseline',base)]
    models += [(p.stem,p) for p in sorted((ROOT/'models/optimized').glob('**/*')) if p.suffix.lower() in ('.onnx','.ort') and (not args.models or p.stem in args.models)]
    wavs=[]
    for condition in sorted(p for p in args.data.iterdir() if p.is_dir()):
        wavs.extend(find_pairs(condition))
    latency_paths=set(p for p,_ in wavs[:args.latency_files])
    output={'runtime':ort.__version__,'provider':'CPUExecutionProvider','threads':{'intra':1,'inter':1},
            'execution_mode':'sequential','latency_method':'perf_counter_ns around session.run; warmed 100 calls; fixed first N WAVs, repeated identical frame/context/state without advancing model state; process RSS not measured',
            'dataset':str(args.data),'wav_count':len(wavs),'models':[]}
    reference_probs=None
    args.output.parent.mkdir(parents=True,exist_ok=True)
    for model_index,(name,path) in enumerate(models):
        for level_name,level,arena,pattern,spinning in configs():
            if model_index:
                expected_config = 'android_like' if '_16k' in name else 'disable'
                if level_name != expected_config:
                    continue
            elif args.variants_only and level_name != 'baseline_default_all':
                continue
            opt=session_options(level,arena,pattern,spinning)
            got=run_model(path,opt,wavs,latency_paths,args.repetitions)
            probs=got.pop('probabilities'); pred=got.pop('predictions')
            if reference_probs is None: reference_probs=(probs,pred)
            diff=np.concatenate([a!=b for a,b in zip(pred,reference_probs[1])])
            delta=np.concatenate([np.abs(a-b) for a,b in zip(probs,reference_probs[0])])
            got['probability'].update({'max_abs_from_baseline':float(delta.max()),'mean_abs_from_baseline':float(delta.mean()),'count_abs_ge_1e-3':int(np.count_nonzero(delta >= 1e-3)),'decision_differences':int(diff.sum())})
            sess=got.pop('session')
            got['testvectors'] = check_vectors(sess)
            got.update({'name':name,'path':str(path.relative_to(ROOT)),'sha256':hashlib.sha256(path.read_bytes()).hexdigest(),
                        'bytes':path.stat().st_size,'config':{'optimization':level_name,'cpu_mem_arena':arena,'mem_pattern':pattern,'spinning':spinning}})
            output['models'].append(got)
            del sess
            args.output.write_text(json.dumps(output,indent=2),encoding='utf-8')
            print(f"Completed {name}/{level_name}, frames={got['frames']}, max diff={delta.max():.6g}", flush=True)
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_text(json.dumps(output,indent=2),encoding='utf-8')
    print(f"Saved {args.output}; models/configs={len(output['models'])}, WAV={len(wavs)}")

if __name__=='__main__': main()
