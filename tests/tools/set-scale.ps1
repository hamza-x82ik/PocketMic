<#
Changes the scale of the first screen, for pictures on GitHub's Windows machines.
Windows has no documented call for this. Do not run it on your own computer.
#>
param([Parameter(Mandatory)][int]$Steps)      # above the recommended scale: 0 = 100 %, 1 = 125 %, 2 = 150 %
$ErrorActionPreference = 'Stop'
if (-not $env:GITHUB_ACTIONS) { throw 'Only for GitHub Actions.' }
Add-Type -Namespace Native -Name Display -MemberDefinition @'
[DllImport("user32.dll")] public static extern int GetDisplayConfigBufferSizes(uint flags, out uint paths, out uint modes);
[DllImport("user32.dll")] public static extern int QueryDisplayConfig(uint flags, ref uint paths, byte[] path, ref uint modes, byte[] mode, IntPtr none);
[DllImport("user32.dll")] public static extern int DisplayConfigSetDeviceInfo(byte[] packet);
'@
[uint32]$paths = 0; [uint32]$modes = 0
[Native.Display]::GetDisplayConfigBufferSizes(2, [ref]$paths, [ref]$modes) | Out-Null
$path = [byte[]]::new(72 * $paths); $mode = [byte[]]::new(64 * $modes)
$result = [Native.Display]::QueryDisplayConfig(2, [ref]$paths, $path, [ref]$modes, $mode, [IntPtr]::Zero)
if ($result -ne 0 -or $paths -eq 0) { throw "No screen found ($result)." }
# Kind of request, size, screen (12 bytes from the first path), steps
$packet = [BitConverter]::GetBytes(-4) + [BitConverter]::GetBytes(24) + $path[0..11] + [BitConverter]::GetBytes($Steps)
$result = [Native.Display]::DisplayConfigSetDeviceInfo([byte[]]$packet)
Write-Host "Scale set to step $Steps, result $result."
Start-Sleep 2
