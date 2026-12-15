param([string]$Sdk = $env:ANDROID_HOME, [string]$Serial)
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true
$adb = Join-Path $Sdk 'platform-tools/adb.exe'
$device = @()
if ($Serial) { $device = @('-s', $Serial) }
$api = (& $adb @device shell getprop ro.build.version.sdk).Trim()
$abis = (& $adb @device shell getprop ro.product.cpu.abilist).Trim().Split(',')
$pages = (& $adb @device shell getconf PAGE_SIZE).Trim()
if ($api -ne '37' -or 'arm64-v8a' -notin $abis) { throw 'Requires Android 17 and ARM64' }
[pscustomobject]@{Sdk=$api; PureArm64=($abis.Length -eq 1); PageBytes=$pages; Abis=$abis -join ','}
$userId = (& $adb @device shell am get-current-user).Trim()
& $adb @device shell pm list packages --user $userId io.linguaspace
& $adb @device shell dumpsys package io.linguaspace | Select-String "primaryCpuAbi=|versionCode=|versionName="
