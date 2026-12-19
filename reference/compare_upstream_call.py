"""Compare reference with a NumPy reproduction of the upstream v5.1.2 ONNX call."""
import wave
from pathlib import Path
import numpy as np
import onnxruntime as ort
from vad_reference import VadReference

def main():
    path = Path('data/public/eval/test/clean/000.wav')
    with wave.open(str(path), 'rb') as wav:
        samples = np.frombuffer(wav.readframes(wav.getnframes()), dtype='<i2').astype(np.float32) / 32768
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    model_path = 'models/silero_vad.onnx'
    ref = VadReference.__new__(VadReference)
    ref.session = ort.InferenceSession(model_path, options, providers=['CPUExecutionProvider'])
    ref.reset()
    session = ort.InferenceSession(model_path, options, providers=['CPUExecutionProvider'])
    state = np.zeros((2, 1, 128), dtype=np.float32)
    context = np.zeros((1, 64), dtype=np.float32)
    max_difference = 0.0
    max_state_difference = 0.0
    max_context_difference = 0.0
    for offset in range(0, len(samples), 512):
        frame = samples[offset:offset+512]
        frame = np.pad(frame, (0, 512-len(frame)))
        probability = ref.process_frame(frame)
        model_input = np.concatenate((context, frame[None, :]), axis=1)
        output, state = session.run(None, {'input': model_input, 'state': state, 'sr': np.array(16000, dtype=np.int64)})
        context = model_input[:, -64:]
        max_difference = max(max_difference, abs(probability-float(output.item())))
        max_state_difference = max(max_state_difference, np.max(np.abs(state-ref.state)))
        max_context_difference = max(max_context_difference, np.max(np.abs(context-ref.context)))
    print('frames:', (len(samples)+511)//512, 'max probability difference:', max_difference,
          'max state difference:', max_state_difference, 'max context difference:', max_context_difference)


if __name__ == "__main__":
    main()
