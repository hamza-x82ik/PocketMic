<# Draws the icons of the Windows package. Run it again only if the design changes. #>
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$folder = Join-Path (Split-Path $PSScriptRoot -Parent) 'packaging\msix\Assets'

function Save-Icon([int]$Size, [string]$Name) {
    $image = New-Object Drawing.Bitmap $Size, $Size
    $g = [Drawing.Graphics]::FromImage($image)
    $g.SmoothingMode = 'AntiAlias'
    $g.ScaleTransform($Size / 32, $Size / 32)      # drawn on a 32 x 32 grid, like the tray icon
    $teal = New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb(15, 92, 92))
    $g.FillEllipse($teal, 0.5, 0.5, 31, 31)
    $body = New-Object Drawing.Drawing2D.GraphicsPath
    $body.AddArc(12, 5, 8, 8, 180, 180)
    $body.AddArc(12, 12, 8, 8, 0, 180)
    $body.CloseFigure()
    $g.FillPath([Drawing.Brushes]::White, $body)
    $pen = New-Object Drawing.Pen ([Drawing.Color]::White), 2.2
    $pen.StartCap = $pen.EndCap = 'Round'
    $g.DrawArc($pen, 9, 9, 14, 14, 10, 160)
    $g.DrawLine($pen, 16, 23, 16, 26)
    $g.Dispose()
    $image.Save((Join-Path $folder $Name), [Drawing.Imaging.ImageFormat]::Png)
    $image.Dispose()
}

Save-Icon 50 'StoreLogo.png'
Save-Icon 100 'StoreLogo.scale-200.png'
Save-Icon 150 'Square150x150Logo.png'
Save-Icon 300 'Square150x150Logo.scale-200.png'
Save-Icon 44 'Square44x44Logo.png'
Save-Icon 88 'Square44x44Logo.scale-200.png'
# "unplated" keeps Windows from drawing a coloured square behind the icon.
foreach ($size in 16, 24, 32, 48, 256) {
    Save-Icon $size "Square44x44Logo.targetsize-$size.png"
    Save-Icon $size "Square44x44Logo.targetsize-${size}_altform-unplated.png"
}
