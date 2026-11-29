# The Sentinel

**[Play The Sentinel Remaster](https://jeromea.github.io/the-sentinel/web/)** in your browser.

Explore the landscapes, absorb energy, create robots and outwit the Sentinel.
The browser remaster needs only a desktop browser, mouse and keyboard.
For motion aiming on a phone, install the native Android remaster.

## Downloads

- [Android APK](releases/sentinel-android.apk): enable installation from your browser/file manager, then open it on a compatible phone.
- [Assembly DOS executable](releases/sentinel-asm.exe): the original binary reconstructed byte for byte.
- [C DOS executable](releases/sentinel-c.exe): the unpacked C reconstruction.

For either DOS executable, copy the three `.bin` files from its project's
`resources/` folder alongside the executable, and run it in DOS or DOSBox.
The APK is a debug-signed build; updates use the same signing key.
`releases/manifest.json` records the development source commit and binary hashes.
To verify downloaded binaries, run `sha256sum -c SHA256SUMS` in `releases/`.

## Sources

Five independent implementations:

- `asm/`: annotated NASM reconstruction, including EXEPACK compression to rebuild the original DOS executable.
- `c/`: C reconstruction compiled into an unpacked DOS executable with the Linux-hosted IA-16 toolchain.
- `web/`: the standalone Three.js remaster. Open `web/index.html` in a desktop browser; no build or server is needed.
- `android/`: the native Java/OpenGL ES remaster. Move the phone to look and aim; build with a JDK, GNU Make and the Android SDK. No external libraries or Gradle required.
- `ios/`: the native Metal/Core Motion remaster, with the same phone aiming. Build with Xcode on a Mac, or use the unsigned simulator workflow in `codemagic.yaml`. Device signing is required for installation on an iPhone.

Each folder has its own build/run instructions and all required source assets.
DOS runtime resources are included with both DOS versions. Build outputs,
Android signing keys and downloaded compiler tools are ignored by Git.
