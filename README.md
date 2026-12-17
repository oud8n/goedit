# GoEdit

GoEdit is an open-source video editor in development for action-camera footage.
The [design](docs/spec.md) covers automatic cuts using camera telemetry (GPMF),
shot selection, music sync and editing with proxies.

> Not affiliated with or endorsed by GoPro, Inc. GoPro, HERO, Quik and HiLight are trademarks of GoPro, Inc.

## GoEdit Probe

The first Android build checks local playback and short H.264 exports on phones
and tablets running Android 8.0 or later. It reports advertised codec support,
the decoder actually used, first-frame timing and playback errors.
See the [device test procedure](docs/probe.md).

Use JDK 21, Android SDK Platform 36 and Build Tools 35.0.0. Set
`ANDROID_HOME` to the SDK directory or set `sdk.dir` in `local.properties`.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

With FFmpeg and libx265 installed, run `tools/make-probe-video.sh` to generate
an eight-second 4K60 HEVC Main 10 test clip. Keep personal footage under
`samples/`, which is excluded from Git.

## Telemetry

With Go 1.24 or later, run `go run . /path/to/clip.mp4` from
`tools/gpmfdump`. Add `-csv ACCL` before the file path to export accelerometer
data. This tool runs independently of the Android app.

License: GPLv3.

## Cover photograph

[Surfer under a wave](https://commons.wikimedia.org/wiki/File:Surfer_under_a_wave_(Unsplash).jpg) by Jeremy Bishop, photographed with a GoPro HERO4 Silver. [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/).
