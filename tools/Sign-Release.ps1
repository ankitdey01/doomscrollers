# Windows only. First release requires explicit creation to prevent accidental key rotation.
param([switch]$CreateKey)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = Split-Path $PSScriptRoot -Parent
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA/Android/Sdk" }
$tools = "$sdk/build-tools/35.0.0"
$source = "$root/app/build/outputs/apk/release/app-release-unsigned.apk"
$out = "$root/dist"
$name = 'Doomscrollers.apk'
$dest = "$out/$name"
$candidate = "$out/app-candidate.apk"
$private = "$HOME/.android/doomscrollers-release"
$store = "$private/release.p12"
$protected = "$private/password.dpapi"
if (!(Test-Path -LiteralPath $source)) { throw 'Run gradlew.bat assembleRelease first.' }
if (!$env:JAVA_HOME) { throw 'Set JAVA_HOME to JDK 21.' }
New-Item -ItemType Directory -Force $out | Out-Null
function Confirm-Exit([string]$operation) {
    if ($LASTEXITCODE -ne 0) { throw "$operation failed with exit code $LASTEXITCODE" }
}
foreach ($file in @("$env:JAVA_HOME/bin/keytool.exe", "$tools/apksigner.bat", "$tools/zipalign.exe")) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing $file" }
}
& "$tools/zipalign.exe" -c -P 16 4 $source
Confirm-Exit 'Alignment'
$hasStore = Test-Path -LiteralPath $store
$hasPassword = Test-Path -LiteralPath $protected
if ($hasStore -and !$hasPassword) { throw 'Missing password.dpapi. Restore it from the signing backup.' }
if ($hasStore -and $CreateKey) { throw 'Release key already exists. Omit -CreateKey.' }
if (!$hasStore -and !$CreateKey) {
    throw 'Missing release.p12. Restore it for updates. Only use -CreateKey for a first release or to retry its creation.'
}
try {
    if (!$hasPassword) {
        New-Item -ItemType Directory -Force $private | Out-Null
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
        & icacls.exe $private /inheritance:r /grant:r "*${sid}:(OI)(CI)F" | Out-Null
        Confirm-Exit 'Private directory permissions'
        $random = [byte[]]::new(36)
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($random) } finally { $rng.Dispose() }
        $secure = ConvertTo-SecureString -String ([Convert]::ToBase64String($random)) -AsPlainText -Force
        [Array]::Clear($random, 0, $random.Length)
        ConvertFrom-SecureString $secure | Set-Content -LiteralPath $protected -Encoding ASCII
    }
    $password = Get-Content -LiteralPath $protected | ConvertTo-SecureString
    $env:DOOMSCROLLERS_SIGN_PASS = [Net.NetworkCredential]::new('', $password).Password
    if ($CreateKey) {
        & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore $store -storetype PKCS12 -alias doomscrollers `
            -storepass:env DOOMSCROLLERS_SIGN_PASS -keyalg RSA -keysize 3072 -sigalg SHA256withRSA `
            -validity 12000 -dname 'CN=Doomscrollers Direct Release'
        Confirm-Exit 'Key creation'
    }
    & "$tools/apksigner.bat" sign --ks $store --ks-key-alias doomscrollers --ks-pass env:DOOMSCROLLERS_SIGN_PASS `
        --v4-signing-enabled false --out $candidate $source
    Confirm-Exit 'Signing'
    & "$tools/apksigner.bat" verify --verbose --print-certs $candidate
    Confirm-Exit 'Signature verification'
    & "$tools/zipalign.exe" -c -P 16 4 $candidate
    Confirm-Exit 'Signed alignment'
    Move-Item -LiteralPath $candidate -Destination $dest -Force
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $dest).Hash.ToLowerInvariant()
    "$hash  $name" | Set-Content -LiteralPath "$dest.sha256" -Encoding ASCII
    Write-Output "$hash  $dest"
} finally {
    Remove-Item Env:DOOMSCROLLERS_SIGN_PASS -ErrorAction SilentlyContinue
}
