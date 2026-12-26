# Android checks

Use the dedicated `Doomscrollers_API_35` AOSP x86_64 test emulator on port 5554. Do not run these scenarios on a personal phone. The opt-in checks change settings, replace the test app’s optional model and inject synthetic touches. Leave emulator audio enabled for microphone tests. The host microphone can stay off.

## Build and install

Run from the project root with JDK 21 in `JAVA_HOME`, Android SDK 36 and Build Tools 35.0.0. All debug scenarios require a debug install and matching test APK.

```powershell
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug
$env:ANDROID_HOME = "$env:LOCALAPPDATA/Android/Sdk"
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"
& $adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
& $adb -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
& tools/verification/Install-TouchTargets.ps1
$runner = 'app.doomscrollers.test/androidx.test.runner.AndroidJUnitRunner'
& $adb -s emulator-5554 shell am instrument -w $runner
```

The first launch of a clean installation requires internet access for the 45.4 MB Tiny model. For the setup test, run the command below **before** the default instrumentation command above, while the app is still unopened. It cancels the first transfer, recreates Home, checks manual retry, verifies every installed file and opens the native engine. After a failed or canceled attempt, use the Home retry control before running the other suites.

```powershell
& $adb -s emulator-5554 shell am instrument -w -e setup true -e class app.doomscrollers.TinySetupDeviceTest $runner
```

For a manual offline test, open a fresh install in airplane mode. Confirm Retry appears and no permissions are requested. Reopen online and confirm it waits for Retry. After setup, force-stop, return to airplane mode, reopen and verify Start listening is available. To test an upgrade, install over a signed 0.1 build that has already used Tiny. Keep the emulator offline and check that the existing verified files are accepted.

The original PNGs remain under `assets/pets`. The runtime copies use lossless WebP. For artwork updates use `cwebp -quiet -exact -lossless -m 6 -q 100 input.png -o output.webp` for each pet. Match the decoded RGBA hashes, including transparent pixels. Keep the frame map synchronized with the original, changing only the format field.

Each invocation ends the app process. For opt-in `GestureDeviceTest`, `OverlayDeviceTest`, `VoiceDeviceTest` or `AudioDeviceTest`, open Android Accessibility → Doomscrollers and switch the service off. Start the selected test and turn the service on while it waits for Android to bind it. Finish within 60 seconds. Use the matching class name in each run. The test runner uses Android's option to leave other accessibility services active.

```powershell
& $adb -s emulator-5554 shell am instrument -w -e targets true -e class app.doomscrollers.AudioDeviceTest $runner
```

## Speech trials

`Test-OfflineSpeech.ps1 -Download` downloads Small from the publisher after a cancellation test. Omit `-Download` for repeat trials with Small installed. The script uses Windows OneCore Heera, Ravi and Zira with FFmpeg, switches the emulator offline, checks for no default network and runs both models over the same samples. It restores the previous radio settings. Counts are for synthetic inputs only. The trial prints counts and case indices, never recognized text. Generated files live under ignored `.gradle/samples` and in the emulator’s test directory. None ship in the app.

[Moonshine’s quantization notes](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/docs/models/quantization.md) describe the INT8 weights. The eight English files for each size follow the [v0.1.6 catalog](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/core/moonshine-model-catalog.cpp), excluding the optional word alignment decoder. Files were checked against [upstream CRC32C and size metadata](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/core/moonshine-model-file-metadata.generated.cpp) before pinning SHA-256. [License details](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/docs/license.md) and the license texts under `app/src/main/assets/licenses` cover the bundled dependencies.

The separate microphone test uses the Android Emulator SDK's [injectAudio RPC](https://android.googlesource.com/platform/prebuilts/android-emulator/+/master/linux-x86_64/lib/emulator_controller.proto) in real time. Generate the Python bindings once. The helper reads the dedicated emulator's local authorization in memory and does not print it.

```powershell
python -m pip install --target .gradle/grpc-deps grpcio-tools==1.78.0
$env:PYTHONPATH = "$PWD/.gradle/grpc-deps;$PWD/.gradle"
$lib = "$env:ANDROID_HOME/emulator/lib"
python -m grpc_tools.protoc "-I$lib" --python_out=.gradle --grpc_python_out=.gradle "$lib/emulator_controller.proto"
& $adb -s emulator-5554 shell pm grant app.doomscrollers android.permission.RECORD_AUDIO
& $adb -s emulator-5554 shell am instrument -w -e inject true -e class app.doomscrollers.MicrophoneDeviceTest $runner
```

During the 11-second capture, run `python tools/verification/inject_speech.py .gradle/samples/Zira-4-48000.pcm` in a second shell with the same `PYTHONPATH`. The emulator receives mono 48 kHz PCM. The app records mono 16 kHz PCM. An assertion verifies real speech onset and completion.

## Offline voice commands

On API 35, reset the disposable target’s notification choice before VoiceDeviceTest. The test checks the guard while a real permission prompt is present and dismisses it with Back. It never dispatches a gesture to that prompt.

