# The Sentinel

**[Play The Sentinel Remaster](https://jeromea.github.io/the-sentinel/web/)** in your browser.

Explore the landscapes, absorb energy, create robots and outwit the Sentinel.
The browser remaster needs only a desktop browser, mouse and keyboard.
For motion aiming on a phone, build and install the native Android remaster.

Four independent implementations:

- `asm/`: annotated NASM reconstruction, including EXEPACK compression to rebuild the original DOS executable.
- `c/`: C reconstruction compiled into an unpacked DOS executable with the Linux-hosted IA-16 toolchain.
- `web/`: the standalone Three.js remaster. Open `web/index.html` in a desktop browser; no build or server is needed.
- `android/`: the native Java/OpenGL ES remaster. Move the phone to look and aim; build with a JDK, GNU Make and the Android SDK. No external libraries or Gradle required.

Each folder has its own build/run instructions and all required source assets.
DOS runtime resources are included with both DOS versions. Build outputs,
Android signing keys and downloaded compiler tools are ignored by Git.
