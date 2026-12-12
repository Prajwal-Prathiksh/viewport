# Gallery sky textures

Run `scripts/weather-textures/bake.sh` from the repository root with Bash, GCC with OpenMP, and ImageMagick 7
with WebP support. The bake uses about 600 MiB of RAM. Intermediates stay in `scratch/weather-textures/`. The four outputs go
to `launcher/app/src/main/assets/weather/`. Only the WebP files ship with the launcher.

The generators use fixed seeds. Atmosphere renders the sun, halo, optical ghosts, stars and distant mist.
Volume integrates light through a periodic field of overlapping cloud lobes with eroded edges. Its red channel
holds coverage and green holds scattered light. The bake adds mist in blue. Bolt packs four branching discharges
into a two-by-two atlas. The renderer scrolls three samples of the cloud field at different speeds and lights the
deck around a discharge.
