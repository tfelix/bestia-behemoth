#!/bin/sh
# Checks bestias in the client: check.sh <folder for the pictures> 28 47 …
# GODOT names the program, else it is looked for in the `godot` folder beside the main checkout.
set -e
out=$1; shift
here=$(cd "$(dirname "$0")" && pwd)
client=$(cd "$here/../../../clients/godot/src" && pwd)
checkout=$(cd "$(git -C "$here" rev-parse --path-format=absolute --git-common-dir)/.." && pwd)
GODOT=${GODOT:-$checkout/../godot/Godot_v4.7.2-stable_mono_linux.x86_64}
mkdir -p "$out/home"
out=$(cd "$out" && pwd)
# The user's game keeps its own settings and logs.
export XDG_DATA_HOME="$out/home" XDG_CONFIG_HOME="$out/home"

complaints() { grep -E 'ERROR|Parse Error' | sort | uniq -c | head -15 || true; }
echo "== import, the second run has to be clean"
"$GODOT" --headless --path "$client" --import >/dev/null 2>&1 || true
"$GODOT" --headless --path "$client" --import 2>&1 | complaints
echo "== editor"
"$GODOT" --headless --path "$client" --editor --quit-after 200 2>&1 | complaints

echo "== models"
trap 'rm -r "$client/_probe"' EXIT
mkdir "$client/_probe"
cp "$here"/probe/* "$client/_probe/"
# Four programs at a time, each with a share of the species. With vsync a covered window or a dark screen slows them down.
printf '%s\n' "$@" | xargs -n $((($# + 3) / 4)) | tr ' ' , | xargs -P 4 -I{} sh -c '
  "$0" --disable-vsync --path "$1" res://_probe/check_model.tscn -- --id={} --out="$2" 2>&1 |
    grep -E "CHECK (----|FAIL|done|mesh|size)|ERROR" | grep -v -E "shader_cache|shader_file_header" | tr "\n" ";" |
    sed "s/;CHECK ----/\nCHECK ----/g"; echo' "$GODOT" "$client" "$out"
