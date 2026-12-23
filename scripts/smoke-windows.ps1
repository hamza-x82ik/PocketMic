<#
Starts the packaged Windows app, checks that its window opens and that a phone
could reach it, and saves a picture of that window only, never of the desktop.
Made for GitHub's Windows machines. It uses an empty data folder of its own, so
the picture cannot show a paired phone or saved settings.
#>
param([string]$Exe = 'dist\PocketMic\PocketMic.exe', [string]$Screenshot = 'dist\screenshot.png')
$ErrorActionPreference = 'Stop'

$env:POCKETMIC_DATA = Join-Path ([IO.Path]::GetTempPath()) "pocketmic-smoke-$PID"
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
    Add-Type -AssemblyName System.Drawing
    Add-Type -Namespace Native -Name Window -MemberDefinition @'
[StructLayout(LayoutKind.Sequential)] public struct Rect { public int Left, Top, Right, Bottom; }
[DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr window, out Rect area);
[DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr window, IntPtr target, uint flags);
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr window, out uint process);
'@
    $window = $app.MainWindowHandle
    [uint32]$process = 0
    [Native.Window]::GetWindowThreadProcessId($window, [ref]$process) | Out-Null
    if ($process -ne $app.Id) { throw 'The window does not belong to PocketMic.' }
    $area = New-Object Native.Window+Rect
    if (-not [Native.Window]::GetClientRect($window, [ref]$area) -or $area.Right -lt 200 -or $area.Bottom -lt 200) { throw 'The window has no usable size.' }

    # The app draws itself into the picture. Other windows cannot get into it, even if they are in front.
    $image = [Drawing.Bitmap]::new($area.Right, $area.Bottom)
    $graphics = [Drawing.Graphics]::FromImage($image)
    $target = $graphics.GetHdc()
    $drawn = [Native.Window]::PrintWindow($window, $target, 3)       # 3 = only the inside, fully drawn
    $graphics.ReleaseHdc($target)
    $graphics.Dispose()
    $colors = @{}
    for ($x = 0; $x -lt $image.Width; $x += 3) { for ($y = 0; $y -lt $image.Height; $y += 3) { $colors[$image.GetPixel($x, $y).ToArgb()] = 1 } }
    if (-not $drawn -or $colors.Count -lt 10) { throw "The picture is empty ($($colors.Count) colours)." }
    $image.Save((Join-Path (Get-Location) $Screenshot))
    Write-Host "Picture of the window: $($image.Width) x $($image.Height), $($colors.Count) colours."

    $app.Refresh()
    if ($app.HasExited) { throw 'PocketMic crashed after opening.' }
    Write-Host "Memory: $([math]::Round($app.WorkingSet64 / 1MB)) MB"
} finally {
    if (-not $app.HasExited) { $app.Kill(); $app.WaitForExit(5000) | Out-Null }
    Remove-Item $env:POCKETMIC_DATA -Recurse -ErrorAction SilentlyContinue
}
