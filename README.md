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
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0-1f7a35?style=flat-square" alt="License AGPL-3.0" /></a>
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
- **Keeps score** for 301, 501, 701, Around the Clock and Cricket with up to 8 players, legs and sets, checkout hints and a spoken caller.
- **Tracks your progress.** Create player profiles and see averages, best visits and checkouts per game, week or month. Statistics cover 301, 501 and 701 and can be backed up to a file.
- **Shows the match on any screen.** Open one address in a browser on Linux, Windows or macOS to get scores, hits, the camera picture and sound.
- **Lets you correct it.** Tap a dart to change it. Hits the app is unsure about carry a question mark.
- **Runs the match from the browser.** Undo, next player, new game and all settings are on the scoreboard page. Click a dart or just start typing, for example `12`, `D18` or `T20`.
- **Calls what you want to hear.** Choose between every dart, the total, the remaining score, the next player and more, on the computer, the phone or both.
- **Remembers the match.** After a restart the app offers to resume an unfinished game.
- **Stays at home.** Pictures are processed on the phone. No account, no cloud, no ads.
- **Speaks English and German.**

<table align="center">
  <tr>
    <td align="center" width="200"><img src="docs/screenshots/calibrate-en.png" alt="Calibration" width="190" /><br/><sub>Calibration</sub></td>
    <td align="center" width="200"><img src="docs/screenshots/game-en.png" alt="Game" width="190" /><br/><sub>Game</sub></td>
    <td align="center"><img src="docs/screenshots/monitor-en.png" alt="Scoreboard in the browser" width="480" /><br/><sub>Scoreboard in the browser</sub></td>
  </tr>
</table>

<table align="center">
  <tr>
    <td align="center"><img src="docs/screenshots/correct-en.png" alt="Correcting a dart in the browser" width="410" /><br/><sub>Click a dart and type the right number</sub></td>
    <td align="center"><img src="docs/screenshots/settings-en.png" alt="Settings in the browser with a list of calls to tick" width="410" /><br/><sub>Choose what is called</sub></td>
  </tr>
</table>

## Our setup

This is what we use for testing at a real board:

| Part | What we use |
| --- | --- |
| Phone | Google Pixel 7a, main camera, plugged in while playing |
| Mount | A phone tripod, for example [this one on Amazon.de](https://www.amazon.de/dp/B0C6KDQQMD) (not an affiliate link) |
| Scoreboard | A browser on a computer in the same Wi-Fi, which also plays the sound |

How to place it:

1. Put the tripod slightly to the side, 1 to 1.5 m from the board and out of the way of the darts. The whole board must be in the picture.
2. Make sure it stands firmly. If it gets moved, pull all darts and choose "Find the board again" in the settings.
3. Light the board evenly. Dark needles on black fields are the hardest to see.
4. Keep the phone plugged in and let air reach it. When it gets hot, Android slows it down and the score appears later.

On the Pixel 7a, working out a dart takes about 0.6 to 0.9 seconds once the board is still.

## Install

Download the APK from the [releases](https://github.com/diver80/zyklop-darts/releases) and open it on the phone. You need Android 10 or newer and a 64-bit ARM device.

### Updates with Obtainium

Zyklop Darts is not on Google Play yet. Until then, [Obtainium](https://github.com/ImranR98/Obtainium/releases) can install it and tell you about new versions. It is a free app that fetches updates straight from our releases.

1. Install Obtainium on the phone.
2. Open [Add Zyklop Darts to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.zyklop.darts%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fdiver80%2Fzyklop-darts%22%2C%22author%22%3A%22diver80%22%2C%22name%22%3A%22Zyklop%20Darts%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) on the phone and confirm the import. The link goes through a page of the Obtainium project that contains ads and analytics.
3. Tap Install.

You can also add it by hand: choose Add, enter `https://github.com/diver80/zyklop-darts` and turn on "Include prereleases", because all versions so far are marked as prereleases.

### Scoreboard

Computer and phone must be on the same network, and the app must be open on the phone; in the background Android turns its camera off.

1. Open `http://zyklop.local:8080` in a browser on the computer (from version 0.5; with older versions enter the full address shown in the app).
2. The phone asks whether to connect. Both screens show the same number. Tap Allow.
3. Save the page as a bookmark.

You only do this once per browser; it remembers the access.

If the name does not work on your network, enter the full address with numbers that the app shows below it, for example `http://192.168.1.20:8080/123456`. It contains the access code, so the phone does not ask. Or tap "Share link" in the app and send the full address to the computer, for example with Quick Share or a messenger. Whoever has that link can watch and control the game on your network, so share it only with people you trust.

If `zyklop.local` does not open:

- **macOS:** allow your browser under System Settings → Privacy & Security → Local Network.
- **Linux:** the name needs Avahi with `nss-mdns`, which many desktop systems include.
- **Guest and company networks** often block such names, and sometimes all connections between devices.
- **Two phones with the app:** the second one is called `zyklop-2.local`. The start screen shows the right name.

A backup of the app contains the access code. Replace everything with the backup after reinstalling, and your browsers stay connected. Do not share the backup file publicly.

## Status

This is an early version. Version 0.4.1 runs on a Pixel 7a at a real board. So far we have played only a few rounds there and have no accuracy figure for it yet.

| Version | Throws scored correctly |
| --- | --- |
| 0.2.0 | 371 of 408 (91 %) |
| 0.3.0 to 0.4.1, with our own tip network | 399 of 408 (98 %) |

The 408 throws come from six recording sessions of the [dartscribe data set](https://huggingface.co/datasets/geforcefan/dartscribe) that we did not use for training. We did use them to choose between detection rules, so the result since 0.3.0 is probably a little too good. The dartscribe networks in the app may have seen them, and all photos show similar boards. Expect more corrections with other boards and darts, above all when one dart hides the tip of another.

The scoreboard is not encrypted. Anyone on your network who knows the address and its code can see the camera picture and change the game and the settings. It is on by default; you can turn it off on the start screen.

## Build

You need JDK 21 and Android SDK 36.

    ./gradlew :core:test :app:assembleRelease

Without our key the APK is signed with your local debug key. Android only installs it over a version with the same key, so make a backup in the app and uninstall the other version first. `release.sh` builds the APK for a release and needs the shared key, which is not in the repository.

`core/` holds geometry, detection, game rules and the scoreboard server in plain Kotlin. `app/` is the Android app, [`training/`](training/README.md) trains the tip network, and `docs/build.py` writes the website.

To measure accuracy, run `./gradlew :core:compare -Pdata=<folder with dartscribe photos> -Pmodels=app/src/main/assets`.

## License

Zyklop Darts is free software under the [GNU Affero General Public License 3.0](LICENSE). Copyright (c) 2027 Frank Hess and contributors. You may use, change and pass it on, also for money, as long as you offer the complete source code under the same license. There is no warranty. Our own code up to version 0.4.0 was published under the MIT License and stays available under it at those tags.

The networks come from or build on the work of others:

- `crossings.onnx`, `orientation.onnx`, `darts.onnx` and `darts640.onnx` (the same network for a smaller input, made with `training/shrink.py`) come from [dartscribe](https://huggingface.co/geforcefan/dartscribe) by Ercan Akyürek, also under AGPL-3.0.
- `tip.onnx` is our own network, trained on the dartscribe data set, under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

The board photos in the screenshots and videos come from the dartscribe data set (CC BY-SA 4.0).
