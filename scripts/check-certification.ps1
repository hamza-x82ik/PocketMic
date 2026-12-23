<#
Reads the report of Microsoft's Windows App Certification Kit and gives one verdict:

  READY        every required check passed and nothing needs a look
  REVIEW       every required check passed, but a person should read the notes
  NOT READY    a required check failed
  NOT CHECKED  there is no complete report, so nothing is proven

Exit code 0 means READY or REVIEW, 1 means NOT READY, 2 means NOT CHECKED.
READY only describes this report. It does not mean that Microsoft accepts the app.
#>
param([string]$Report = 'dist\store\certification-kit.xml')
$ErrorActionPreference = 'Stop'

# A report without these is incomplete, even if everything in it passed.
$required = 'App manifest', 'Banned file analyzer', 'Private code signing', 'Branding', 'DPIAwarenessValidation'

function Stop-With([string]$Verdict, [string]$Reason, [int]$Code) {
    Write-Host "Certification evidence: $Verdict. $Reason"
    exit $Code
}

if (-not (Test-Path $Report -PathType Leaf)) { Stop-With 'NOT CHECKED' 'There is no report. The kit is missing or did not finish.' 2 }
try { $xml = [xml](Get-Content $Report -Raw -Encoding UTF8) } catch { Stop-With 'NOT CHECKED' 'The report is not readable XML.' 2 }
if (-not $xml -or -not $xml.SelectSingleNode('/REPORT')) { Stop-With 'NOT CHECKED' 'The file is not a report of the kit.' 2 }

$root = $xml.SelectSingleNode('/REPORT')
$tests = @($xml.SelectNodes('/REPORT//TEST') | ForEach-Object {
    $result = $_.SelectSingleNode('RESULT')
    [pscustomobject]@{
        Name = $_.GetAttribute('NAME')
        # Anything that is not clearly marked as optional counts as required.
        Optional = $_.GetAttribute('OPTIONAL') -eq 'TRUE'
        Result = if ($result) { $result.InnerText.Trim().ToUpperInvariant() } else { '' }
        Messages = @($_.SelectNodes('.//MESSAGE') | ForEach-Object { $_.GetAttribute('TEXT') })
    }
})
foreach ($test in $tests) {
    $kind = if ($test.Optional) { 'optional' } else { 'required' }
    Write-Host ("  {0,-8} {1} ({2})" -f $test.Result, $test.Name, $kind)
    if ($test.Result -ne 'PASS') {
        $test.Messages | Select-Object -First 8 | ForEach-Object { Write-Host "             $_" }
        if ($test.Messages.Count -gt 8) { Write-Host "             and $($test.Messages.Count - 8) more, see the report" }
    }
}

$failed = @($tests | Where-Object { -not $_.Optional -and $_.Result -eq 'FAIL' })
if ($failed) { Stop-With 'NOT READY' "Failed: $($failed.Name -join ', ')." 1 }

$missing = @($required | Where-Object { $_ -notin $tests.Name })
if ($missing) { Stop-With 'NOT CHECKED' "The report does not contain: $($missing -join ', ')." 2 }
if ($root.GetAttribute('PARTIAL_RUN') -ne 'FALSE') { Stop-With 'NOT CHECKED' 'The kit ran only a part of its checks.' 2 }
$unclear = @($tests | Where-Object { -not $_.Optional -and $_.Result -notin 'PASS', 'WARNING' })
if ($unclear) { Stop-With 'NOT CHECKED' "No clear result: $($unclear.Name -join ', ')." 2 }
$overall = $root.GetAttribute('OVERALL_RESULT').ToUpperInvariant()
if ($overall -eq 'FAIL') { Stop-With 'NOT READY' 'The kit reports a failure for the whole package.' 1 }
if ($overall -notin 'PASS', 'WARNING') { Stop-With 'NOT CHECKED' "Unknown overall result '$overall'." 2 }

$notes = @($tests | Where-Object { $_.Result -ne 'PASS' })
if ($notes -or $overall -ne 'PASS') {
    if ($env:GITHUB_ACTIONS -eq 'true') { Write-Host "::warning::Certification kit, please review: $($notes.Name -join ', ')" }
    Stop-With 'REVIEW' "Please look at: $($notes.Name -join ', ')." 0
}
Stop-With 'READY' "$($tests.Count) checks passed." 0
