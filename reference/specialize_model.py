"""Specialize Silero VAD v5 to its 16 kHz ONNX branch and quantize weights."""
from __future__ import annotations
import copy
from pathlib import Path
import numpy as np
import onnx
import onnxruntime as ort
from onnxruntime.quantization import QuantType, quantize_dynamic

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "models" / "silero_vad.onnx"
OUT = ROOT / "models" / "optimized"
FLOAT = OUT / "silero_vad_16k.onnx"
INT8 = OUT / "silero_vad_16k_int8.onnx"

def specialize() -> None:
    model = onnx.load(SOURCE)
    ifs = [n for n in model.graph.node if n.op_type == "If"]
    if len(ifs) != 1:
        raise RuntimeError(f"Expected one If, found {len(ifs)}")
    branch_node = ifs[0]
    # Verify the predicate compares the runtime sample rate to 16000.
    equal = next(n for n in model.graph.node if n.op_type == "Equal")
    const = next(n for n in model.graph.node if n.op_type == "Constant" and n.output[0] == equal.input[1])
    value = next(a.t for a in const.attribute if a.name == "value")
    if int(onnx.numpy_helper.to_array(value)) != 16000:
        raise RuntimeError("16 kHz branch predicate changed")
    branch = next(a.g for a in branch_node.attribute if a.name == "then_branch")
    model.graph.ClearField("node"); model.graph.node.extend(copy.deepcopy(branch.node))
    model.graph.ClearField("initializer"); model.graph.initializer.extend(copy.deepcopy(branch.initializer))
    model.graph.ClearField("input"); model.graph.input.extend(copy.deepcopy(x) for x in onnx.load(SOURCE).graph.input if x.name != "sr")
    for i, (branch_out, graph_out) in enumerate(zip(branch.output, branch_node.output)):
        if branch_out.name != graph_out:
            model.graph.node.append(onnx.helper.make_node("Identity", [branch_out.name], [graph_out], name=f"rename_output_{i}"))
    onnx.checker.check_model(model)
    OUT.mkdir(parents=True, exist_ok=True); onnx.save(model, FLOAT)
    quantize_dynamic(str(FLOAT), str(INT8), weight_type=QuantType.QInt8, op_types_to_quantize=["Gemm", "MatMul", "LSTM"])
    onnx.checker.check_model(onnx.load(INT8))

def verify() -> None:
    base = ort.InferenceSession(str(SOURCE), providers=["CPUExecutionProvider"])
    spec = ort.InferenceSession(str(FLOAT), providers=["CPUExecutionProvider"])
    quant = ort.InferenceSession(str(INT8), providers=["CPUExecutionProvider"])
    rng = np.random.default_rng(90210); states = [np.zeros((2,1,128),np.float32) for _ in range(3)]; ctx=np.zeros((1,64),np.float32); max_float=max_int8=0.0
    for _ in range(20):
        frame=rng.normal(0,.03,(1,512)).astype(np.float32); x=np.concatenate([ctx,frame],axis=1)
        a=base.run(None,{"input":x,"state":states[0],"sr":np.array(16000,np.int64)})
        b=spec.run(None,{"input":x,"state":states[1]}); c=quant.run(None,{"input":x,"state":states[2]})
        max_float=max(max_float,float(np.max(np.abs(a[0]-b[0])))); max_int8=max(max_int8,float(np.max(np.abs(a[0]-c[0]))))
        states=[a[1],b[1],c[1]]; ctx=frame[:,-64:].copy()
    if max_float != 0: raise RuntimeError(f"Specialized model differs: {max_float}")
    for p in (FLOAT,INT8):
        m=onnx.load(p); onnx.checker.check_model(m)
        if any(n.op_type == "If" for n in m.graph.node): raise RuntimeError(f"If remains in {p}")
        print(f"{p.relative_to(ROOT)}: bytes={p.stat().st_size}, initializers={len(m.graph.initializer)}")
    print(f"Sequential 20-frame max abs diff: float={max_float}, int8={max_int8}; ONNX={onnx.__version__}, ORT={ort.__version__}")

if __name__ == "__main__":
    specialize(); verify()
