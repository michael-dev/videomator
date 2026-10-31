# Videomator

<p align="center">
  <img src="videomator-icon.png" alt="Videomator Icon" width="200"/>
</p>

<h1 align="center">Videomator</h1>

<p align="center">
  <em>Professional Open-Source Audio &amp; Video Editor for Android</em>
</p>

<p align="center">
  <a href="https://f-droid.org/en/packages/org.videomator/">
    <img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80"/>
  </a>
</p>

---

## Table of Contents
- [About](#about)
- [Features](#features)
- [Screenshots](#screenshots)
- [Installation](#installation)
- [Usage](#usage)
- [Project Status](#project-status)
- [Documentation](#documentation)
- [Contributing](#contributing)
- [License](#license)
- [Support](#support)

---

## About

**Videomator** is a professional, open-source audio & video editing application for Android. Built with modern technologies and a focus on usability, Videomator aims to provide a complete audio and video editing experience on mobile devices — from multi-track audio mixing to timeline video editing with picture-in-picture overlays.

### Key Highlights
- **100% Open Source**: Fully transparent, community-driven development
- **Offline-First**: All processing happens on your device, no cloud dependency
- **F-Droid Ready**: Available on F-Droid, respecting user privacy
- **Modern Architecture**: Built with Clean Architecture, Jetpack Compose, and Kotlin
- **Professional Features**: Multi-track audio editing, video timeline editing, effects, overlays, and more

---

## Features

### Audio (real, verified on device)
✅ **Multi-track Editing**: unlimited tracks with mute/solo, non-destructive clip editing
✅ **Real-time Player**: platform-codec multi-track mixer (MediaCodec → AudioTrack), live parameter changes while playing
✅ **Timeline**: adaptive zoom (auto-fit, pinch, Fit button), snap-to-grid, seek, auto-scroll
✅ **Touch Editing**: drag clips across time AND tracks, edge handles to trim/extend with fingers
✅ **Clip Settings**: volume, pitch (±12 semitones, duration-preserving), speed, fade in/out
✅ **Smart Overlap Rules**: extending a clip pushes the following ones; dropping a clip against another snaps them together
✅ **Split & Merge**: non-destructive split at playhead, real audio merge (renders a new clip)
✅ **Real Waveform**: decoded peaks per clip
✅ **Export**: WAV (lossless) and M4A/AAC via system file picker

### Video (new in v0.3.0)
✅ **Unified Projects**: one project type — load audio and video clips freely; the import accepts both and routes by content (video → video tracks, audio → audio tracks)
✅ **Video Timeline**: video tracks with thumbnail filmstrips + audio tracks as music/voiceover layers
✅ **Non-destructive Video Editing**: trim, split, duplicate, delete, drag across time and tracks — the source files are never modified
✅ **Video Preview**: live preview of the clip under the playhead (aspect ratio preserved, letterboxed), scrubbing shows the exact frame, drift-corrected to the playhead
✅ **Unified Audio Clock**: video clip soundtracks are mixed together with the audio tracks in real time (single AudioTrack mixer)
✅ **Picture-in-Picture**: overlay video tracks composited on the base video (position, size, opacity)
✅ **Video Clip Settings**: speed, volume, fade in/out, rotation (90° steps), horizontal/vertical flip, brightness, contrast, saturation
✅ **Video Export**: renders the whole timeline to MP4 (H.264 + AAC) through a pure-platform pipeline (MediaExtractor/MediaCodec/MediaMuxer)
✅ **Thumbnails**: frames extracted with MediaMetadataRetriever, cached in memory and on disk
✅ **Projects**: auto-save, JSON persistence, durable video imports (legacy `.audiomator.json` projects from the old app still load)
✅ **No native dependencies**: pure Android platform APIs for both audio and video

### Upcoming Features
🔜 Undo/Redo
🔜 Crossfade between adjacent clips
🔜 Microphone recording
🔜 Per-track volume slider
🔜 Crop UI (crop is already supported in the model and the export pipeline)
🔜 Automated UI tests

### Future Vision
🎯 **Plugin System**: Extensible architecture for community effects
🎯 **Collaboration**: Real-time collaborative editing
🎯 **Cloud Sync**: Optional cloud synchronization (opt-in)
🎯 **Cross-Platform**: Expand beyond Android

---

## Screenshots

<div align="center">
  
  <h3>Timeline Editor</h3>
  <img src="docs/images/timeline-light.png" alt="Timeline Editor Light Theme" width="300"/>
  <img src="docs/images/timeline-dark.png" alt="Timeline Editor Dark Theme" width="300"/>
  
  <h3>Clip Editing</h3>
  <img src="docs/images/clip-edit-light.png" alt="Clip Editing Light Theme" width="300"/>
  <img src="docs/images/clip-edit-dark.png" alt="Clip Editing Dark Theme" width="300"/>
  
  <h3>Effects Panel</h3>
  <img src="docs/images/effects-light.png" alt="Effects Panel Light Theme" width="300"/>
  <img src="docs/images/effects-dark.png" alt="Effects Panel Dark Theme" width="300"/>
  
</div>

*(Screenshots are mockups; actual app UI may differ)*

---

## Installation

### From F-Droid (Recommended)
1. Open [F-Droid](https://f-droid.org/) on your Android device
2. Search for "Videomator"
3. Install the app

[![Get it on F-Droid](https://fdroid.gitlab.io/artwork/badge/get-it-on.png)](https://f-droid.org/en/packages/org.videomator/)

### From GitHub Releases
1. Go to the [Releases](https://git.naxod.com/luca/videomator/releases) page
2. Download the latest APK
3. Install manually (may need to enable "Unknown Sources")

⚠️ **Warning**: APKs from GitHub are not verified by F-Droid. For maximum security, wait for the F-Droid release.

### From Source
See [Building from Source](#building-from-source) below.

---

## Usage

### Quick Start
1. **Create a project**: just name it — audio and video clips can be mixed freely in the same project
2. **Import media**: tap the "+" button to add audio files (audio projects) or video files (video projects)
3. **Edit**: drag clips on the timeline to reposition them; drag the edges to trim
4. **Apply Effects**: select a clip and open the settings (gear) — volume, pitch, speed, fades (audio) / speed, rotation, flips, brightness, contrast, saturation, overlay position (video)
5. **Play**: tap "Play" to preview your edits (video projects show the clip under the playhead; audio always plays through the real-time mixer)
6. **Export**: tap "Export" — WAV/M4A for audio projects, MP4 (H.264 + AAC) for video projects

### Basic Operations
| Operation | How to |
|-----------|--------|
| Import audio | Tap "Import" button |
| Play/Pause | Tap "▶ Play" / "⏸ Pause" button |
| Seek | Drag the playhead on the timeline |
| Move clip | Drag the clip horizontally |
| Select clip | Tap the clip |
| Multi-select | Long-press clips to select multiple |
| Open menu | Tap selected clip(s) |
| Split clip | Select clip → Menu → "Split at Playhead" |
| Merge clips | Select multiple clips → Menu → "Merge" |
| Change pitch | Select clip → Menu → "Change Pitch" |
| Change speed | Select clip → Menu → "Change Speed" |
| Convert format | Select clip → Menu → "Convert Format" |
| Export project | Tap "Export" button (WAV/M4A for audio, MP4 for video) |
| Import media | Tap "+" (top bar or a lane) and pick any audio or video file — routed automatically |
| Rotate / flip video | Select video clip → settings → "Rotate 90°" / "Flip H" / "Flip V" |
| Picture-in-picture | Import a second video → "+ Video" track → set size, position and opacity in the clip settings |
| Color adjust video | Select video clip → settings → Brightness / Contrast / Saturation |

### Keyboard Shortcuts (Future)
| Key | Action |
|-----|--------|
| Space | Play/Pause |
| Left/Right | Seek backward/forward |
| Delete | Delete selected clips |
| Ctrl+Z | Undo |
| Ctrl+Y | Redo |

---

## Project Status

### Current Version: v0.3.0
- **Status**: Active development — audio editor verified on device; video editor (timeline, preview, PiP overlays, MP4 export) implemented on pure platform codecs
- **Last verified**: 2026-10-24 (build + 77 unit tests green; video flow pending on-device verification — see [ROADMAP](docs/ROADMAP.md))
- **Previously verified**: 2026-09-22 (Pixel 8 Pro, adb: import/playback/gesture/export flows)

See [docs/START_HERE.md](docs/START_HERE.md) for the full picture.

See [ROADMAP.md](docs/ROADMAP.md) for detailed development plans.

### Build Status
| Branch | Status |
|--------|--------|
| main | ![Build Status](https://git.naxod.com/luca/videomator/workflows/build/badge.svg) |
| develop | ![Build Status](https://git.naxod.com/luca/videomator/workflows/build/badge.svg?branch=develop) |

### Code Quality
| Metric | Status |
|--------|--------|
| Unit Tests | ![Test Coverage](https://img.shields.io/badge/coverage-0%25-red) |
| Code Style | ![ktlint](https://img.shields.io/badge/ktlint-passing-brightgreen) |
| License | ![GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-orange) |

---

## Documentation

Start from **[docs/START_HERE.md](docs/START_HERE.md)** — the session entry point with current state and verified features.

| Document | Description |
|----------|-------------|
| [START_HERE.md](docs/START_HERE.md) | **Read first**: current state, verified features, how to build/test |
| [CHANGELOG.md](docs/CHANGELOG.md) | Consolidated history (latest session on top) |
| [ARCHITECTURE.md](docs/ARCHITECTURE.md) | Current architecture: layers, audio engine, DSP, persistence |
| [ROADMAP.md](docs/ROADMAP.md) | Done / next / ideas |
| [CODE_STYLE.md](docs/CODE_STYLE.md) | Coding conventions |
| [CONTRIBUTING.md](docs/CONTRIBUTING.md) | How to contribute |
| [guides/](docs/guides) | Device installation, F-Droid build |
| [history/](docs/history) | Past session documents (may not reflect current state) |

### For Users
- [User Guide](docs/user/USER_GUIDE.md) *(Coming soon)*
- [FAQ](docs/user/FAQ.md) *(Coming soon)*
- [Troubleshooting](docs/user/TROUBLESHOOTING.md) *(Coming soon)*

### For Developers
- [Developer Setup](docs/development/DEVELOPMENT.md) *(Coming soon)*
- [API Documentation](docs/api/README.md) *(Coming soon)*
- [Build Guide](docs/deployment/BUILD.md) *(Coming soon)*

---

## Contributing

We welcome contributions from everyone! Whether you're a developer, designer, tester, or just want to help improve the project, your contributions are valuable.

### Ways to Contribute
- 🐛 **Report bugs**: Found a bug? [Open an issue](https://git.naxod.com/luca/videomator/issues)
- 💡 **Suggest features**: Have an idea? [Open a discussion](https://git.naxod.com/luca/videomator/discussions)
- 🔧 **Fix bugs**: Help us squash bugs
- ✨ **Add features**: Implement new functionality
- 📚 **Improve docs**: Documentation improvements are always welcome
- 🌍 **Translate**: Help translate the app to your language
- 🧪 **Test**: Test on different devices and report issues

### Getting Started
1. Read our [Contribution Guide](docs/CONTRIBUTING.md)
2. Check out the [Code of Conduct](docs/CODE_OF_CONDUCT.md)
3. Follow the [Code Style Guide](docs/CODE_STYLE.md)
4. See our [Testing Guide](docs/TESTING_GUIDE.md)

### Good First Issues
We have `good first issue` labeled issues that are perfect for new contributors:
- [Good First Issues](https://git.naxod.com/luca/videomator/labels/good%20first%20issue)

### Community
- [GitHub Discussions](https://git.naxod.com/luca/videomator/discussions) - General questions and discussions
- [GitHub Issues](https://git.naxod.com/luca/videomator/issues) - Bug reports and feature requests
- Matrix: `#videomator:matrix.org` *(Coming soon)*

---

## Building from Source

### Prerequisites
- Android Studio (latest stable version)
- Java JDK 17+
- Android SDK (API 24+)
- NDK (for native builds)
- Git

### Setup
```bash
# Clone the repository
git clone https://git.naxod.com/luca/videomator.git
cd videomator

# Open in Android Studio
# Wait for Gradle sync to complete

# Build the project
./gradlew assembleDebug

# Run on device/emulator
./gradlew installDebug
```

### For FFmpeg Development
To work on native FFmpeg integration:
```bash
# Install Android NDK
# Ensure local.properties has the correct NDK path

# Build native libraries
./gradlew :app:buildNativeLibs

# Or rebuild everything
./gradlew clean build
```

---

## License

Videomator is **free and open-source software** licensed under the [GNU General Public License version 3.0 or later](LICENSE).

```
Videomator - Open Source Audio Editor for Android
Copyright (C) 2026 Naxod Lab

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.
```

### What This Means
- ✅ **You can** use, modify, and distribute Videomator freely
- ✅ **You can** contribute to the project
- ✅ **You can** fork the project
- ❌ **You cannot** use the code in proprietary software without releasing source
- ❌ **You cannot** remove or alter the license
- ❌ **You cannot** claim ownership of the Videomator name or logo

### Third-Party Dependencies
Videomator uses the following open-source libraries:

| Dependency | License |
|------------|---------|
| AndroidX | Apache 2.0 |
| Jetpack Compose | Apache 2.0 |
| Kotlin | Apache 2.0 |
| Coroutines | Apache 2.0 |
| FFmpeg | GPL 2.1 / LGPL 2.1 |
| MockK | Apache 2.0 |
| JUnit | EPL 2.0 |

See [LICENSE-THIRD-PARTY.md](LICENSE-THIRD-PARTY.md) for complete license information.

---

## Support

### Getting Help
1. **Documentation**: Check the [docs/](docs/) directory first
2. **FAQ**: See our [FAQ](docs/user/FAQ.md) *(Coming soon)*
3. **Discussions**: Join [GitHub Discussions](https://git.naxod.com/luca/videomator/discussions)
4. **Issues**: For bugs, [open an issue](https://git.naxod.com/luca/videomator/issues)

### Common Issues
| Issue | Solution |
|-------|----------|
| App crashes on launch | Ensure you have Android 7.0+ |
| Can't import audio files | Grant storage permission |
| Audio not playing | Check that the file is valid |
| Export fails | Ensure you have write permission |

### Contact
- **Email**: support@naxodlab.dev
- **GitHub**: [naxodlab/videomator](https://git.naxod.com/luca/videomator)
- **Matrix**: `#videomator:matrix.org` *(Coming soon)*

---

## Acknowledgments

### Contributors
A special thank you to all our [contributors](CONTRIBUTORS.md) who have helped make Videomator possible!

### Inspiration
Videomator is inspired by:
- Audacity (Open-source audio editor)
- Adobe Audition (Professional audio editing)
- FL Studio (Digital audio workstation)
- Reaper (Complete digital audio production)

### Special Thanks
- To the **open-source community** for their amazing tools and libraries
- To **F-Droid** for providing a platform for free software
- To all our **users** for their support and feedback

---

## Metadata

```yaml
Name: Videomator
Summary: Open source audio editor for Android
Description: |
  Videomator is a professional audio editing application for Android.
  It provides a complete set of tools for editing audio files on your
  mobile device, with support for multiple tracks, effects, and formats.

  Built with Clean Architecture, Jetpack Compose, and Kotlin, Videomator
  combines modern development practices with a user-friendly interface.

  All processing happens offline on your device, ensuring your privacy.

License: GPL-3.0-or-later
Author: Naxod Lab
Web Site: https://git.naxod.com/luca/videomator
Source Code: https://git.naxod.com/luca/videomator
Issue Tracker: https://git.naxod.com/luca/videomator/issues

Categories:
  - Multimedia
  - Audio
  - Music
  - Video

AntiFeatures:
  - NonFreeNet

RequiresRoot: No

AutoName: Videomator
AutoSummary: Open source audio editor for Android
```

---

<p align="center">
  Made with ❤️ by <a href="https://github.com/naxodlab">Naxod Lab</a>
  <br><br>
  <a href="https://git.naxod.com/luca/videomator">
    <img src="https://img.shields.io/github/stars/naxodlab/videomator?style=social" alt="GitHub Stars"/>
  </a>
  <a href="https://f-droid.org/en/packages/org.videomator/">
    <img src="https://img.shields.io/f-droid/v/org.videomator" alt="F-Droid Version"/>
  </a>
  <a href="https://f-droid.org/en/packages/org.videomator/">
    <img src="https://img.shields.io/f-droid/dm/org.videomator" alt="F-Droid Downloads"/>
  </a>
  <a href="https://git.naxod.com/luca/videomator/blob/main/LICENSE">
    <img src="https://img.shields.io/github/license/naxodlab/videomator" alt="License"/>
  </a>
</p>

---

*Last updated: 2026-09-17*
*Documentation: [docs/](docs/)
*Source: [GitHub](https://git.naxod.com/luca/videomator)
*Support: [GitHub Discussions](https://git.naxod.com/luca/videomator/discussions)
