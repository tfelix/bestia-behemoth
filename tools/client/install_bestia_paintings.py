#!/usr/bin/env python3
"""Copy the approved bestia watercolours into the client as compendium portraits, and wire them up.

    python3 tools/client/install_bestia_paintings.py
    python3 tools/client/install_bestia_paintings.py --raw /path/to/bestia-art

Reads the `done` list of batch-state.json in the raw folder; only those paintings are approved. Each
<stem>/<stem>_compendium.png becomes Game/Bestia/DB/<id>_<identifier>.jpg beside the species' .tres, which gets
a `portrait` line if it has none. Safe to re-run when more paintings are done. Needs `pip install pillow`.
"""
import argparse
import json
import re
import sys
from pathlib import Path

try:
    from PIL import Image
except ImportError as error:
    sys.exit(f"{error}. Install the dependency with: pip install pillow")

from raw_assets import raw_assets_root

REPO_ROOT = Path(__file__).resolve().parents[2]
CLIENT_SRC = REPO_ROOT / "clients" / "godot" / "src"
BESTIA_DB = CLIENT_SRC / "Game" / "Bestia" / "DB"
DEFAULT_RAW = raw_assets_root(REPO_ROOT) / "bestia-art"

# Over twice the 240 px detail portrait, so it stays sharp on a high-DPI screen.
PORTRAIT_SIZE = 512
# Paintings ship as JPEG like the loading screens: a lossless PNG of a watercolour is about seven times larger.
JPEG_QUALITY = 90

# The list shows the paintings at 64 px; without mipmaps that shrink aliases into grain. Godot keeps the
# params of an existing .import and fills in the rest, so a new painting starts from this stub.
IMPORT_STUB = """[remap]

importer="texture"
type="CompressedTexture2D"

[params]

mipmaps/generate=true
"""

PORTRAIT_LINE = re.compile(r"^portrait[ \t]*=", re.M)
EXT_RESOURCE = re.compile(r"^\[ext_resource\s+([^\]\n]*)\]", re.M)
LOAD_STEPS = re.compile(r"load_steps=(\d+)")


def approved_stems(raw: Path) -> list[str]:
    state = json.loads((raw / "batch-state.json").read_text())
    return sorted(state["done"], key=lambda stem: int(stem.split("_", 1)[0]))


def species_tres(stem: str) -> Path:
    """The .tres of the painted species, found by id, since an art slug may differ from the client's file name."""
    bestia_id = stem.split("_", 1)[0]
    matches = list(BESTIA_DB.glob(f"{bestia_id}_*.tres"))
    if len(matches) != 1:
        sys.exit(f"{stem}: expected one {bestia_id}_*.tres in {BESTIA_DB}, found {len(matches)}")
    return matches[0]


def write_portrait(painting: Path, target: Path) -> None:
    with Image.open(painting) as image:
        portrait = image.convert("RGB").resize((PORTRAIT_SIZE, PORTRAIT_SIZE), Image.LANCZOS)
    portrait.save(target, "JPEG", quality=JPEG_QUALITY, optimize=True)


def ensure_mipmaps(target: Path) -> None:
    settings = target.with_name(target.name + ".import")
    if not settings.exists():
        settings.write_text(IMPORT_STUB)
        return
    text = settings.read_text()
    settings.write_text(text.replace("mipmaps/generate=false", "mipmaps/generate=true"))


def wire_portrait(text: str, resource_path: str) -> str:
    """Add the texture and the `portrait` line to a .tres that has none. Targeted edits, never a rewrite."""
    if PORTRAIT_LINE.search(text):
        return text
    ext_lines = list(EXT_RESOURCE.finditer(text))
    if not ext_lines:
        raise ValueError("no ext_resource to anchor on")

    resource_id = f"{len(ext_lines) + 1}_portrait"
    newline = "\r\n" if "\r\n" in text else "\n"
    text = text.rstrip("\r\n") + f'{newline}portrait = ExtResource("{resource_id}"){newline}'
    texture = f'{newline}[ext_resource type="Texture2D" path="{resource_path}" id="{resource_id}"]'
    ext_at = ext_lines[-1].end()
    text = text[:ext_at] + texture + text[ext_at:]

    header, separator, rest = text.partition("\n")  # editor-saved files omit load_steps; never add it
    header = LOAD_STEPS.sub(lambda match: f"load_steps={int(match.group(1)) + 1}", header, count=1)
    return header + separator + rest


def install(stem: str, raw: Path) -> bool:
    """Write one portrait. True when its .tres was newly wired."""
    tres = species_tres(stem)
    target = tres.with_suffix(".jpg")
    write_portrait(raw / stem / f"{stem}_compendium.png", target)
    ensure_mipmaps(target)

    text = tres.read_bytes().decode("utf-8")  # bytes, so line endings survive a rewrite
    wired = wire_portrait(text, "res://" + target.relative_to(CLIENT_SRC).as_posix())
    if wired == text:
        return False
    tres.write_bytes(wired.encode("utf-8"))
    return True


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--raw", type=Path, default=DEFAULT_RAW, help=f"raw art folder (default {DEFAULT_RAW})")
    args = parser.parse_args(argv)

    stems = approved_stems(args.raw)
    newly_wired = sum(install(stem, args.raw) for stem in stems)
    print(f"Wrote {len(stems)} portraits to {BESTIA_DB}, wired {newly_wired} new ones.")


if __name__ == "__main__":
    main()
