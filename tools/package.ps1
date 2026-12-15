param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Store = "$env:USERPROFILE/.android/debug.keystore"
)
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true
Set-Location (Split-Path -Parent $PSScriptRoot)
$tools = "$Sdk/build-tools/37.0.0"
New-Item -Path dist -ItemType Directory -Force | Out-Null
$apk = "dist/LinguaSpace-0.3-arm64-preview.apk"
& "$tools/apksigner.bat" sign --ks $Store --ks-pass pass:android --ks-key-alias androiddebugkey --out $apk app/build/outputs/apk/release/app-release-unsigned.apk
& "$tools/apksigner.bat" verify --verbose --print-certs $apk
& "$tools/zipalign.exe" -c -P 16 4 $apk
& "$tools/aapt.exe" dump badging $apk | Select-String 'package:|sdkVersion|targetSdkVersion|native-code|launchable-activity'
Get-ChildItem -Path dist/*.apk | Get-FileHash -Algorithm SHA256 | ForEach-Object {
    "$($_.Hash.ToLower())  $(Split-Path $_.Path -Leaf)"
} | Set-Content dist/SHA256SUMS.txt
