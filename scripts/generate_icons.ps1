# Generates NETRA launcher icons and Play Store graphics (no external tools required).
Add-Type -AssemblyName System.Drawing

function New-RoundedRectPath([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    return $path
}

function Draw-NetraIcon([System.Drawing.Graphics]$g, [float]$size, [bool]$rounded = $true) {
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality

    $rect = New-Object System.Drawing.RectangleF(0, 0, $size, $size)
    if ($rounded) {
        $path = New-RoundedRectPath 0 0 $size $size ($size * 0.22)
        $clipPath = $path
    } else {
        $clipPath = New-Object System.Drawing.Drawing2D.GraphicsPath
        $clipPath.AddRectangle($rect)
    }

    # Background gradient
    $bgBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, [System.Drawing.Color]::FromArgb(255, 19, 27, 46), [System.Drawing.Color]::FromArgb(255, 7, 9, 14), 45)
    $g.FillPath($bgBrush, $clipPath)
    $bgBrush.Dispose()

    $oldClip = $g.Clip
    $g.SetClip($clipPath)

    # Soft glow
    $glowPath = New-Object System.Drawing.Drawing2D.GraphicsPath
    $glowR = $size * 0.46
    $glowPath.AddEllipse($size * 0.5 - $glowR, $size * 0.5 - $glowR, $glowR * 2, $glowR * 2)
    $glowBrush = New-Object System.Drawing.Drawing2D.PathGradientBrush($glowPath)
    $glowBrush.CenterColor = [System.Drawing.Color]::FromArgb(95, 0, 229, 255)
    $glowBrush.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 124, 77, 255))
    $g.FillPath($glowBrush, $glowPath)
    $glowBrush.Dispose()
    $glowPath.Dispose()

    # Eye outline (two smooth bezier curves)
    $eye = New-Object System.Drawing.Drawing2D.GraphicsPath
    $eye.StartFigure()
    $eye.AddBezier(
        [float]($size * 0.16), [float]($size * 0.50),
        [float]($size * 0.28), [float]($size * 0.29),
        [float]($size * 0.39), [float]($size * 0.28),
        [float]($size * 0.50), [float]($size * 0.28))
    $eye.AddBezier(
        [float]($size * 0.50), [float]($size * 0.28),
        [float]($size * 0.61), [float]($size * 0.28),
        [float]($size * 0.72), [float]($size * 0.29),
        [float]($size * 0.84), [float]($size * 0.50))
    $eye.AddBezier(
        [float]($size * 0.84), [float]($size * 0.50),
        [float]($size * 0.72), [float]($size * 0.71),
        [float]($size * 0.61), [float]($size * 0.72),
        [float]($size * 0.50), [float]($size * 0.72))
    $eye.AddBezier(
        [float]($size * 0.50), [float]($size * 0.72),
        [float]($size * 0.39), [float]($size * 0.72),
        [float]($size * 0.28), [float]($size * 0.71),
        [float]($size * 0.16), [float]($size * 0.50))
    $eye.CloseFigure()

    $eyePen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(255, 0, 229, 255), [float]($size * 0.036))
    $eyePen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
    $eyePen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $eyePen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawPath($eyePen, $eye)
    $eyePen.Dispose()
    $eye.Dispose()

    # Iris
    $irisR = $size * 0.155
    $irisBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 124, 77, 255))
    $g.FillEllipse($irisBrush, $size * 0.5 - $irisR, $size * 0.5 - $irisR, $irisR * 2, $irisR * 2)
    $irisBrush.Dispose()

    # Inner cyan ring
    $ringR = $size * 0.105
    $ringPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(220, 0, 229, 255), [float]($size * 0.022))
    $g.DrawEllipse($ringPen, $size * 0.5 - $ringR, $size * 0.5 - $ringR, $ringR * 2, $ringR * 2)
    $ringPen.Dispose()

    # Pupil
    $pupilR = $size * 0.062
    $pupilBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 13, 15, 20))
    $g.FillEllipse($pupilBrush, $size * 0.5 - $pupilR, $size * 0.5 - $pupilR, $pupilR * 2, $pupilR * 2)
    $pupilBrush.Dispose()

    # Highlight
    $hlR = $size * 0.026
    $hlBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(230, 255, 255, 255))
    $g.FillEllipse($hlBrush, [float]($size * 0.545) - $hlR, [float]($size * 0.445) - $hlR, $hlR * 2, $hlR * 2)
    $hlBrush.Dispose()

    $g.Clip = $oldClip
    $clipPath.Dispose()
}

