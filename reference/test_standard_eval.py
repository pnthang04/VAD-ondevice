import numpy as np
import pytest

from evaluate import frame_labels, predict_frames, read_labels
from standard_eval import (android_fir, bootstrap, counts, diagnose, gap_features,
                           record_stats, segment_stats, summarize)


def test_decision_time_and_eof_censoring():
    # Frame state at 32, 64, 96, 128 ms. First start at 64 ms.
    pred = np.array([False, True, True, True])
    stats = segment_stats([(0.01, 0.09), (0.10, 0.12)], pred, 2048)
    assert stats['detected'] == 2
    assert stats['onset'] == pytest.approx([54, -36])
    assert stats['offset'] == []
    assert stats['prefix'] == pytest.approx([54, 0])
    assert stats['false_events'] == 0


def test_missed_prefix_and_false_event():
    pred = np.array([True, False, False, False, False])
    stats = segment_stats([(0.10, 0.14)], pred, 2560)
    assert stats['detected'] == 0
    assert stats['prefix'] == pytest.approx([40])
    assert stats['false_events'] == 1


def test_gap_bins_and_hysteresis_attribution():
    # Two speech regions separated by a 192 ms pause, then 480 ms silence.
    samples = 512*30
    regions = [(0,.192),(.384,.480)]
    truth = frame_labels(regions,samples)
    probs = np.where(truth,.9,.01).astype(np.float32)
    config = (.5,.35,10)
    pred = predict_frames(probs,*config)
    length,distance = gap_features(regions,samples)
    assert length[6:12] == pytest.approx([.192]*6)
    assert distance[6] == pytest.approx(.016)
    result = diagnose(regions,truth,probs,pred,np.ones(30)*.001,samples,config,'test')
    rows = np.array(result['rows'])
    assert rows[:,2].sum() == (~truth).sum()
    assert rows[:,3].sum() == counts(truth,pred)[1]
    assert rows[:,4].sum() == rows[:,3].sum() == rows[:,7].sum()
    assert (rows[:,3] == rows[:,4:7].sum(axis=1)).all()


def test_bootstrap_reproducible_at_record_level():
    segments = [(0,.064)]
    truth = frame_labels(segments,2048)
    records = [record_stats(segments,truth,pred,2048) for pred in
               (np.array([True,True,False,False]),np.array([False,False,True,True]))]
    first = bootstrap(records)
    assert first == bootstrap(records)
    assert first['far'] == .5
    assert first['ci95']['far'] == [0,1]
    assert first['ci_valid']['far'] == 1000


def scalar_kotlin(pcm,rate):
    """Independent literal stream implementation of the Kotlin phase accumulator."""
    import math
    half=(rate*3+1999)//2000
    phases=1 if rate%16000==0 else 160
    count=2*half+2
    coeff=[]
    for phase in range(phases+1):
        row=[]
        for tap in range(count):
            x=tap-half-phase/phases
            if abs(x)>half:
                row.append(0.)
            else:
                angle=math.pi*x/half
                window=.42+.5*math.cos(angle)+.08*math.cos(2*angle)
                sinc=14000/rate if x==0 else math.sin(2*math.pi*7000/rate*x)/(math.pi*x)
                row.append(window*sinc)
        coeff.append(np.array(row)/sum(row))
    history=[0]*(count+rate//16000)
    remaining=rate
    output=[]
    for i in range((len(pcm)*16000+rate-1)//rate*rate//16000+2):
        if i>=len(pcm) and remaining==rate:
            break
        history.insert(0,int(pcm[i]) if i<len(pcm) else 0)
        history.pop()
        remaining-=16000
        if remaining<=0:
            carry=-remaining
            lag=rate-16000+carry
            remaining=rate-carry
            phase,rem=divmod((lag%16000)*phases,16000)
            start=lag//16000
            first=np.dot(coeff[phase],history[start:start+count])
            if rem:
                next_value=np.dot(coeff[phase+1],history[start:start+count])
                first+=(next_value-first)*rem/16000
            output.append(np.clip(first/32768,-1,1))
    return np.array(output,dtype=np.float32)


@pytest.mark.parametrize('rate',[44100,48000])
@pytest.mark.parametrize('size',[1,3,14,137,1003])
def test_resampler_matches_stream(rate,size):
    pcm=np.random.default_rng(37).integers(-32768,32768,size,dtype=np.int16)
    out=android_fir(pcm,rate)
    assert len(out)==(size*16000+rate-1)//rate
    np.testing.assert_allclose(out,scalar_kotlin(pcm,rate),atol=1e-7,rtol=0)


def test_export_format_roundtrip(tmp_path):
    p=tmp_path/'labels.txt'
    p.write_text('0.000000000\t0.030000000\tspeech\n0.020000000\t0.064000000\tspeech\n',encoding='utf-8')
    assert read_labels(p,.064)==[(0,.064)]

@pytest.mark.parametrize('rate',[44100,48000])
def test_android_fir_passband_and_alias(rate):
    def measured_gain(source_freq, output_freq):
        t=np.arange(rate*2)/rate
        pcm=np.rint(16384*np.sin(2*np.pi*source_freq*t)).astype(np.int16)
        signal=android_fir(pcm,rate)[512:16512]
        basis=np.exp(-2j*np.pi*output_freq*np.arange(len(signal))/16000)
        return 20*np.log10(2*abs(np.mean(signal*basis))/.5)
    assert abs(measured_gain(1000,1000))<0.5
    assert measured_gain(12000,4000)<=-50
