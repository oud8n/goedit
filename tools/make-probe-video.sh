#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p samples
ffmpeg -n -hide_banner -loglevel error \
    -f lavfi -i "testsrc2=size=3840x2160:rate=60:duration=8" \
    -f lavfi -i "sine=frequency=660:sample_rate=48000:duration=8" \
    -af "volume='if(lt(mod(t,1),0.15),1,0)':eval=frame" \
    -c:v libx265 -pix_fmt yuv420p10le -preset ultrafast -crf 26 \
    -x265-params "pools=2:frame-threads=2:keyint=60:log-level=error" \
    -tag:v hvc1 -c:a aac -movflags +faststart samples/probe-4k60-main10.mp4
