<#
Tests scripts/check-certification.ps1 with small invented reports.
It installs nothing and does not need the certification kit.
#>
$ErrorActionPreference = 'Stop'
$script = Join-Path $PSScriptRoot '..\..\scripts\check-certification.ps1'
$folder = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $folder | Out-Null

$names = 'App manifest', 'Banned file analyzer', 'Private code signing', 'Branding', 'DPIAwarenessValidation'

# Makes a report in which everything passes, except for the given changes.
function New-Report([hashtable]$Results = @{}, [string]$Overall = 'PASS', [string]$Partial = 'FALSE', [string[]]$Without = @(), [string]$Optional = 'PASS') {
    $tests = foreach ($name in $names | Where-Object { $_ -notin $Without }) {
        $result = if ($Results.ContainsKey($name)) { $Results[$name] } else { 'PASS' }
        "<TEST NAME=`"$name`" OPTIONAL=`"FALSE`"><MESSAGES><MESSAGE TEXT=`"A note`" /></MESSAGES><RESULT><![CDATA[$result]]></RESULT></TEST>"
    }
    "<REPORT OVERALL_RESULT=`"$Overall`" PARTIAL_RUN=`"$Partial`"><REQUIREMENTS><REQUIREMENT>$tests" +
        "<TEST NAME=`"Blocked executables`" OPTIONAL=`"TRUE`"><MESSAGES /><RESULT>$Optional</RESULT></TEST></REQUIREMENT></REQUIREMENTS></REPORT>"
}

$cases = @(
    @{ Name = 'everything passed'; Text = New-Report; Code = 0; Verdict = 'READY' }
    @{ Name = 'required warning'; Text = New-Report @{ DPIAwarenessValidation = 'WARNING' } 'WARNING'; Code = 0; Verdict = 'REVIEW' }
    @{ Name = 'optional failure'; Text = New-Report -Overall 'WARNING' -Optional 'FAIL'; Code = 0; Verdict = 'REVIEW' }
    @{ Name = 'required failure'; Text = New-Report @{ Branding = 'FAIL' } 'FAIL'; Code = 1; Verdict = 'NOT READY' }
    @{ Name = 'required failure, friendly total'; Text = New-Report @{ Branding = 'FAIL' } 'PASS'; Code = 1; Verdict = 'NOT READY' }
    @{ Name = 'only the total failed'; Text = New-Report -Overall 'FAIL'; Code = 1; Verdict = 'NOT READY' }
    @{ Name = 'missing report'; Text = $null; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'empty report'; Text = ''; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'cut off report'; Text = (New-Report).Substring(0, 300); Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'other XML'; Text = '<html />'; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'no checks inside'; Text = '<REPORT OVERALL_RESULT="PASS" PARTIAL_RUN="FALSE" />'; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'required check absent'; Text = New-Report -Without 'App manifest'; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'required check not run'; Text = New-Report @{ Branding = 'NOT_RUN' }; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'required check without result'; Text = New-Report @{ Branding = '' }; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'partial run'; Text = New-Report -Partial 'TRUE'; Code = 2; Verdict = 'NOT CHECKED' }
    @{ Name = 'unknown total'; Text = New-Report -Overall ''; Code = 2; Verdict = 'NOT CHECKED' }
)

$wrong = 0
try {
    foreach ($case in $cases) {
        $file = Join-Path $folder 'report.xml'
        Remove-Item $file -ErrorAction SilentlyContinue
        if ($null -ne $case.Text) { [IO.File]::WriteAllText($file, $case.Text) }
        $output = & $script -Report $file 6>&1 | Out-String
        $code = $LASTEXITCODE
        if ($code -eq $case.Code -and $output -match "Certification evidence: $($case.Verdict)\.") { Write-Host "ok      $($case.Name)" }
        else { $wrong++; Write-Host "FAILED  $($case.Name): code $code, expected $($case.Code) $($case.Verdict)`n$output" }
    }
} finally { Remove-Item $folder -Recurse }
Write-Host "$($cases.Count - $wrong) of $($cases.Count) cases correct."
if ($wrong) { exit 1 }
exit 0
