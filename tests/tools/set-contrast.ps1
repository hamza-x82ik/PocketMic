<#
Turns a contrast theme on, for pictures on GitHub's Windows machines.
#>
$ErrorActionPreference = 'Stop'
if (-not $env:GITHUB_ACTIONS) { throw 'Only for GitHub Actions.' }
Add-Type -Namespace Native -Name Contrast -MemberDefinition @'
[StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)] public struct Setting { public int Size; public int Flags; public IntPtr Scheme; }
[DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)] public static extern bool SystemParametersInfo(uint action, uint size, ref Setting setting, uint flags);
'@
$setting = New-Object Native.Contrast+Setting
$setting.Size = [Runtime.InteropServices.Marshal]::SizeOf($setting)
$setting.Flags = 1                            # on
$setting.Scheme = [Runtime.InteropServices.Marshal]::StringToHGlobalUni('High Contrast Black')
$done = [Native.Contrast]::SystemParametersInfo(0x43, $setting.Size, [ref]$setting, 3)
Write-Host "Contrast theme on: $done"
Start-Sleep 3
