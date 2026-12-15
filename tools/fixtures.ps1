param([string]$Sdk = $env:ANDROID_HOME, [string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true
Set-Location (Split-Path -Parent $PSScriptRoot)
New-Item -ItemType Directory -Path dist,.work/fixture-keys -Force | Out-Null
foreach ($name in 'atlas','harbor','forest') {
    $key = ".work/fixture-keys/$name.jks"
    if (!(Test-Path $key)) {
        & "$Jdk/bin/keytool.exe" -genkeypair -keystore $key -storepass fixture-only -keypass fixture-only -alias $name -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=LinguaSpace $name Test Only"
    }
    $apk = "samples/build/outputs/apk/$name/debug/samples-$name-debug.apk"
    & "$Sdk/build-tools/37.0.0/apksigner.bat" sign --ks $key --ks-pass pass:fixture-only --out "dist/$name.apk" $apk
    & "$Sdk/build-tools/37.0.0/apksigner.bat" verify --print-certs "dist/$name.apk"
}
