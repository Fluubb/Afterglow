#!/usr/bin/env bash
# Renders the built-in pack's Cumulus offline (2D-noise path, Cloud Quality High) before the massive bodies and wisps
# (variants/before-massive: the pack's cumulus.glsl at ae0b0ac) and after them at Wisps 0, 1 and 2, under five skies
# at Cumulus Distance 4000 and 8000, and lays them out with labels.
#   tools/cloud-preview/cumulus-montage.sh out.png [workdir]
# The camera looks across the wind (Wind Direction 20, yaw -20): the clouds come from the right and travel left, so
# their downwind side is their left. Needs node (Playwright with Chromium) and python3 with Pillow.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$1"
work="${2:-$(mktemp -d)}"
mkdir -p "$work"
W=${W:-384} H=${H:-216} FRAMES=${FRAMES:-12} JOBS=${JOBS:-4}
rows=(before w0 w1 w2)
cols=(noon up40 rain thunder dawn)
args_row() { case $1 in
  before) echo '--variant variants/before-massive --wisps 0' ;;
  w0) echo '--wisps 0' ;; w1) echo '--wisps 1' ;; w2) echo '--wisps 2' ;; esac; }
args_col() { case $1 in
  noon) echo '--pitch 20' ;;
  up40) echo '--pitch 40' ;;
  rain) echo '--pitch 20 --rain 1' ;;
  thunder) echo '--pitch 20 --rain 1 --thunder 1' ;;
  dawn) echo '--pitch 20 --sun [0.7,0.08,-0.7]' ;; esac; }
jobs=()
for d in 4000 8000; do for r in "${rows[@]}"; do for c in "${cols[@]}"; do
  jobs+=("node $here/render.js $work/$d-$r-$c.png --style cumulus --quality 3 --distance $d --yaw -20 --w $W --h $H --frames $FRAMES $(args_row $r) $(args_col $c)")
done; done; done
printf '%s\n' "${jobs[@]}" | xargs -P "$JOBS" -I{} sh -c '{} 2>&1 | grep -v "GL Driver Message"'
files=()
for d in 4000 8000; do for r in "${rows[@]}"; do for c in "${cols[@]}"; do files+=("$work/$d-$r-$c.png"); done; done; done
KEEP=${KEEP:-168} python3 "$here/montage.py" grid "$out" 5 \
  "Noon, horizon|Noon, 40 deg up|Rain|Thunder|Dawn" \
  "4000: before|4000: Wisps 0|4000: Wisps 1|4000: Wisps 2|8000: before|8000: Wisps 0|8000: Wisps 1|8000: Wisps 2" \
  "Afterglow Default, Cumulus offline preview (2D-noise path, not the game's 3D volume), Cloud Quality High, Cumulus Distance 4000 / 8000. Wind from the right: downwind = left. Before and after differ in where clouds stand (the new scale and warp moved the field)." \
  "${files[@]}"