function Save-Icon([string]$path, [int]$size, [bool]$rounded = $true) {
    $dir = Split-Path -Parent $path
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    $bmp = New-Object System.Drawing.Bitmap($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.Clear([System.Drawing.Color]::FromArgb(0, 0, 0, 0))
    Draw-NetraIcon $g $size $rounded
    $g.Dispose()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root "netra_flutter\android\app\src\main\res"
Save-Icon (Join-Path $res "mipmap-mdpi\ic_launcher.png") 48
Save-Icon (Join-Path $res "mipmap-hdpi\ic_launcher.png") 72
Save-Icon (Join-Path $res "mipmap-xhdpi\ic_launcher.png") 96
Save-Icon (Join-Path $res "mipmap-xxhdpi\ic_launcher.png") 144
Save-Icon (Join-Path $res "mipmap-xxxhdpi\ic_launcher.png") 192

# Play Store assets
$store = Join-Path $root "netra_flutter\store_assets"
Save-Icon (Join-Path $store "play_store_icon_512.png") 512 $false

# Windows tray icon (ICO wrapping PNG, generated from 256px icon)
$icon256 = Join-Path $env:TEMP "netra_icon_256.png"
Save-Icon $icon256 256 $true
$pngBytes = [System.IO.File]::ReadAllBytes($icon256)
$icoPath = Join-Path $root "netra_flutter\assets\icons\app_icon.ico"
$icoDir = Split-Path -Parent $icoPath
if (-not (Test-Path $icoDir)) { New-Item -ItemType Directory -Path $icoDir -Force | Out-Null }
$ms = New-Object System.IO.MemoryStream
$bw = New-Object System.IO.BinaryWriter($ms)
$bw.Write([UInt16]0)            # reserved
$bw.Write([UInt16]1)            # type = icon
$bw.Write([UInt16]1)            # image count
$bw.Write([Byte]0)              # width (0 = 256)
$bw.Write([Byte]0)              # height (0 = 256)
$bw.Write([Byte]0)              # color palette
$bw.Write([Byte]0)              # reserved
$bw.Write([UInt16]1)            # color planes
$bw.Write([UInt16]32)           # bits per pixel
$bw.Write([UInt32]$pngBytes.Length)
$bw.Write([UInt32]22)           # offset of PNG data
$bw.Write($pngBytes)
$bw.Flush()
[System.IO.File]::WriteAllBytes($icoPath, $ms.ToArray())
$bw.Dispose(); $ms.Dispose(); Remove-Item $icon256 -Force

# Feature graphic 1024x500 for Play Store listing
$fgW = 1024; $fgH = 500
$fg = New-Object System.Drawing.Bitmap($fgW, $fgH)
$g = [System.Drawing.Graphics]::FromImage($fg)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
$rect = New-Object System.Drawing.RectangleF(0, 0, $fgW, $fgH)
$bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, [System.Drawing.Color]::FromArgb(255, 13, 15, 20), [System.Drawing.Color]::FromArgb(255, 18, 25, 43), 25)
$g.FillRectangle($bg, $rect)
$bg.Dispose()

$glow = New-Object System.Drawing.Drawing2D.GraphicsPath
$glow.AddEllipse(60, -100, 640, 700)
$gb = New-Object System.Drawing.Drawing2D.PathGradientBrush($glow)
$gb.CenterColor = [System.Drawing.Color]::FromArgb(75, 0, 229, 255)
$gb.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 124, 77, 255))
$g.FillPath($gb, $glow)
$gb.Dispose(); $glow.Dispose()

# Render icon onto a temp bitmap then place it on the feature graphic
$iconSize = 240
$iconBmp = New-Object System.Drawing.Bitmap($iconSize, $iconSize, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$ig = [System.Drawing.Graphics]::FromImage($iconBmp)
$ig.Clear([System.Drawing.Color]::FromArgb(0, 0, 0, 0))
Draw-NetraIcon $ig $iconSize $true
$ig.Dispose()
$g.DrawImage($iconBmp, 120, 130, $iconSize, $iconSize)
$iconBmp.Dispose()

$titleFont = New-Object System.Drawing.Font("Segoe UI", [float]76, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$titleBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 255, 255))
$g.DrawString("NETRA", $titleFont, $titleBrush, 410, 148)
$titleFont.Dispose(); $titleBrush.Dispose()

$subFont = New-Object System.Drawing.Font("Segoe UI", [float]28, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$subBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(220, 0, 229, 255))
$g.DrawString("Your Personal AI Assistant", $subFont, $subBrush, 416, 250)
$subFont.Dispose(); $subBrush.Dispose()

$tagFont = New-Object System.Drawing.Font("Segoe UI", [float]21, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$tagBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(175, 255, 255, 255))
$g.DrawString("Chat  •  Voice  •  PC Control", $tagFont, $tagBrush, 416, 298)
$tagFont.Dispose(); $tagBrush.Dispose()
$g.Dispose()
$fg.Save((Join-Path $store "play_store_feature_graphic_1024x500.png"), [System.Drawing.Imaging.ImageFormat]::Png)
$fg.Dispose()

Write-Output "Icons and store graphics generated successfully."
