#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
test -s models/silero_vad.onnx
for name in synthetic_high synthetic_low; do
    test -s "testvectors/$name.json"
    test -s "testvectors/$name.wav"
done
resource_dir=ios/Tests/VADTests/Resources
mkdir -p "$resource_dir"
rm -f "$resource_dir"/*.onnx "$resource_dir"/*.wav "$resource_dir"/*.json
cp models/silero_vad.onnx "$resource_dir/"
for json in testvectors/*.json; do
    wav="${json%.json}.wav"
    test -s "$wav"
    cp "$json" "$wav" "$resource_dir/"
done
mkdir -p "$resource_dir/hysteresis"
rm -f "$resource_dir/hysteresis/float32_boundaries.json"
if [ -f testvectors/hysteresis/float32_boundaries.json ]; then
    cp testvectors/hysteresis/float32_boundaries.json "$resource_dir/hysteresis/"
fi
