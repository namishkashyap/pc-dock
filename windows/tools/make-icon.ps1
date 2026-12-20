# Draws the String Deck icon (a phone on its side showing three meters) and writes
# Assets\AppIcon.png and Assets\StringDeck.ico (PNG-compressed entries, 16-256 px).
# Run with Windows PowerShell:  powershell -File tools\make-icon.ps1
Add-Type -AssemblyName System.Drawing
$assets = Join-Path $PSScriptRoot "..\StringDeck\Assets"
New-Item -ItemType Directory -Force $assets | Out-Null

function Draw-Icon([int]$size) {
    $bmp = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.PixelOffsetMode = 'HighQuality'
    $s = $size / 108.0
    function RoundRect([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
        $p = New-Object System.Drawing.Drawing2D.GraphicsPath
        $d = 2 * $r
        $p.AddArc($x, $y, $d, $d, 180, 90); $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
        $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90); $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
        $p.CloseFigure(); return $p
    }
    # Tile: Fluent dark neutral with a subtle stroke.
    $tile = RoundRect (4*$s) (4*$s) (100*$s) (100*$s) (22*$s)
    $g.FillPath((New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 32, 32, 32))), $tile)
    $g.DrawPath((New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(255, 58, 58, 58)), ([math]::Max(1, 2*$s))), $tile)
    # Phone body.
    $phone = RoundRect (20*$s) (31*$s) (68*$s) (46*$s) (8*$s)
    $g.DrawPath((New-Object System.Drawing.Pen ([System.Drawing.Color]::White), ([math]::Max(1.5, 4.5*$s))), $phone)
    # Meters: accent, then neutral.
    $bars = @(@(30, 42, 32, '#4CC2FF'), @(30, 52, 46, '#ADADAD'), @(30, 62, 22, '#ADADAD'))
    foreach ($b in $bars) {
        $c = [System.Drawing.ColorTranslator]::FromHtml($b[3])
        $r = RoundRect ($b[0]*$s) ($b[1]*$s) ($b[2]*$s) (5*$s) (2.5*$s)
        $g.FillPath((New-Object System.Drawing.SolidBrush $c), $r)
    }
    $g.Dispose()
    return $bmp
}

$sizes = 16, 24, 32, 48, 64, 256
$pngs = @{}
foreach ($n in $sizes) {
    $bmp = Draw-Icon $n
    $ms = New-Object System.IO.MemoryStream
    $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
    $pngs[$n] = $ms.ToArray()
    if ($n -eq 64) { [IO.File]::WriteAllBytes((Join-Path $assets "AppIcon.png"), $pngs[$n]) }
    $bmp.Dispose()
}

# ICO container with PNG entries.
$out = New-Object System.IO.MemoryStream
$w = New-Object System.IO.BinaryWriter $out
$w.Write([uint16]0); $w.Write([uint16]1); $w.Write([uint16]$sizes.Count)
$offset = 6 + 16 * $sizes.Count
foreach ($n in $sizes) {
    $dim = if ($n -ge 256) { 0 } else { $n }
    $w.Write([byte]$dim); $w.Write([byte]$dim); $w.Write([byte]0); $w.Write([byte]0)
    $w.Write([uint16]1); $w.Write([uint16]32); $w.Write([uint32]$pngs[$n].Length); $w.Write([uint32]$offset)
    $offset += $pngs[$n].Length
}
foreach ($n in $sizes) { $w.Write($pngs[$n]) }
[IO.File]::WriteAllBytes((Join-Path $assets "StringDeck.ico"), $out.ToArray())
"Wrote AppIcon.png and StringDeck.ico"
