# AutoFlappy Mobile
Android port of [AutoFlappy](https://github.com/itsmarsss/auto-flappy) by itsmarsss.
Modified version, 2026-11-30. Licensed under GPL-3.0 (see LICENSE). No warranty.

## Get the APK
1. Create a new GitHub repository and upload everything in this folder, including `.github`.
2. Open the **Actions** tab and wait for **Build APK** to finish.
3. Download the **AutoFlappy-apk** artifact, unzip it, and install `app-debug.apk`.

Needs Android 8.0 or newer. The in-app guide explains setup.

## Changes from the desktop version
- Screen capture and accessibility taps replace Java's Robot class.
- Tap-to-pick setup replaces typed coordinates.
- Added Volume Down and STOP controls, and auto-stop when the bird is missing.
- Fixed the lowest-height check, which compared a relative position with a screen position.
- The passed-pipe check now uses the colour tolerance.
