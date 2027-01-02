"""Builds the palette texture every equipment model is coloured from.

Each column is one material, as a vertical gradient: light at the top, dark at the bottom. A face takes its colour
from the middle of a column, and how far up it sits picks the shade. All weapons and armor share this one texture,
so they share one material on the entity uber shader. Run from the repo root:

    python3 tools/client/build_equipment_palette.py

A model generator in Blender imports this file for the UVs: `uv("steel_blue", 0.5)`.
"""

from pathlib import Path

OUT = Path("clients/godot/src/Game/Item/Equipment/equipment_palette.png")

# The texture keeps this many columns, used or not, so a UV stays valid when a colour is added.
COLUMN_COUNT = 32
# 16 px keep a column apart from its neighbours down to the 1/8 mipmap, and match the 4 px VRAM compression blocks.
COLUMN_WIDTH = 16
HEIGHT = 128
# The bottom of a column is the base colour times DARKEST; the top is the base colour moved this far to white.
DARKEST, LIGHTEST = 0.5, 0.4

# Name and base colour (sRGB). A model stores the column index in its UVs, so a new colour takes the next free
# column at the end: never reorder or remove one.
COLUMNS = [
    ("iron", (72, 73, 76)),
    ("steel", (150, 158, 166)),
    ("steel_blue", (108, 146, 186)),
    ("blackened", (40, 41, 44)),
    ("bronze", (176, 120, 62)),
    ("copper", (184, 104, 70)),
    ("silver", (196, 200, 206)),
    ("gold", (222, 176, 66)),
    ("wood_light", (190, 146, 98)),
    ("wood", (140, 94, 56)),
    ("wood_dark", (90, 60, 40)),
    ("leather_light", (180, 118, 74)),
    ("leather", (150, 84, 48)),
    ("leather_dark", (92, 56, 38)),
    ("linen", (222, 214, 192)),
    ("cloth_red", (166, 50, 46)),
    ("cloth_blue", (52, 82, 150)),
    ("cloth_green", (70, 116, 62)),
    ("bone", (224, 214, 186)),
    ("stone", (128, 126, 120)),
    ("gem_red", (210, 40, 56)),
    ("gem_blue", (50, 110, 230)),
    ("gem_green", (40, 180, 100)),
    ("gem_purple", (150, 70, 200)),
    ("pine", (186, 112, 52)),
]
assert len(COLUMNS) <= COLUMN_COUNT
INDEX = {name: i for i, (name, _) in enumerate(COLUMNS)}


def uv(name: str, shade: float = 0.5) -> tuple[float, float]:
    """The UV of colour [name]: shade 0 is the darkest end, 1 the lightest, 0.5 the base colour."""
    margin = 2 / HEIGHT
    return (INDEX[name] + 0.5) / COLUMN_COUNT, margin + shade * (1 - 2 * margin)


def shade_of(base, v: float):
    """v runs from 0 at the bottom to 1 at the top, with the base colour at 0.5."""
    if v < 0.5:
        return tuple(round(c * (DARKEST + (1 - DARKEST) * v * 2)) for c in base)
    return tuple(round(c + (255 - c) * LIGHTEST * (v - 0.5) * 2) for c in base)


def main():
    from PIL import Image

    unused = (255, 0, 255)
    image = Image.new("RGB", (COLUMN_COUNT * COLUMN_WIDTH, HEIGHT), unused)
    pixels = image.load()
    for column, (_, base) in enumerate(COLUMNS):
        for row in range(HEIGHT):
            colour = shade_of(base, 1 - row / (HEIGHT - 1))  # image rows run top-down
            for x in range(column * COLUMN_WIDTH, (column + 1) * COLUMN_WIDTH):
                pixels[x, row] = colour
    OUT.parent.mkdir(parents=True, exist_ok=True)
    image.save(OUT)
    print(f"wrote {OUT}: {len(COLUMNS)} of {COLUMN_COUNT} columns used")


if __name__ == "__main__":
    main()
