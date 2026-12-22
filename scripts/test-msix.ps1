<#
Installs the Store package on a throwaway GitHub machine, starts the app from it,
runs Microsoft's own check (Windows App Certification Kit) and removes it again.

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
    $app.Kill()
    $app.WaitForExit(5000) | Out-Null
    Remove-AppxPackage $installed.PackageFullName
    if (Get-AppxPackage $Name) { throw 'Uninstalling failed.' }
    Write-Host 'Uninstalled cleanly.'

    $kit = "${env:ProgramFiles(x86)}\Windows Kits\10\App Certification Kit\appcert.exe"
    if (Test-Path $kit) {
        $report = Join-Path $folder 'certification-kit.xml'
        & $kit reset | Out-Null
        & $kit test -appxpackagepath $copy -reportoutputpath $report | Out-Null
        if (Test-Path $report) {
            $xml = [xml](Get-Content $report)
            Write-Host "Windows App Certification Kit: $($xml.REPORT.OVERALL_RESULT)"
            $xml.SelectNodes('//TEST') | ForEach-Object {
                Write-Host ("  {0,-8} {1} (optional: {2})" -f $_.RESULT.InnerText, $_.NAME, $_.OPTIONAL)
                if ($_.RESULT.InnerText -ne 'PASS') { $_.SelectNodes('.//MESSAGE') | Select-Object -First 8 | ForEach-Object { Write-Host "             $($_.TEXT)" } }
            }
        } else { Write-Host "The Windows App Certification Kit made no report (code $LASTEXITCODE). Not checked." }
    } else { Write-Host 'The Windows App Certification Kit is not on this machine. Not checked.' }
} finally {
    if ($app -and -not $app.HasExited) { $app.Kill() }
    Get-AppxPackage $Name | Remove-AppxPackage -ErrorAction SilentlyContinue
    Remove-Item $trusted.PSPath, $certificate.PSPath, $copy, $public -ErrorAction SilentlyContinue
}
