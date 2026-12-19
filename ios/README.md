# VAD Swift package

On macOS with Xcode and Swift 5.9 or newer, from this directory:

```sh
swift build
SILERO_MODEL_PATH="$(cd .. && pwd)/models/silero_vad.onnx" swift test
```

The frame-size test is skipped if `SILERO_MODEL_PATH` is not set. Use the Silero v5 ONNX model; it is not bundled in this package. The package fetches Microsoft's ONNX Runtime Swift package. Windows cannot build or test this iOS package with the Apple ONNX Runtime binaries.

This scaffold has not been built or tested on macOS. Dependency resolution, Swift API compatibility, model input/output names and tensor shapes, inference results, iOS device execution, and agreement with the shared test vectors remain to be verified. The detector emits events after the required consecutive frames; event timestamps and configurable padding are not implemented. Each `SileroVad` instance represents one stream and should be used serially.
