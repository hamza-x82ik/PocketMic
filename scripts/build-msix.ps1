<#
Builds the unsigned package for the Microsoft Store. It uploads nothing.
Needs the .NET SDK and the Windows SDK, so it normally runs on GitHub.

Microsoft signs Store packages, so no certificate is needed. The three identity
values come from Partner Center (Product identity). The defaults are only for tests.
#>
param(
    [string]$IdentityName = 'Duovaaz.TestOnly',
    [string]$Publisher = 'CN=Duovaaz Test Only',
    [string]$PublisherDisplayName = 'Duovaaz test build',
    [string]$DisplayName = 'Duovaaz',
    # The Store wants a first number of at least 1 and a last number of 0.
    [string]$Version = '1.0.0.0',
    [string]$Output = 'dist\store\Duovaaz-store-unsigned.msix'
)
$ErrorActionPreference = 'Stop'
if ($Version -notmatch '^[1-9]\d*\.\d+\.\d+\.0$') { throw 'The version must look like 1.2.3.0.' }
# Another company's Store app is called PocketMic, the first name of this project.
if ($DisplayName -match 'pocket\s*mic') { throw 'The name PocketMic is taken in the Store. This app is called Duovaaz.' }

$root = Split-Path $PSScriptRoot -Parent
$sdk = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\10.*\x64\makeappx.exe" -ErrorAction SilentlyContinue |
    Sort-Object { [version]$_.Directory.Parent.Name } | Select-Object -Last 1
if (-not $sdk) { throw 'The Windows SDK was not found.' }
function Invoke-Tool([string]$Name) {
    & (Join-Path $sdk.DirectoryName $Name) @args | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "$Name failed with code $LASTEXITCODE." }
}

$Output = Join-Path $root $Output
$work = Join-Path (Split-Path $Output) 'layout'
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Force $work | Out-Null

# Separate files instead of one big one: Windows then unpacks nothing at start.
$env:DOTNET_GENERATE_ASPNET_CERTIFICATE = 'false'         # no development certificate on this computer
dotnet publish (Join-Path $root 'windows\PocketMic.App') -c Release -r win-x64 --self-contained -p:SatelliteResourceLanguages=en -p:DebugType=none -o $work -v q
if ($LASTEXITCODE -ne 0) { throw 'The build failed.' }
$old = @(Get-ChildItem $work -Recurse -Filter '*PocketMic*')
if ($old) { throw "Files with the old name: $($old.Name -join ', ')" }
Copy-Item (Join-Path $root 'packaging\msix\Assets') $work -Recurse
Copy-Item (Join-Path $root 'LICENSE'), (Join-Path $root 'THIRD_PARTY_NOTICES.md') $work
Copy-Item (Join-Path $root 'licenses') $work -Recurse

$manifest = [IO.File]::ReadAllText((Join-Path $root 'packaging\msix\AppxManifest.xml'))
$values = @{
    IDENTITY_NAME = $IdentityName; PUBLISHER = $Publisher; PUBLISHER_DISPLAY_NAME = $PublisherDisplayName
    DISPLAY_NAME = $DisplayName; VERSION = $Version
}
foreach ($key in $values.Keys) {
    $manifest = $manifest.Replace("{{$key}}", [Security.SecurityElement]::Escape($values[$key]))
}
[IO.File]::WriteAllText((Join-Path $work 'AppxManifest.xml'), $manifest)

# The index tells Windows which icon size to use on which screen.
$config = Join-Path (Split-Path $Output) 'priconfig.xml'
Invoke-Tool makepri.exe createconfig /cf $config /dq en-US /o
$xml = [xml](Get-Content $config)
[void]$xml.resources.RemoveChild($xml.resources.packaging)      # one index file, not one per size
$xml.Save($config)
Invoke-Tool makepri.exe new /pr $work /cf $config /of (Join-Path $work 'resources.pri') /mn (Join-Path $work 'AppxManifest.xml') /o

Invoke-Tool makeappx.exe pack /d $work /p $Output /o
Write-Host "Unsigned package: $Output ($([math]::Round((Get-Item $Output).Length / 1MB)) MB)"
