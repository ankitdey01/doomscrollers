param([string]$Serial = 'emulator-5554')
$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^emulator-[0-9]+$') { throw 'Use a test emulator' }
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA/Android/Sdk" }
$build = "$sdk/build-tools/35.0.0"
$platform = "$sdk/platforms/android-36/android.jar"
$work = "$PSScriptRoot/../../.gradle/targets"
New-Item -ItemType Directory -Force $work | Out-Null
Push-Location $work
try {
    & "$env:JAVA_HOME/bin/javac.exe" --release 11 -classpath $platform -d . "$PSScriptRoot/TouchActivity.java"
    if ($LASTEXITCODE) { throw 'javac failed' }
    & "$build/d8.bat" --lib $platform --min-api 26 test/gestures/TouchActivity.class
    if ($LASTEXITCODE) { throw 'd8 failed' }
    foreach ($name in 'first', 'second') {
        @"
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.touch.$name">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <application android:label="Touch $name" android:theme="@android:style/Theme.Material.NoActionBar">
        <activity android:name="test.gestures.TouchActivity" android:exported="true"/>
    </application>
</manifest>
"@ | Set-Content AndroidManifest.xml -Encoding ascii
        & "$build/aapt.exe" package -f -M AndroidManifest.xml -I $platform -F unsigned.apk
        if ($LASTEXITCODE) { throw 'aapt failed' }
        & "$build/aapt.exe" add unsigned.apk classes.dex
        & "$build/zipalign.exe" -f 4 unsigned.apk aligned.apk
        & "$build/apksigner.bat" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out "$name.apk" aligned.apk
        if ($LASTEXITCODE) { throw 'Fixture debug signing failed' }
        & "$sdk/platform-tools/adb.exe" -s $Serial install -r "$name.apk"
        if ($LASTEXITCODE) { throw 'Install failed' }
    }
} finally {
    Pop-Location
}
