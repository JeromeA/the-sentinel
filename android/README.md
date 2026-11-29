# The Sentinel Remaster for Android

A native Android remaster with motion aiming: turn and tilt your phone to look
and aim. Package: **org.ax1.sentinel**. Requires Android 8.0/API 26+, OpenGL ES 3.0,
a gyroscope and a rotation-vector sensor. Works offline without permissions.
Uses only Android/Java APIs, with no external libraries, AndroidX, WebView or Gradle.

Install the [prebuilt APK](../releases/sentinel-android.apk) directly, or build below.
Rebuilding locally creates your own signing key; those builds can update an existing
installation only if signed with the same key as that installation.

## Build and install

Requires a JDK (17+ recommended; tested with 25), GNU Make, `zip`, and the Android
SDK with platform `android-37.0` and Build Tools `36.0.0`.
From this folder:

```sh
make
make install SERIAL=YOUR_DEVICE_SERIAL
```

Enable USB debugging on the phone before installing. Omit `SERIAL` when only one
device is connected. The APK is `build/TheSentinel-debug.apk`.
The SDK defaults to `$ANDROID_HOME` or `$HOME/Android/Sdk`; override as needed:

```sh
make SDK=/path/to/sdk PLATFORM=android-37.0 BUILD_TOOLS=36.0.0
```

Set `SIGNING_KEY=/absolute/path/to/debug.keystore` to reuse an existing Android
debug keystore (alias `androiddebugkey`, store/key passwords `android`). Keep the key
outside Git and retain a backup for future updates.

The build invokes `javac`, `aapt2`, `d8`, `zipalign` and `apksigner` directly.
A local debug signing key is generated in `build/` and preserved by `make clean`,
so updates can replace an installed copy. This is a debug build, not a Play Store
release. No Node or Python is needed. Assets and the SVG-to-VectorDrawable build
tool are included here; no sibling project is required.

## Play

Hold the phone in landscape. Tap the title to preview the highest unlocked
landscape (0000 initially), then tap to enter. When prompted, hold the phone
horizontally, pointing straight ahead. Play starts after half a second of holding
steady. Turn, tilt and roll the phone to aim; physical translation is not tracked.

- **Absorb:** bottom left. **Transfer:** top left, below the energy bar.
- **Tree / Boulder / Robot / Hyperspace:** icon buttons down the right edge,
  costing 1 / 2 / 3 / 3 energy respectively.
- **Center:** retain horizontal bearing and reset pitch/roll.
- **Map:** overview; tap Return to resume.
- **Pause / Android Back:** pause, restart, return to title or toggle sound.
- **Levels:** choose a saved landscape during preview. Check/cross markers show
  the latest result; Reset clears saved progress.

Aim at an object's supporting square to absorb it or transfer. A boulder's
visible face also selects its top object; absorption removes one object at a time.
Absorb the Sentinel, create a robot on its pedestal, transfer to it, then hyperspace
to win. Unlocked landscapes and results are saved on the phone.

After a transfer, aim returns to the robot you left, including its elevation.
Moving the phone continues from that view; hyperspace keeps the current view direction.
Audio and gameplay pause when the app loses focus; resume explicitly to continue.
