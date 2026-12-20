#!/system/bin/sh
set -e
[ "$#" -eq 1 ]
printf '%s\n' "$1" >> /data/local/tmp/vad-benchmark.b64
echo VAD_WRITE_OK
