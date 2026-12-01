# AutoFlappy Mobile
Android port of [AutoFlappy](https://github.com/itsmarsss/auto-flappy) by itsmarsss.
Modified version, 2026-11-30. Licensed under GPL-3.0 (see LICENSE). No warranty.

## Get the APK
1. Create a new GitHub repository and upload everything in this folder, including `.github`.
2. Open the **Actions** tab and wait for **Build APK** to finish.
3. Download the **AutoFlappy-apk** artifact, unzip it, and install `app-debug.apk`.

Needs Android 8.0 or newer. The in-app guide explains setup.

Works with Flappy-style games where the bird and pipes have distinct, steady colours.

## Changes from the desktop version
- Screen capture and accessibility taps replace Java's Robot class.
- Six-point setup on a frozen screenshot replaces typed coordinates.
- Finds pipes by colour and predicts the bird's fall.
- Volume Down and STOP controls, notification controls and automatic safety stops.
- Problem report in the app, and emulator tests on every build.
