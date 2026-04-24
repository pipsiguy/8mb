# 8MB

A tiny Android app that crunches a video down to fit under Discord's upload limit and hands it back to the share sheet. Built for a Samsung Z Fold 6, works on anything with Android 8+.

## What it does
- **Pick a video** from the photo picker (no permissions on Android 13+), or
- **Share a video to 8MB** from Instagram/TikTok/Gallery — it appears in the system share sheet for any `video/*`.
- Calculates a target bitrate from the video's duration and your chosen size budget (8/10/25/50 MB), with automatic resolution downscaling if the bitrate would be too low for the source resolution.
- Transcodes via **AndroidX Media3 Transformer** (hardware-accelerated MediaCodec, H.264 + AAC, MP4, streamable).
- Runs inside a media-processing foreground service so you can hop to Discord mid-compress.
- When done, tap **Share** to open the chooser and send straight to Discord, **Save** to drop it in `Movies/8MB`, or **Another** to go again.

## Build
```bash
bash scripts/setup-and-build.sh
```
This installs Android cmdline-tools + SDK (platform 34, build-tools 34.0.0) to `~/android-sdk` if missing, generates a debug keystore, and runs `./gradlew assembleRelease`. Output: `app/build/outputs/apk/release/app-release.apk`.

## Install on device
```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```
Or copy the APK to the phone and tap it (enable "Install unknown apps" for your file manager).

## How the sizing works
```
budget_bits = target_bytes * 8 * 0.92            # 8% mux/container safety margin
video_bps   = (budget_bits / duration_sec) - 96 kbps (audio) - 8 kbps (mux)
video_bps   = max(video_bps, 150 kbps)           # floor
resolution  = largest tier in {1080,720,540,480,360,240}p where
              bits_per_pixel @ 30 fps >= 0.08
```
The "Recompress tighter" button on the Done screen recomputes using the *actual* output size as the new baseline if the first pass overshoots.

## Layout
```
app/src/main/java/app/eightmb/
  engine/    BitrateCalculator, VideoProbe, CompressionEngine (Media3 Transformer)
  vm/        CompressViewModel (UiState sealed hierarchy)
  service/   CompressionService (mediaProcessing FGS)
  data/      TargetSize, MediaStoreSaver, RecentCompressionsStore (DataStore)
  ui/        Compose screens — HomeScreen, CompressingScreen, DoneScreen, ErrorScreen
```

Unit tests: `./gradlew :app:testDebugUnitTest` — covers bitrate calculator edge cases.
