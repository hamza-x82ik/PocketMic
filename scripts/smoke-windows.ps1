<#
Starts the packaged Windows app, checks that its window opens and that a phone
could reach it, and saves a screenshot. Made for GitHub's Windows machines.
#>
param([string]$Exe = 'dist\PocketMic\PocketMic.exe', [string]$Screenshot = 'dist\screenshot.png')
$ErrorActionPreference = 'Stop'

$app = Start-Process (Resolve-Path $Exe) -PassThru
try {
    $connected = $false
    foreach ($i in 1..40) {
        Start-Sleep -Milliseconds 500
        $app.Refresh()
        if ($app.HasExited) { throw "PocketMic ended by itself with code $($app.ExitCode)." }
        if (-not $app.MainWindowHandle -or $app.MainWindowHandle -eq 0) { continue }
        $client = [Net.Sockets.TcpClient]::new()
        try { $client.Connect('127.0.0.1', 8765); $connected = $true; break } catch { } finally { $client.Dispose() }
    }
    if (-not $connected) { throw 'The window or the network port did not open within 20 seconds.' }
    $owner = (Get-NetTCPConnection -LocalPort 8765 -State Listen | Select-Object -First 1).OwningProcess
    if ($owner -ne $app.Id) { throw "Port 8765 belongs to another program ($owner)." }
    Write-Host "Window '$($app.MainWindowTitle)' is open and port 8765 answers."

    Start-Sleep 2
    Add-Type -AssemblyName System.Windows.Forms, System.Drawing
    $area = [Windows.Forms.SystemInformation]::VirtualScreen
    $image = [Drawing.Bitmap]::new($area.Width, $area.Height)
    [Drawing.Graphics]::FromImage($image).CopyFromScreen($area.Location, [Drawing.Point]::Empty, $area.Size)
    $image.Save((Join-Path (Get-Location) $Screenshot))

    $app.Refresh()
    if ($app.HasExited) { throw 'PocketMic crashed after opening.' }
    Write-Host "Memory: $([math]::Round($app.WorkingSet64 / 1MB)) MB"
} finally {
    if (-not $app.HasExited) { $app.Kill() }
}
