# The Sentinel Remaster for iOS

A native iPhone/iPad app for iOS 15+, bundle ID **org.ax1.sentinel**. Uses Apple's
Metal, Core Motion, UIKit, AVFoundation and JavaScriptCore frameworks; no external
libraries, package manager or WebView. All required source assets are included here.

## Build

On a Mac with Xcode and Python 3, open **TheSentinel.xcodeproj** directly.
Select the **TheSentinel** scheme and your iPhone, choose your development team
under **Signing & Capabilities**, then Run. Use a bundle identifier your team can
register. Xcode prepares the game assets automatically; no Make or terminal command
is needed. Accept the Metal Toolchain download if Xcode offers it. Local signing
settings are preserved during asset preparation.

If you prefer the terminal, run `make` without arguments from this folder to build
an unsigned simulator app; for a signed device build
with provisioning already set up, run `make device TEAM=ABCDE12345`.
Outputs are under `build/xcode/Build/Products/`. Generated assets and outputs are
ignored. `tools/prepare.py` also generates the Xcode project and shared scheme;
developers can change that generator and run `make prepare` to add native files or
alter project settings. This regeneration is not needed for ordinary builds.

The repository's root `codemagic.yaml` provides the **iOS simulator (unsigned)**
workflow on a cloud Mac. It prepares the assets, compiles the native app and Metal
shaders, launches it on an iPhone simulator, and saves a simulator app ZIP, build
log and launch screenshot. Start it explicitly in Codemagic; ordinary pushes do
not trigger cloud builds. No Apple signing credentials are needed for this
workflow. Its simulator app cannot be installed on an iPhone; device distribution
requires a signed build. Native compilation and launch on an iPhone 18 Pro simulator
have passed in Codemagic. Actual motion aiming and gameplay still need device validation.

## Play

Tap the title to preview the highest unlocked landscape (0000 initially), then tap
to enter. Hold the phone horizontally, pointing straight ahead, for half a second.
Turn and tilt the phone to look and aim; roll also rotates the scene.

- **Absorb:** bottom left. **Transfer:** top left.
- **Tree / Boulder / Robot / Hyperspace:** icons down the right edge, costing
  1 / 2 / 3 / 3 energy.
- **Center:** reset pitch and roll while retaining horizontal bearing.
- **Map:** overview; tap Map to return.
- **Pause:** resume, restart, title and sound controls.
- **Levels:** select an unlocked landscape or reset saved progress during preview.

Select supporting squares or their top boulder's faces, rather than object bodies.
Each absorption removes one top object. Absorb the Sentinel, create a robot on its
pedestal, transfer, then hyperspace to win. Progress and a suspended session are
saved locally. Gameplay and sound pause on loss of focus; resume explicitly.
Transfers aim back at the previous robot, including its elevation. Motion aiming
continues from that view. Hyperspace keeps the current view direction.
Simulator builds offer drag-to-look; physical devices use Core Motion.
