#!/usr/bin/env bash
# Pengujian VMT (Vector .pbf & Raster .png) dengan curl memakai x,y,z yang berbeda.
# Lokal : ./test_curl.sh http://localhost:3000
# Pages : ./test_curl.sh https://ameringkseh.github.io/ulbi.route
BASE="${1:-https://ameringkseh.github.io/ulbi.route}"
BASE="${BASE%/}"

echo "=== Pengujian VMT Vector (.pbf) ==="
PBF_TESTS=(
  "0 0 0"
  "10 817 531"
  "14 13087 8505"
  "17 104702 68044"
  "18 209406 136089"
  "19 418812 272178"
  "20 837625 544355"
  "21 1675251 1088712"
  "18 1 1"
)
printf "%-4s %-8s %-8s %-6s %-8s %s\n" Z X Y HTTP BYTES URL
for t in "${PBF_TESTS[@]}"; do
  read -r z x y <<< "$t"
  url="$BASE/vmt/$z/$x/$y.pbf"
  out=$(curl -s -o /dev/null -w "%{http_code} %{size_download}" "$url")
  printf "%-4s %-8s %-8s %-6s %-8s %s\n" "$z" "$x" "$y" "${out% *}" "${out#* }" "$url"
done

echo ""
echo "=== Pengujian Raster (.png) ==="
PNG_TESTS=(
  "14 13087 8505"
  "16 52351 34021"
  "18 209404 136088"
  "18 209406 136088"
  "19 418809 272176"
  "20 837625 544355"
  "21 1675251 1088712"
  "18 1 1"
)
printf "%-4s %-8s %-8s %-6s %-8s %s\n" Z X Y HTTP BYTES URL
for t in "${PNG_TESTS[@]}"; do
  read -r z x y <<< "$t"
  url="$BASE/tiles/$z/$x/$y.png"
  out=$(curl -s -o /dev/null -w "%{http_code} %{size_download}" "$url")
  printf "%-4s %-8s %-8s %-6s %-8s %s\n" "$z" "$x" "$y" "${out% *}" "${out#* }" "$url"
done
