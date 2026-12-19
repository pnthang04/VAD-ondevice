"""Build reproducible ONNX Runtime optimized model variants."""
from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import onnxruntime as ort

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "models" / "silero_vad.onnx"
OUT = ROOT / "models" / "optimized"


def make_variant(name: str, model_format: ort.GraphOptimizationLevel, extension: str) -> Path:
    OUT.mkdir(parents=True, exist_ok=True)
    dest = OUT / f"silero_vad_{name}.{extension}"
    options = ort.SessionOptions()
    options.graph_optimization_level = model_format
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    options.optimized_model_filepath = str(dest)
    if extension == "ort":
        options.add_session_config_entry("session.save_model_format", "ORT")
    # EXTENDED avoids architecture-specific NCHWc transforms intended for x64.
    session = ort.InferenceSession(str(SOURCE), options, providers=["CPUExecutionProvider"])
    sample = {
        "input": np.zeros((1, 576), dtype=np.float32),
        "state": np.zeros((2, 1, 128), dtype=np.float32),
        "sr": np.array(16000, dtype=np.int64),
    }
    outputs = session.run(None, sample)
    if len(outputs) != 2 or outputs[0].shape != (1, 1) or outputs[1].shape != (2, 1, 128):
        raise RuntimeError(f"Unexpected output shapes: {[x.shape for x in outputs]}")
    # Reload saved artifact to verify that the runtime can consume it.
    reloaded = ort.InferenceSession(str(dest), providers=["CPUExecutionProvider"])
    reloaded.run(None, sample)
    print(f"{dest.relative_to(ROOT)}: load/run/reload OK; ORT {ort.__version__}; optimization={model_format.name}; bytes={dest.stat().st_size}")
    return dest


def main() -> None:
    global SOURCE
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, default=SOURCE)
    args = parser.parse_args()
    SOURCE = args.source.resolve()
    make_variant("optimized", ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED, "onnx")
    make_variant("ort", ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED, "ort")


if __name__ == "__main__":
    main()
