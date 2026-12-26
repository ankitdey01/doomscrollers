param(
    [string[]]$Voices = @('Heera', 'Ravi', 'Zira'),
    [string[]]$Phrases = @('Next reel', 'Go back', 'Double tap', 'Mute mic', 'Please show me the next reel', 'The sky is blue today'),
    [string]$Folder = "$PSScriptRoot/../../.gradle/samples"
)

# Local Windows OneCore TTS only. No recording, playback, account or external speech service.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$synthType = [Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType=WindowsRuntime]
$streamType = [Windows.Media.SpeechSynthesis.SpeechSynthesisStream, Windows.Media.SpeechSynthesis, ContentType=WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.IsGenericMethod -and $_.GetParameters().Count -eq 1 -and
        $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
$convert = $asTask.MakeGenericMethod($streamType)
New-Item -ItemType Directory -Path $Folder -Force | Out-Null
$synth = [Activator]::CreateInstance($synthType)
try {
    foreach ($voice in $Voices) {
        $chosen = $synthType::AllVoices | Where-Object DisplayName -eq "Microsoft $voice" | Select-Object -First 1
        if (!$chosen) { throw "No installed voice named $voice" }
        $synth.Voice = $chosen
        for ($index = 0; $index -lt $Phrases.Length; $index++) {
            $operation = $synth.SynthesizeTextToStreamAsync($Phrases[$index])
            $speech = $convert.Invoke($null, @($operation)).GetAwaiter().GetResult()
            $path = Join-Path $Folder "$voice-$index"
            $file = [IO.File]::Create("$path.wav")
            try {
                [IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($speech).CopyTo($file)
            } finally {
                $file.Dispose()
                $speech.Dispose()
            }
            foreach ($rate in @(16000,48000)) {
                ffmpeg -loglevel error -y -i "$path.wav" -af 'adelay=550:all=1,apad=pad_dur=1.3' -ar $rate -ac 1 -f s16le "$path-$rate.pcm"
                if ($LASTEXITCODE) { throw 'Audio conversion failed' }
            }
        }
        "$($chosen.Language) $voice - $($Phrases.Length) synthetic samples"
    }
} finally {
    $synth.Dispose()
}
