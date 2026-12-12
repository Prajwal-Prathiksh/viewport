#!/usr/bin/env bash
# Bakes the weather level's sky textures into the launcher's assets; intermediates stay in scratch/weather-textures/.
# Usage: scripts/weather-textures/bake.sh
set -euo pipefail
cd "$(dirname "$0")"
source_dir=$PWD
root=$(cd ../.. && pwd)
out="$root/launcher/app/src/main/assets/weather"
work="$root/scratch/weather-textures"   # git-ignored, so intermediates are never committed
mkdir -p "$work" "$out"
cd "$work"
export TMPDIR=$work MAGICK_TEMPORARY_PATH=$work
for name in atmosphere volume bolt; do
    g++ -std=c++17 -O3 -fopenmp "$source_dir/$name.cpp" -o "$name"
done
./atmosphere
./volume
./bolt > bolt.pgm
# Keep independent optical channels lossless. Chroma subsampling smears fine illuminated edges.
magick volume.ppm -channel R -separate +channel coverage.png
magick volume.ppm -channel G -separate +channel sunlight.png
magick cloud.ppm -resize '1536x864!' -channel G -separate +channel -blur 0x4 haze.png
magick coverage.png sunlight.png haze.png -combine -strip -define webp:lossless=true "$out/volume.webp"
magick bolt.pgm -strip -define webp:lossless=true "$out/bolt.webp"
magick day.ppm -resize 960x540 -strip -quality 95 "$out/day.webp"
magick night.ppm -strip -quality 96 "$out/night.webp"
