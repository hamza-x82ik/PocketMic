<#
Installs the Android SDK command-line tools into .tools\android-sdk.

Run this yourself: Google asks you to read and accept its licence terms.
Nothing is installed system-wide and no administrator rights are needed.
Terms: https://developer.android.com/studio/terms
#>
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$sdk = Join-Path $root '.tools\android-sdk'
$manager = Join-Path $sdk 'cmdline-tools\latest\bin\sdkmanager.bat'

$jdk = Get-ChildItem (Join-Path $root '.tools\jdk') -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
if (-not $env:JAVA_HOME) { throw 'No JDK found. Install JDK 21 or set JAVA_HOME first.' }

if (-not (Test-Path $manager)) {
    Write-Host 'The Android SDK is covered by Google''s terms: https://developer.android.com/studio/terms'
    if ((Read-Host 'Have you read them, and do you agree? Type yes to continue') -ne 'yes') { return }

    # Google's official repository index gives the current download name and checksum.
    Write-Host 'Looking up the current command-line tools...'
    $base = 'https://dl.google.com/android/repository/'
    [xml]$index = (Invoke-WebRequest "${base}repository2-3.xml" -UseBasicParsing).Content
    $package = $index.'sdk-repository'.remotePackage | Where-Object { $_.path -eq 'cmdline-tools;latest' } | Select-Object -First 1
    $archive = ($package.archives.archive | Where-Object { $_.'host-os' -eq 'windows' } | Select-Object -First 1).complete
    $zip = Join-Path $root '.tools\commandlinetools.zip'
    Write-Host "Downloading $($archive.url)..."
    & curl.exe -fL --retry 5 -o $zip ($base + $archive.url)
    if ($LASTEXITCODE -ne 0) { throw 'The download failed. Please run the script again.' }
    $hash = (Get-FileHash $zip -Algorithm SHA1).Hash.ToLower()
    if ($hash -ne $archive.checksum.'#text') {
        Remove-Item $zip
        throw 'The downloaded file is damaged. Please run the script again.'
    }
    $temp = Join-Path $root '.tools\cmdline-temp'
    Expand-Archive $zip $temp -Force
    New-Item -ItemType Directory -Force (Join-Path $sdk 'cmdline-tools') | Out-Null
    Move-Item (Join-Path $temp 'cmdline-tools') (Join-Path $sdk 'cmdline-tools\latest')
    Remove-Item $temp, $zip -Recurse
}

Write-Host 'Please read each licence and answer y or n.'
& $manager --sdk_root=$sdk --licenses
& $manager --sdk_root=$sdk 'platform-tools' 'platforms;android-37.1' 'build-tools;37.0.0'
if ($LASTEXITCODE -ne 0) { throw 'The SDK packages were not installed. Were all licences accepted?' }

$path = $sdk.Replace('\', '\\').Replace(':', '\:')
[IO.File]::WriteAllText((Join-Path $root 'android\local.properties'), "sdk.dir=$path`n")
Write-Host 'Done. The Android SDK is ready.'