```powershell
& $adb -s emulator-5554 shell pm clear-permission-flags test.touch.first android.permission.POST_NOTIFICATIONS user-set user-fixed
& tools/verification/New-CommandSamples.ps1
& $adb -s emulator-5554 push .gradle/commands /data/local/tmp/
& $adb -s emulator-5554 shell cmd connectivity airplane-mode enable
& $adb -s emulator-5554 shell svc wifi disable
& $adb -s emulator-5554 shell am instrument -w -e corpus true -e small false -e class app.doomscrollers.CommandTrialTest $runner
& $adb -s emulator-5554 logcat -d -s System.out:I | Select-String 'Command trial'
```

Run the microphone checks with both gain settings. These verify routing and cleanup on the emulator. Measure acoustic cancellation on a physical phone.

```powershell
& $adb -s emulator-5554 shell am instrument --user 0 -w -e targets true -e class app.doomscrollers.MicrophoneDeviceTest $runner
```

**Speaker audio** — Doomscrollers always requests Android echo cancellation and noise suppression. It uses communication mode and the phone speaker when there’s no active call or connected headset. Android may change how playback sounds. Doomscrollers never sets media volume, requests audio focus or captures another app’s playback.

In **Settings → Speech**, **Disable automatic gain** is off by default. This lets Android manage mic volume, like profile D in 0.5. Turn the switch on to request fixed gain, like E, if quiet background voices are getting louder. Changing it while listening restarts the microphone. Your device may not expose or honor every effect. Voice sensitivity stays separate.

To compare, play the same spoken Reel at the same volume and distance for ten seconds without speaking. Return to Speech before muting and check the mic peak and speech percentage. Then try **next** and **previous** separately. Repeat with the switch changed. These in-memory readings include your voice and reset on mute, restart or Stop. On Android 8–12 the readings can include media routed to headphones.

Use `-e small true` with Small already installed for the paired run. Restore the emulator’s radio settings afterward. Add `-e taps true` for just the four single-tap and two double-tap phrases. Each voice uses 26 positive and 20 negative cases. Timing is the median of the slowest inference block per recording. It excludes the time spent waiting for speech and the quiet boundary.

[Android can filter sensitive events](https://developer.android.com/reference/android/view/accessibility/AccessibilityEvent#isAccessibilityDataSensitive()). Obtaining [focused window metadata](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#getWindows()) requires Android’s window-content capability. Production checks window IDs, ownership, type and geometry. Screen inspection with UiAutomation belongs only to the test APK.

For live runs with the foreground service, verify `adb shell dumpsys audio` lists a 16 kHz active recorder before playing a sample. On emulator 37.3.10, some new recorder sessions received silence until the virtual microphone was connected at recorder startup. Tap the pet to mute, run the following command, and tap to resume while the six seconds of silence are streaming. Keep the host microphone off.

```powershell
[IO.File]::WriteAllBytes("$PWD/.gradle/quiet.pcm", [byte[]]::new(576000))
python tools/verification/inject_speech.py .gradle/quiet.pcm
```

With the first test app focused, play the following files in order and check `adb logcat -s test.touch.first:I`. Expect one up swipe, three rejected inputs, one double tap, a muted notification and no further touches. The two tap pairs and one swipe make six touch events.

```powershell
foreach ($clip in 'Zira-4','Zira-31','Heera-27','Ravi-32','Zira-13','Heera-19','Ravi-4') {
    python tools/verification/inject_speech.py ".gradle/commands/$clip-48000.pcm"
    Start-Sleep -Milliseconds 550
}
```

## Optional Jev

JevDeviceTest uses a disposable random credential, Android Keystore and a fake transport. Run JevVoiceDeviceTest with the same explicit opt-in and two fixtures as VoiceDeviceTest. Both skip test-key changes if a key is already configured. No API credentials belong in instrumentation arguments. The production client follows the [System One schema](https://api.typesafe.ai/openapi.json), [Noul](https://docs.typesafe.ai/primitives/noul) and [Choice](https://docs.typesafe.ai/primitives/choice) with the [pinned Jev model](https://typesafe.ai/blog/jev-1-16). The key test calls the models endpoint, which can return aliases alone. It verifies authentication. Only a classification verifies the pinned model. Sharing is off by default.

## Media and wake-word trial

Install Small, prepare the command set, then use the same offline test setup. These synthetic clips simulate playback reaching the mic at one quarter amplitude. The test also checks prefixed requests, negatives and repetitions. The paired runs use the same input on both model sizes.

```powershell
& tools/verification/New-SpeechSamples.ps1 -Folder .gradle/buddy -Phrases @('Buddy next','Buddy back','Buddy double tap','Buddy mute','Buddy do not tap','Buddy next next')
& $adb -s emulator-5554 push .gradle/buddy /data/local/tmp/
& $adb -s emulator-5554 shell am instrument -w -e corpus true -e class app.doomscrollers.PlaybackDeviceTest $runner
& $adb -s emulator-5554 logcat -d -s System.out:I | Select-String 'Media simulation'
```

A literal command in media is deliberately indistinguishable from the user’s voice in direct mode. Treat counts as a short stress test. Measure real false triggers per hour and power on the intended phone, comparing playback alone with listening for the same duration at fixed brightness and volume. Repeat via the speaker and headphones, with echo cancellation on and off where supported.
