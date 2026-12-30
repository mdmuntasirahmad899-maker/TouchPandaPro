# Touch Panda Pro

Keyboard, gamepad and mouse to touch mapper for Android 10+. Kotlin, framework APIs only, no root.

**Build status: the core logic is unit tested. The Android code has not yet been compiled or run on a device.**

## Get the APK

**Android Studio:** File → Open this folder, let it sync, then Build → Build APK(s).
Output: `app/build/outputs/apk/debug/app-debug.apk`.

**Without a computer setup (GitHub):** create a repository, upload the *contents* of this folder
(including the hidden `.github` folder), open the **Actions** tab, run **Build APK**, and download
the `TouchPandaPro-debug-apk` artifact. Unzip it to get the APK.

**Command line:** `./gradlew testDebugUnitTest assembleDebug` (JDK 17+, Android SDK 35).

A debug APK is for your own testing. For distribution, sign a release build with your own key.

## Permissions

Only the Accessibility Service: key filtering, gesture dispatch and overlays. No internet,
storage or "draw over apps" permission. Sideloaded installs on Android 13+ may need
App info → ⋮ → Allow restricted settings.

## Limits

| Input | Android 10–13 | Android 14+ |
|---|---|---|
| Keyboard keys, gamepad buttons | yes | yes |
| Analog sticks, axis D-pad and triggers | no | yes |
| Mouse buttons and movement | no | experimental |

* A real finger on the screen cancels injected touches; held ones are pressed again shortly after.
* Android 17 Advanced Protection blocks non-accessibility tools from the Accessibility API.
* Many online games ban input mappers. This app does not try to avoid detection.
* Google Play restricts Accessibility API use and requires a declaration and disclosure.
  A name close to an existing product may also be rejected; check before publishing.

## Code map

`core/` mapping logic and multi-touch engine (pure Kotlin, tested) · `data/` profile storage ·
`service/` accessibility service, overlays, editor · `ui/` screens.

## Device test checklist

1. Enable the service; open Test pad; show the panel; Start mapping.
2. Space taps JUMP. Hold W and Ctrl together: two fingers.
3. Arrow keys drag inside LOOK. F8 pauses and every finger lifts.
4. Edit layout: drag, resize, bind, save; rotate and check portrait.
5. Create, copy, load, delete a profile; restart the app and confirm it persists.
6. Android 14+: sticks, then mouse capture.
