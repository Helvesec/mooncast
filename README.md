<div align="center">

<p>
  <a href="https://mooncast.dev">
    <img src="docs/img/mooncast-wordmark.svg" width="280" alt="MoonCast">
  </a>
</p>

<p><strong>AirPlay on your Android TV.</strong></p>

<p>
  <a href="#get-started"><img src="https://img.shields.io/badge/Android_TV-11%2B-FA093E?style=flat-square" alt="Android TV 11 or newer"></a>
  <a href="#modules"><img src="https://img.shields.io/badge/core-Java_17-FA093E?style=flat-square" alt="Core: Java 17"></a>
  <a href="#license"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-FA093E?style=flat-square" alt="License: GPL-3.0-or-later"></a>
</p>

<p><a href="https://mooncast.dev/en/">Website &amp; demos</a> · <a href="https://mooncast.dev/en/privacy/">Privacy policy</a></p>

<p>
  <a href="#features">Features</a> ·
  <a href="#get-started">Get started</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#build">Build</a> ·
  <a href="#verification">Verification</a> ·
  <a href="#modules">Modules</a> ·
  <a href="#documentation">Documentation</a> ·
  <a href="#license">License</a>
</p>

</div>

MoonCast is a free AirPlay receiver for **Android TV and Google TV**. Send music, videos and photos from an iPhone, iPad or Mac to your TV, or mirror the device's screen. No account, no advertising and no analytics.

<a id="features"></a>

## ✨ Features

| From your device | On your TV |
|---|---|
| 🎵 Music | A full-screen music view, with an optional panel on the TV home screen after you allow “Display over other apps”. |
| 🎬 Videos | Playback of videos sent over AirPlay. |
| 🖼️ Photos | Photo display. |
| 📱 Screen mirroring | Your iPhone, iPad or Mac screen displayed on the TV. |

DRM-protected video is unsupported. See the [website](https://mooncast.dev/en/#installer) for the current usage and installation information.

<p align="center">
  <img src="docs/img/musique-en-720.gif" width="720" alt="MoonCast full-screen music player on Android TV as the album cover rotates into view">
</p>
<p align="center">
  <sub>Album cover: <a href="https://commons.wikimedia.org/wiki/File:Milky_Way_over_Spatter_Cones_(36257762063).jpg">Milky Way over Spatter Cones</a> by NPS / Jacob W. Frank (public domain). Opening background: Boathouse on a mountain lake by Luca Bravo (CC0 1.0), bundled with the app.</sub>
</p>

<a id="get-started"></a>

## 🚀 Get started

MoonCast requires **Android TV 11 or newer**; Google TV is supported. Your phone, tablet or Mac and the TV exchange content over the local network.

Open MoonCast on the TV, then choose the TV in **AirPlay** or **Screen Mirroring** on your iPhone, iPad or Mac. If an AirPlay code appears on the TV, enter it on the sending device.

The [website](https://mooncast.dev/en/#installer) currently lists Google Play and source distribution as coming soon. To build from this checkout, follow the [build instructions](#build) below.

<a id="privacy"></a>

## 🔒 Privacy

MoonCast sends no data to HELVESEC. A phone, tablet or Mac and the TV exchange content and commands over the local network. When media is supplied as a web address, the TV may contact the media server named by the sender.

See the [privacy page](https://mooncast.dev/en/privacy/) for details.

<a id="build"></a>

## 🛠️ Build

You need:

- JDK 17 through 24
- Python 3
- Android SDK Platform 35 with Android SDK Build-Tools 35

The repository uses Gradle Wrapper 8.14.3 and Android Gradle Plugin 8.10.1. Gradle 8.14.3 does not support running on JDK 25 or later. Dependencies are locked and verified by Gradle metadata.

Run commands from the repository root, using the Gradle wrapper.

<a id="verification"></a>

## 🧪 Verification

Run the tests and build the debug application:

```sh
python3 -m unittest discover -s bench -p 'test_*.py' -v
./gradlew :core:test :harness:test :app:assembleDebug :app:testDebugUnitTest
```

Run lint and build the release artifacts:

```sh
./gradlew :app:lintDebug :app:lintRelease :app:assembleRelease :app:bundleRelease
```

CI runs the same checks on pull requests and on `main`.

<a id="modules"></a>

## 🧩 Modules

| Module | Contents |
|---|---|
| `core` | Pure Java 17. Protocol, session and media processing, including ALAC. |
| `harness` | A JVM receiver, a test sender and end-to-end tests. |
| `app` | The Android TV application. |
| `bench` | Local emulator and interoperability benches. |

<a id="documentation"></a>

## 📚 Documentation

- [Website and demos](https://mooncast.dev/en/) — music, video, photos and screen mirroring.
- [Privacy policy](https://mooncast.dev/en/privacy/) — local storage, network access and permissions.
- [Bubble placement contract](docs/bubble-placement.md) — integration for Android TV launchers.
- [Contributor guide](AGENTS.md) — module boundaries, verification and contribution rules.

The selected Android TV launcher can suggest a temporary place for the music bubble. Version 2 of the placement contract also lets it display an AirPlay card that fills its frame. Only the selected launcher can use this interface. It withdraws its request when its screen goes out of view. Placement needs no additional viewer permission. The ordinary bubble sits at bottom-left by default.

<a id="license"></a>

## ⚖️ License

Copyright (C) 2026 Sidney Sissaoui

MoonCast is free software: it is licensed under the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. SPDX identifier: `GPL-3.0-or-later`. The full text is in [LICENSE](LICENSE).

The third-party libraries, fonts and images bundled with the app keep their own licenses. They're listed in [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES), and their license texts are in `app/src/main/assets/licenses/`, which is also packaged inside the app. Two of the landscape photos are under the Unsplash License, which isn't a free license: for them, that folder has a summary of it and the address of its full terms.

## 🌙 About

Made by HELVESEC in Geneva, Switzerland.

AirPlay, iPhone, iPad and Mac are trademarks of Apple Inc. Android TV and Google TV are trademarks of Google LLC. MoonCast is not affiliated with or endorsed by Apple or Google.
