#!/usr/bin/env python3
"""Build the client's app icon from the brand emblem: the emblem on a dark rounded tile.

    python3 tools/client/build_app_icon.py

Writes app_icon.png (Linux, the Godot editor and the exported .exe) and app_icon.ico (the running game's window and
taskbar button on Windows) into the client. Needs `pip install pillow`.
"""
import sys
from pathlib import Path

try:
    from PIL import Image, ImageDraw
except ImportError as error:
    sys.exit(f"{error}. Install the dependency with: pip install pillow")

REPO_ROOT = Path(__file__).resolve().parents[2]
EMBLEM = REPO_ROOT / "assets" / "brand" / "bestia_dragon_b_emblem_detailed.png"
CLIENT_SRC = REPO_ROOT / "clients" / "godot" / "src"

MASTER_SIZE = 1024
PNG_SIZE = 256
# Godot hands Windows the largest entry, and Windows shrinks that to its 32 px icon size without smoothing.
# A larger entry here would bring the jagged taskbar icon back.
ICO_SIZES = (16, 32)

TILE_COLOUR = (10, 26, 42, 255)
TILE_RADIUS = 0.2
EMBLEM_SHARE = 0.84
# Fainter pixels are the emblem's soft glow, which would make it count as larger than it looks.
VISIBLE_ALPHA = 20


def draw_master() -> Image.Image:
    master = Image.new("RGBA", (MASTER_SIZE, MASTER_SIZE), (0, 0, 0, 0))
    edge = MASTER_SIZE - 1
    ImageDraw.Draw(master).rounded_rectangle((0, 0, edge, edge), radius=MASTER_SIZE * TILE_RADIUS, fill=TILE_COLOUR)

    emblem = Image.open(EMBLEM).convert("RGBA")
    emblem = emblem.crop(emblem.getchannel("A").point(lambda alpha: 255 if alpha > VISIBLE_ALPHA else 0).getbbox())
    scale = MASTER_SIZE * EMBLEM_SHARE / max(emblem.size)
    emblem = emblem.resize((round(emblem.width * scale), round(emblem.height * scale)), Image.LANCZOS)
    master.alpha_composite(emblem, ((MASTER_SIZE - emblem.width) // 2, (MASTER_SIZE - emblem.height) // 2))
    return master


def main() -> None:
    master = draw_master()
    master.resize((PNG_SIZE, PNG_SIZE), Image.LANCZOS).save(CLIENT_SRC / "app_icon.png", optimize=True)

    small, large = (master.resize((size, size), Image.LANCZOS) for size in ICO_SIZES)
    large.save(
        CLIENT_SRC / "app_icon.ico", sizes=[(size, size) for size in ICO_SIZES], append_images=[small], bitmap_format="bmp"
    )


if __name__ == "__main__":
    main()
