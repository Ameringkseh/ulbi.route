param(
    [string]$Base = "https://ameringkseh.github.io/ulbi.route"
)

$Base = $Base.TrimEnd("/")

Write-Host "=== Pengujian VMT Vector (.pbf) ===" -ForegroundColor Cyan
$pbfTests = @(
    "0 0 0",
    "10 817 531",
    "14 13087 8505",
    "17 104702 68044",
    "18 209406 136089",
    "19 418812 272178",
    "20 837625 544355",
    "21 1675251 1088712",
    "18 1 1"
)

"{0,-4} {1,-8} {2,-8} {3,-6} {4,-8} {5}" -f "Z", "X", "Y", "HTTP", "BYTES", "URL"
foreach ($t in $pbfTests) {
    $parts = $t -split "\s+"
    $z = $parts[0]; $x = $parts[1]; $y = $parts[2]
    $url = "$Base/vmt/$z/$x/$y.pbf"
    $res = curl.exe -s -o NUL -w "%{http_code} %{size_download}" $url
    $r = $res -split "\s+"
    "{0,-4} {1,-8} {2,-8} {3,-6} {4,-8} {5}" -f $z, $x, $y, $r[0], $r[1], $url
}

Write-Host "`n=== Pengujian Raster (.png) ===" -ForegroundColor Cyan
$pngTests = @(
    "14 13087 8505",
    "16 52351 34021",
    "18 209404 136088",
    "18 209406 136088",
    "19 418809 272176",
    "20 837625 544355",
    "21 1675251 1088712",
    "18 1 1"
)

"{0,-4} {1,-8} {2,-8} {3,-6} {4,-8} {5}" -f "Z", "X", "Y", "HTTP", "BYTES", "URL"
foreach ($t in $pngTests) {
    $parts = $t -split "\s+"
    $z = $parts[0]; $x = $parts[1]; $y = $parts[2]
    $url = "$Base/tiles/$z/$x/$y.png"
    $res = curl.exe -s -o NUL -w "%{http_code} %{size_download}" $url
    $r = $res -split "\s+"
    "{0,-4} {1,-8} {2,-8} {3,-6} {4,-8} {5}" -f $z, $x, $y, $r[0], $r[1], $url
}
