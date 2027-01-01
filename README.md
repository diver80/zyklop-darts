<p align="center">
  <img src="docs/icon.svg" width="76" height="76" alt="Zyklop Darts" />
</p>

<h1 align="center">Zyklop Darts</h1>

<p align="center">
  <strong>One camera. Every dart.</strong><br/>
  Automatic steel dart scoring with a single Android phone, and a live scoreboard on any screen.
</p>

<p align="center">
  <a href="https://diver80.github.io/zyklop-darts/"><img src="https://img.shields.io/badge/Website-English-1f7a35?style=for-the-badge" alt="Website in English" height="34" /></a>
  &nbsp;
  <a href="https://diver80.github.io/zyklop-darts/de/"><img src="https://img.shields.io/badge/Webseite-Deutsch-1f7a35?style=for-the-badge" alt="Webseite auf Deutsch" height="34" /></a>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/code-MIT-1f7a35?style=flat-square" alt="Code under MIT License" /></a>
  <img src="https://img.shields.io/badge/Android-10%2B-1c1c1e?style=flat-square" alt="Android 10 or newer" />
  <img src="https://img.shields.io/badge/scoreboard-Linux%20%C2%B7%20Windows%20%C2%B7%20macOS-1c1c1e?style=flat-square" alt="Scoreboard on Linux, Windows and macOS" />
  <img src="https://img.shields.io/badge/status-early%20version-d63a32?style=flat-square" alt="Early version" />
</p>

<p align="center">
  <a href="https://diver80.github.io/zyklop-darts/#video">🎬 Video tour</a> ·
  <a href="https://github.com/diver80/zyklop-darts/releases">⬇️ Download</a> ·
  <a href="training/README.md">🎯 Training</a>
</p>

<p align="center">
  <a href="https://diver80.github.io/zyklop-darts/#video"><img src="docs/video/match.gif" alt="A match in Zyklop Darts: turn on the monitor view in the menu, then follow every dart on the big screen" width="800" /></a><br/>
  <sub>Click for the full 42-second video, or open the MP4 in <a href="docs/video/zyklop-darts-en.mp4">English</a> or <a href="docs/video/zyklop-darts-de.mp4">German</a>. Recorded on an emulator with demo photos.</sub>
</p>

## What it does

- **Finds the board by itself.** The calibration view shows how well every wire fits, and you can set it by hand.
- **Keeps score** for 301, 501 and 701 with up to 8 players, double-out, checkout hints and a spoken caller.
- **Shows the match on any screen.** Open one address in a browser on Linux, Windows or macOS to get scores, hits, the camera picture and sound.
- **Lets you correct it.** Tap a dart to change it. Hits the app is unsure about carry a question mark.
- **Stays at home.** Pictures are processed on the phone. No account, no cloud, no ads.
- **Speaks English and German.**

<table align="center">
  <tr>
    <td align="center" width="200"><img src="docs/screenshots/calibrate-en.png" alt="Calibration" width="190" /><br/><sub>Calibration</sub></td>
    <td align="center" width="200"><img src="docs/screenshots/game-en.png" alt="Game" width="190" /><br/><sub>Game</sub></td>
    <td align="center"><img src="docs/screenshots/monitor-en.png" alt="Scoreboard in the browser" width="480" /><br/><sub>Scoreboard in the browser</sub></td>
  </tr>
</table>

## Install

Download the APK from the [releases](https://github.com/diver80/zyklop-darts/releases) and open it on the phone. You need Android 10 or newer and a 64-bit ARM device.

For the scoreboard, open the menu in the game, choose "Show on a monitor" and enter the address in a browser on the same network.

## Status

This is an early version. Version 0.2.0 was tested only with photos and on an emulator. The code on `main` is now being tested on a Pixel 7a at a real board.

| Version | Throws scored correctly |
| --- | --- |
| 0.2.0 (released) | 371 of 408 (91 %) |
| `main`, with our own tip network | 395 of 408 (97 %) |

The 408 throws come from six recording sessions of the [dartscribe data set](https://huggingface.co/datasets/geforcefan/dartscribe) that we did not use for training. The dartscribe networks in the app may have seen them, and all photos show similar boards. Expect more corrections with other boards and darts.

The scoreboard is not encrypted. Anyone on your network who knows the address and its code can see the camera picture. It is off by default.

## Build

You need JDK 21 and Android SDK 36.

    ./gradlew :core:test :app:assembleRelease

`core/` holds geometry, detection, game rules and the scoreboard server in plain Kotlin. `app/` is the Android app, [`training/`](training/README.md) trains the tip network, and `docs/build.py` writes the website.

To measure accuracy, run `./gradlew :core:compare -Pdata=<folder with dartscribe photos> -Pmodels=app/src/main/assets`.

## License

Our own code is under the [MIT License](LICENSE). The networks are not:

- `crossings.onnx`, `orientation.onnx`, `darts.onnx` and `darts640.onnx` (the same network for a smaller input, made with `training/shrink.py`) come from [dartscribe](https://huggingface.co/geforcefan/dartscribe) by Ercan Akyürek, under [AGPL-3.0](LICENSES/AGPL-3.0.txt). An APK that contains them may only be passed on under the terms of the AGPL-3.0.
- `tip.onnx` is our own network, trained on the dartscribe data set, under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

The board photos in the screenshots and videos come from the dartscribe data set (CC BY-SA 4.0).
