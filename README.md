# 20MB

A small Android app that shrinks a video until it fits under 20 MB (or 10 / 50 MB), then hands it to the share sheet. Made for sending memes and clips to apps with an upload limit.

## Using it

- Open the app and tap **Choose a video**, or
- in any app, **Share** a video and pick **Compress with 20MB**. It starts straight away.

When it finishes you get the new size, **Share**, **Save** (to `Movies/20MB` in your gallery) and **New video**. If the video was already under the limit it is passed through untouched.

Videos only. Images and GIFs are not handled.

## It doesn't grow

v1 got bigger every time it was used: it copied each source video into its own storage, wrote the result beside it, and never deleted either one.

v2 keeps nothing:

- The source is read where it is. No copy is made.
- Results go to the app's cache folder. Only results from the last 30 minutes are kept, and never more than 3, so an app you shared to has time to read the file. The rest are deleted the next time the app opens or compresses.
- Installing v2 over v1 deletes everything v1 left behind the first time it opens. It has the same app id and signing key, so it installs as an update.

The only files that stay are ones you put in your gallery with **Save**.

## How it hits the size

```
total bitrate = target bytes x 8 x 0.93 / duration      # 7% headroom
audio         = 128 / 96 / 64 kbps AAC, depending on the budget
video         = total - audio                            # H.264, hardware encoder
resolution    = largest of 1080 / 720 / 540 / 480 / 360 / 240p that still gets
                0.08 bits per pixel per frame at that bitrate
frame rate    = kept, unless it is 60 fps and the budget can't afford it (then 30)
```

If a pass still comes out over the limit, the bitrate is scaled down by how far off it was and the video is encoded again from the original, up to three passes. A video too long to fit even at the lowest setting is reported as such rather than pretending.

Encoding is done by AndroidX Media3 Transformer. A foreground service keeps it running if you switch apps.

## Build

```bash
bash scripts/setup-and-build.sh
```

Installs the Android SDK to `~/android-sdk` if it is missing and runs `./gradlew assembleRelease`. The APK lands in `app/build/outputs/apk/release/app-release.apk`; a built copy is committed at `release/20MB-v2.0.apk`.

Tests:

- `./gradlew :app:testDebugUnitTest` covers the size planner and the storage retention rule.
- `./gradlew :app:connectedDebugAndroidTest` runs the real encoder on a connected phone or emulator: downscaling, 60 to 30 fps, audio re-encode, and cleanup on cancel.

## Layout

```
app/src/main/java/app/eightmb/
  MainActivity.kt          screens + share/open intents
  CompressViewModel.kt     the one job: probe, plan, encode, retry
  CompressionService.kt    foreground notification while encoding
  engine/                  SizePlanner, VideoProbe, Transcoder (Media3)
  data/Storage.kt          temp files, cleanup, save to gallery
  ui/                      Kit (palette, type, button, segmented), Screens, Format
```

The UI is Compose foundation only, with no Material library: warm paper background, ink text, one clay accent, serif headings, no shadows or gradients. Light and dark follow the system.
