# ONNX Runtime Java classes are accessed by its native JNI implementation.
# Keep their names and members across shrinking and obfuscation in a host app.
-keep class ai.onnxruntime.** { *; }
