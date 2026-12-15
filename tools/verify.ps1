param([string]$Sdk = $env:ANDROID_HOME, [string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true
Set-Location (Split-Path -Parent $PSScriptRoot)
if (!$Sdk) { $Sdk = (Resolve-Path .work/sdk).Path }
if (!$Jdk) {
    $javaSettings = & java -XshowSettings:properties -version 2>&1
    $Jdk = ($javaSettings | Select-String 'java.home =' | Select-Object -First 1).Line.Split('=', 2)[1].Trim()
}
$env:ANDROID_HOME = $Sdk
$env:JAVA_HOME = $Jdk
& ./gradlew.bat :runtime:testDebugUnitTest :adapters:testDebugUnitTest :translation:testDebugUnitTest :samples:assembleDebug :app:assembleDebug :app:assembleRelease :app:lintRelease
& ./tools/fixtures.ps1 -Sdk $Sdk -Jdk $Jdk
& ./tools/package.ps1 -Sdk $Sdk
if ((Get-Item dist/LinguaSpace-0.3-arm64-preview.apk).Length -gt 30MB) {throw "ARM64 preview exceeds 30 MiB"}
