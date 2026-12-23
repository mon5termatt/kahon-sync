# Pulls libkad.so and libflare.so out of an official Kahon release APK into app/prebuilt-jni,
# so the app can be built on hosts that cannot compile the native code (e.g. Windows).
# Delete app/prebuilt-jni to go back to building them from the submodules.
param(
    # Keep this in step with the versionName the fork is based on.
    [string]$Tag = 'v0.21.1'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$root = Split-Path $PSScriptRoot -Parent
$dest = Join-Path $root 'app\prebuilt-jni'
$work = Join-Path $env:TEMP "kahon-native-$Tag"
New-Item -ItemType Directory -Force -Path $work | Out-Null

gh release download $Tag --repo AmanoTeam/Kahon --pattern app-release.apk --dir $work --clobber
if ($LASTEXITCODE -ne 0) { throw "Could not download the $Tag release APK" }

$zip = [System.IO.Compression.ZipFile]::OpenRead((Join-Path $work 'app-release.apk'))
try {
    foreach ($abi in 'arm64-v8a', 'armeabi-v7a') {
        New-Item -ItemType Directory -Force -Path (Join-Path $dest $abi) | Out-Null
        foreach ($lib in 'libkad.so', 'libflare.so') {
            $entry = $zip.GetEntry("lib/$abi/$lib")
            if (-not $entry) { throw "lib/$abi/$lib is missing from the APK" }
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, (Join-Path $dest "$abi\$lib"), $true)
            Write-Host "$abi/$lib ($([math]::Round($entry.Length / 1KB)) KB)"
        }
    }
} finally {
    $zip.Dispose()
}
