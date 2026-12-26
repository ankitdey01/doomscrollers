param([switch]$Download)
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA/Android/Sdk" }
function Invoke-TestAndroid {
    # Windows PowerShell reports adb's normal stderr progress as an error when redirected.
    $ErrorActionPreference = 'Continue'
    & "$sdk/platform-tools/adb.exe" -s emulator-5554 @args
    if ($LASTEXITCODE) { throw 'ADB failed' }
}
function Invoke-SpeechTest([string]$Case, [string]$Option) {
    $result = Invoke-TestAndroid shell am instrument -w -e $Option true -e class "app.doomscrollers.$Case" app.doomscrollers.test/androidx.test.runner.AndroidJUnitRunner
    $result
    if (($result -join ' ') -notmatch 'OK \(1 test\)') { throw "$Case failed" }
}
if ((Invoke-TestAndroid emu avd name) -notcontains 'Doomscrollers_API_35') { throw 'Expected dedicated emulator' }
& "$PSScriptRoot/New-SpeechSamples.ps1"
Invoke-TestAndroid push "$PSScriptRoot/../../.gradle/samples" /data/local/tmp/
if ($Download) {
    Invoke-SpeechTest 'SmallModelDeviceTest#cancelRetryAndInstall' 'download'
}
$wasOffline = (Invoke-TestAndroid shell cmd connectivity airplane-mode) -eq 'enabled'
$wifi = (Invoke-TestAndroid shell settings get global wifi_on) -eq '1'
try {
    Invoke-TestAndroid shell cmd connectivity airplane-mode enable
    Invoke-TestAndroid shell svc wifi disable
    Start-Sleep -Seconds 2
    $network = Invoke-TestAndroid shell dumpsys connectivity | Select-String 'Active default network:'
    if ("$network" -notmatch 'network: none') { throw 'Expected no default network' }
    Invoke-SpeechTest SpeechTrialTest trials
    Invoke-TestAndroid logcat -d -s System.out:I | Select-String 'Offline speech small=' | Select-Object -Last 6
} finally {
    if (!$wasOffline) { Invoke-TestAndroid shell cmd connectivity airplane-mode disable }
    if ($wifi) { Invoke-TestAndroid shell svc wifi enable }
}
