<#
Installs the Store package on a throwaway GitHub machine, starts the app from it
and removes it again. This is the test that can fail here.

At the end it lets Microsoft's Windows App Certification Kit write its report.
scripts/check-certification.ps1 judges that report in a step of its own, so an
installation that works is never mistaken for a passed certification.

It refuses to run anywhere else, because Windows only installs a signed package.
The script therefore signs a COPY with a test certificate and trusts it on that
machine. Never do that on your own PC. The certificate is deleted at the end.
#>
param([string]$Package = 'dist\store\PocketMic-store-unsigned.msix', [string]$Name = 'PocketMic.TestOnly', [string]$Publisher = 'CN=PocketMic Test Only')
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true') { throw 'This test runs only on GitHub machines.' }

$bin = (Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\10.*\x64\signtool.exe" |
    Sort-Object { [version]$_.Directory.Parent.Name } | Select-Object -Last 1).DirectoryName
$folder = Split-Path (Resolve-Path $Package)
$copy = Join-Path $folder 'test-signed.msix'
Copy-Item $Package $copy

$certificate = New-SelfSignedCertificate -Type Custom -Subject $Publisher -KeyUsage DigitalSignature -CertStoreLocation Cert:\CurrentUser\My `
    -TextExtension '2.5.29.37={text}1.3.6.1.5.5.7.3.3', '2.5.29.19={text}'
$public = Join-Path $folder 'test.cer'
Export-Certificate -Cert $certificate -FilePath $public | Out-Null
$trusted = Import-Certificate -FilePath $public -CertStoreLocation Cert:\LocalMachine\TrustedPeople
$app = $null
try {
    & "$bin\signtool.exe" sign /fd SHA256 /sha1 $certificate.Thumbprint $copy
    if ($LASTEXITCODE -ne 0) { throw 'Signing the test copy failed.' }

    Add-AppxPackage -Path $copy
    $installed = Get-AppxPackage $Name
    if (-not $installed) { throw 'The package is not installed.' }
    Write-Host "Installed: $($installed.PackageFullName)"

    $rules = @(Get-NetFirewallRule -PolicyStore ActiveStore -Direction Inbound -ErrorAction SilentlyContinue |
        Where-Object { ($_ | Get-NetFirewallApplicationFilter).Program -like '*PocketMic*' })
    Write-Host "Firewall rules that Windows added for the app: $($rules.Count)"
    $rules | ForEach-Object { Write-Host "  $($_.DisplayName), $($_.Profile), $($_.Action)" }
    if (-not $rules) { throw 'Windows added no firewall rule, so a phone could not connect.' }
    if ($rules | Where-Object { "$($_.Action)" -ne 'Allow' -or "$($_.Profile)" -ne 'Private' }) { throw 'A rule is not limited to private networks.' }

    Start-Process "shell:AppsFolder\$($installed.PackageFamilyName)!PocketMic"
    $answered = $false
    foreach ($i in 1..60) {
        Start-Sleep -Milliseconds 500
        $app = Get-Process PocketMic -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $app -or $app.MainWindowHandle -eq 0) { continue }
        $listener = Get-NetTCPConnection -LocalPort 8765 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($listener -and $listener.OwningProcess -eq $app.Id) { $answered = $true; break }
    }
    if (-not $answered) { throw 'The installed app did not open its window and port within 30 seconds.' }
    if ($app.Path -notlike '*\WindowsApps\*') { throw "The app runs from the wrong place: $($app.Path)" }
    Write-Host "Started from the package: window '$($app.MainWindowTitle)', port 8765 open."

    Start-Sleep -Seconds 2                                   # let the window finish drawing
    & (Join-Path $PSScriptRoot 'store-picture.ps1') -ProcessId $app.Id -Output (Join-Path $folder 'listing-picture.png')

    # Windows gives a packaged app a private data folder and removes it with the app.
    $data = Join-Path $env:LOCALAPPDATA "Packages\$($installed.PackageFamilyName)"
    if (-not (Get-ChildItem $data -Recurse -File -Filter identity.bin -ErrorAction SilentlyContinue)) { throw "The app did not save its identity in $data." }
    $app.Kill()
    $app.WaitForExit(5000) | Out-Null
    Remove-AppxPackage $installed.PackageFullName
    if (Get-AppxPackage $Name) { throw 'Uninstalling failed.' }
    foreach ($i in 1..40) { if (Test-Path $data) { Start-Sleep -Milliseconds 500 } }
    foreach ($left in $data, (Join-Path $env:LOCALAPPDATA 'PocketMic')) {
        if (Test-Path $left) { throw "Uninstalling left data behind: $left" }
    }
    Write-Host 'Uninstalled cleanly, including settings and identity.'

    $kit = "${env:ProgramFiles(x86)}\Windows Kits\10\App Certification Kit\appcert.exe"
    $report = Join-Path $folder 'certification-kit.xml'
    Remove-Item $report -ErrorAction SilentlyContinue        # never judge an old report
    if (Test-Path $kit) {
        & $kit reset | Out-Null
        & $kit test -appxpackagepath $copy -reportoutputpath $report | Out-Null
        Write-Host "The Windows App Certification Kit ended with code $LASTEXITCODE."
    } else { Write-Host 'The Windows App Certification Kit is not on this machine.' }
    $global:LASTEXITCODE = 0                                 # the next step judges the report
} finally {
    if ($app -and -not $app.HasExited) { $app.Kill() }
    Get-AppxPackage $Name | Remove-AppxPackage -ErrorAction SilentlyContinue
    Remove-Item $trusted.PSPath, $certificate.PSPath, $copy, $public -ErrorAction SilentlyContinue
}
