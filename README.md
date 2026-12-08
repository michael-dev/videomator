# VideomatorNG

> Fork of [Videomator](https://git.naxod.com/luca/videomator) by Naxod, extended for use by school students (German UI, simpler workflow). Fork releases with APKs: [GitHub Releases](https://github.com/michael-dev/videomator/releases). The F-Droid build below is the original upstream app.

<p align="center">
  <img src="videomator-icon.png" alt="VideomatorNG Icon" width="160"/>
</p>

<p align="center"><em>Open-source multi-track video &amp; audio editor for Android</em></p>

<p align="center">
  <a href="https://f-droid.org/en/packages/org.videomator/">
    <img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="60"/>
  </a>
</p>

## About

Videomator is a free, open-source multi-track video and audio editor for Android, built with Kotlin and Jetpack Compose (Clean Architecture). All processing happens on-device using only Android platform codecs (MediaExtractor / MediaCodec / MediaMuxer / AudioTrack) — no native libraries, no network, no accounts.

## Features

- Multi-track timeline: video tracks with picture-in-picture overlays plus audio tracks
- Non-destructive editing: trim, split, merge, duplicate, ripple delete; undo/redo
- Real-time playback of the whole mix, with live parameter changes while playing
- Clip effects: volume, pitch, speed, fades, one-tap presets; video rotate / flip / crop / brightness / contrast / saturation
- Microphone recording, timeline markers, A-B loop, metronome
- Export to MP4 (H.264 + AAC), WAV or M4A
- Projects saved as portable JSON with autosave

## Install

- **F-Droid** (recommended): search "Videomator" in the F-Droid app.
- **From source**: see below.

## Build from source

Prerequisites: JDK 17+, Android SDK (API 24+), Git.

```bash
git clone https://git.naxod.com/luca/videomator.git
cd videomator
./gradlew :app:assembleDebug      # debug APK
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleRelease     # release APK (R8)
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk` — install on a device with `adb install -r <apk>`.

## Contributing

Bug reports and feature requests: [issues](https://git.naxod.com/luca/videomator/issues) and [discussions](https://git.naxod.com/luca/videomator/discussions).

## Links

- Website: https://naxod.com/videomator/
- Support: lab@naxod.com
- Donate: [Liberapay](https://liberapay.com/Naxod/) · [Ko-fi](https://ko-fi.com/naxod)

## License

AGPL-3.0-only — see [LICENSE](LICENSE). Third-party dependencies (AndroidX, Jetpack Compose, Kotlin coroutines, Gson) are Apache-2.0.

## F-Droid metadata

```yaml
Name: Videomator
Summary: Open-source multi-track video and audio editor
License: AGPL-3.0-only
AuthorName: Naxod
AuthorEmail: lab@naxod.com
WebSite: https://naxod.com/videomator/
SourceCode: https://git.naxod.com/luca/videomator
IssueTracker: https://git.naxod.com/luca/videomator/issues
Donate:
  - https://ko-fi.com/naxod
Liberapay: Naxod
Categories:
  - Multimedia
AutoName: Videomator
```
