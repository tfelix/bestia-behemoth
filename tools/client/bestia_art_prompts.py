#!/usr/bin/env python3
"""Write the Higgsfield prompts for every bestia in assets/bestia-art/bestias.yaml to assets/bestia-art/prompts.csv.

    python3 tools/client/bestia_art_prompts.py

Each bestia gets two square images, both from GPT Image 2.6 Sunburst (2K, Mittel, Unbegrenzt):
- sheet: front, back, right and left view in a 2x2 grid on light grey, as input for a mesh generator. Cut it into
  its four quadrants later.
- compendium: a watercolour painting in its habitat on white, with its effects (fire, smoke, glow). Generate it with
  the bestia's own sheet attached as reference (the `reference` column), so both images show the same body.
"""
import csv
from pathlib import Path

import yaml

ART_DIR = Path(__file__).resolve().parents[2] / "assets" / "bestia-art"

# No game or artist names: the look should come from these words, not from copying an existing franchise.
CLEAN_ANIME = (
    "Clean anime creature design in the style of 1990s monster-collecting game artwork: bold, clean dark outlines, "
    "simple readable shapes, a small bright palette, friendly appeal, no fine texture detail."
)

# The game draws these as particles, so the sheet must not contain them. The painting shows them.
NO_EFFECTS = (
    "Do not draw any fire, flames, embers, sparks, smoke, steam, mist, glow, light rays, magic or particles; "
    "the game adds these as effects."
)

SIZE = {
    "small": "a small creature",
    "medium": "a medium-sized creature",
    "large": "a large creature",
    "huge": "a huge boss creature",
}


def left_out_effects(bestia: dict) -> str:
    effects = bestia.get("effects")
    return f"In particular, leave out {effects}; draw only the solid body." if effects else ""


def shown_effects(bestia: dict) -> str:
    effects = bestia.get("effects")
    return f"Unlike the sheet, the painting also shows {effects}." if effects else ""


def sheet_prompt(bestia: dict) -> str:
    return " ".join(filter(None, [
        f"Character model sheet of {bestia['name']}, {SIZE[bestia['size']]}.",
        bestia["look"],
        # Each quadrant becomes one input image for the mesh generator, so no view may cross into another.
        "A square image split into a 2x2 grid of four equal quadrants. Each quadrant shows the same creature once, "
        "at the same scale and height: top left front view, top right back view, bottom left right side view with "
        "the head pointing to the right edge, bottom right left side view with the head pointing to the left edge. "
        "Each view is centred in its quadrant with a wide empty margin, and no part of it, tail and ears included, "
        "touches or crosses into another quadrant. No dividing lines.",
        "Orthographic, no perspective, neutral standing pose, mouth closed, limbs slightly apart from the body.",
        "Flat colours only: no shading, no shadow tones, no highlights, no gradients, no cast shadows. "
        "Plain very light neutral grey background (#f0f0f0).",
        NO_EFFECTS,
        left_out_effects(bestia),
        "All four views match exactly: same colours, markings and number of parts, with no extra or missing limbs, "
        "tails, ears, eyes or fingers.",
        CLEAN_ANIME,
        "No text, no labels, no frames, no floor drawn.",
    ]))


def compendium_prompt(bestia: dict) -> str:
    return " ".join(filter(None, [
        f"Hand-drawn watercolour illustration of {bestia['name']} for a naturalist's bestiary.",
        "The attached model sheet is the exact body: same shape, colours, markings and number of parts, "
        "with no extra tails, limbs or features.",
        bestia["look"],
        shown_effects(bestia),
        f"It is shown {bestia['setting']}, in a lively, natural pose.",
        "Loose pencil underdrawing, soft transparent watercolour washes with gentle blooms and visible paper grain. "
        "The painted scene has soft, ragged edges and sits in the middle of the image, surrounded on every side by "
        "a wide margin of bare white paper that runs off all four image edges.",
        "Simple, clean creature design with clear shapes and friendly appeal, like 1990s monster-collecting game "
        "artwork, not realistic.",
        "No text, no labels, no border.",
    ]))


def main():
    bestias = yaml.safe_load((ART_DIR / "bestias.yaml").read_text())
    with open(ART_DIR / "prompts.csv", "w", newline="") as out:
        writer = csv.writer(out)
        writer.writerow(["id", "name", "variant", "aspect_ratio", "file", "reference", "prompt"])
        for bestia in bestias:
            stem = f"{bestia['id']}_{bestia['slug']}"
            writer.writerow([bestia["id"], bestia["name"], "sheet", "1:1", f"{stem}_sheet.png", "",
                             sheet_prompt(bestia)])
            writer.writerow([bestia["id"], bestia["name"], "compendium", "1:1", f"{stem}_compendium.png",
                             f"{stem}_sheet.png", compendium_prompt(bestia)])
    print(f"{len(bestias)} bestia, {len(bestias) * 2} prompts -> {ART_DIR / 'prompts.csv'}")


if __name__ == "__main__":
    main()
