# Doomscrollers 1.0

A floating pet for hands-free taps and swipes. The signed APK runs on Android 8.0 or newer on ARM64 devices with a microphone. English recognition works offline after a one-time model download. No account is required.

## Install and start

1. Download [Doomscrollers.apk](https://github.com/ankitdey01/doomscrollers/releases/download/v1/Doomscrollers.apk) and compare its SHA-256 with the [checksum](https://github.com/ankitdey01/doomscrollers/releases/download/v1/Doomscrollers.apk.sha256). On Windows, run `Get-FileHash .\Doomscrollers.apk` in the download folder. Open the APK on your phone. If prompted, allow [installation from this source](https://support.google.com/android/answer/9457058?hl=en) only for the trusted file manager, then turn that permission back off.
2. Open Doomscrollers while online. Home shows **Downloading Tiny**, the percentage and a progress bar. The app downloads 45.4 MB from Moonshine and verifies all eight files before enabling Start. You can pick a pet while it downloads. Cancel pauses setup and discards the partial copy. Use **Download Tiny** or **Retry download** to start over. If you see Retry, check your connection and free storage. Your microphone stays off during setup.
3. Choose a pet. Tap **Start listening → Open Accessibility** and enable **Doomscrollers**. Android grants screen access along with gesture control. The app checks the focused window’s identity and size to avoid acting on dialogs or after app changes. It never reads screen text or controls. If Android blocks setup, review [restricted settings](https://support.google.com/android/answer/12623953?hl=en) and proceed only if you trust this build.
4. Return to Doomscrollers, tap **Start listening → Continue**, and allow microphone access while using the app. Allow notifications for Mute and Stop controls. Listening continues over other apps until muted, suspended or stopped.
5. Open an ordinary full-screen app with a scrollable list. Close the keyboard. Say **next** once, wait for the swipe, then try **back**.

**Upgrading** — Install over the previous signed version to keep your settings and any verified Tiny files. No download is needed if Tiny was already installed. Uninstalling or clearing app storage removes downloaded models.

## Controls

Tap the floating pet to mute or resume. Hold it for quick controls. Drag to move it or drop it on the dismiss target to stop. Locking the phone suspends listening. Check the pet and notification after unlocking. If Android stopped the service, start it again from Home.

**Check that mute took effect.** Voice mute was missed during a signed emulator trial. Look for the sleeping pet or **Microphone muted** in the notification. If the app still says **Listening**, tap the pet to mute or use **Stop**.

Say one complete phrase at a time. In offline mode, say **next** on its own. Extra words such as **next reel** prevent a match. Say **two x** or **one x** for the speed commands.

| Say | Default result |
|---|---|
| Up, next, skip | Swipe up |
| Down, previous, back | Swipe down |
| Left, swipe | Swipe left (right to left) |
| Right | Swipe right |
| Tap, pause, play, resume | Tap the center. Playback depends on the receiving app. |
| Double tap, like | Two taps, which can like a post |
| 2x, hold, double, fast, faster | Hold near the right edge for a limited time. This can invoke a different action in some apps. |
| 1x, normal, slow, slower | Release the hold |
| Speed | Start a hold or release the current one. After timeout, the next speed command starts a new hold. |
| Mute | Suspend listening until you resume by touch |

**Speaker audio can trigger gestures.** Mute or stop before opening sensitive screens. In **Settings → Commands**, disable unwanted actions, adjust mappings, cooldown and gesture limits, or turn on **Require “Buddy” first**. Say “Buddy next” in one breath. The prefix can reduce accidental actions, though it can also miss legitimate requests. Anyone nearby can speak a command.

For missed requests, check the microphone status in **Settings → System**, wait for the app window to settle, then try one short phrase. Split-screen, the keyboard, system dialogs and some apps can prevent gestures. A gesture already sent to Android cannot be recalled.

## Speech and privacy

**Speaker audio** — Doomscrollers always requests Android echo cancellation and noise suppression. It uses communication mode and the phone speaker when there’s no active call or connected headset. Android may change how playback sounds. Doomscrollers never sets media volume, requests audio focus or captures another app’s playback.

In **Settings → Speech**, **Disable automatic gain** is off by default. This lets Android manage mic volume, like profile D in 0.5. Turn the switch on to request fixed gain, like E, if quiet background voices are getting louder. Changing it while listening restarts the microphone. Your device may not expose or honor every effect. Voice sensitivity stays separate.

To compare, play the same spoken Reel at the same volume and distance for ten seconds without speaking. Return to Speech before muting and check the mic peak and speech percentage. Then try **next** and **previous** separately. Repeat with the switch changed. These in-memory readings include your voice and reset on mute, restart or Stop. On Android 8–12 the readings can include media routed to headphones.

- **Speech** uses Moonshine Tiny locally. The optional Small download needs about 142 MB of data. The app verifies it before switching. You can cancel, retry, remove it or return to Tiny. Both models work offline. Echo cancellation depends on the phone.
- **Jev** starts off. For optional cloud interpretation, add your own TypeSafe key in **Settings → Jev**, test it, then enable **Share unmatched commands**. Only unmatched candidate text goes to TypeSafe for classification. It can include nearby speech and incur charges. Local matches bypass Jev. The app keeps audio on the device and saves neither audio nor transcripts.
- The personal key is encrypted using Android Keystore and excluded from backups. **Remove key** deletes the local copy. Revoke any exposed key with the provider.
- To disable everything, tap **Stop**, then turn off the Doomscrollers service in Android Accessibility. Uninstalling clears local preferences, both downloaded models and the saved key.

## Build and sign on Windows

[Android CI](https://github.com/ankitdey01/doomscrollers/actions/workflows/ci.yml) runs unit tests and lint for both variants on branch pushes and pull requests. It builds the debug, instrumentation and unsigned release APKs. Device tests and release signing run locally.

Use JDK 21 in `JAVA_HOME`, Android SDK 36 and Build Tools 35.0.0. Set `ANDROID_HOME` to the SDK directory. Run from the project root.

```powershell
.\gradlew.bat assembleDebug assembleDebugAndroidTest assembleRelease testDebugUnitTest testReleaseUnitTest lintDebug lintRelease
.\tools\Sign-Release.ps1
```

The release build targets ARM64 only. Debug also includes x86-64 for the emulator. Native libraries are compressed for download and extracted by Android during installation. Keep the R8 mapping file in `app/build/outputs/mapping/release` for diagnostics.

The script signs and verifies the APK, checks alignment and writes the APK and checksum to `dist`. The release key lives outside the project in `%USERPROFILE%\.android\doomscrollers-release`. Back up `release.p12` and its password securely and separately. The encrypted `password.dpapi` depends on the original Windows profile. Copying that file alone does not provide portable recovery.

Keep the same [signing key](https://developer.android.com/studio/publish/app-signing) and increase `versionCode` for updates. Only use `-CreateKey` for the first release of a new signing identity. If the first generation was interrupted before a keystore was written, the switch can retry using the saved password. For an existing release, restore missing signing files from backup.

See the [device test guide](tools/verification/README.md), [verification results and remaining hardware checks](tasks/todo.md) and [bundled license notices](app/src/main/assets/licenses).
