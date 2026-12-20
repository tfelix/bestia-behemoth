#!/usr/bin/env python3
"""Write the Higgsfield prompts for every bestia in assets/bestia-art/bestias.yaml to assets/bestia-art/prompts.csv.

    python3 tools/client/bestia_art_prompts.py

Each bestia gets two images:
- sheet: front, side and back view on light grey, as input for a mesh generator. Cut it into three images later.
- compendium: a watercolour painting in its habitat on white, for the compendium. About 1K is enough.

For a consistent set, approve one sheet first and pass it as style reference for the others. Then pass each
bestia's own sheet as reference for its compendium painting, so both show the same design.
"""
import csv
from pathlib import Path

import yaml

ART_DIR = Path(__file__).resolve().parents[2] / "assets" / "bestia-art"

# No game or artist names: the look should come from these words, not from copying an existing franchise.
CLEAN_ANIME = (
    "Clean anime creature design in the style of 1990s monster-collecting game artwork: bold, clean dark outlines, "
    "flat cel shading with one shadow tone, simple readable shapes, a small bright palette, friendly appeal, "
    "no fine texture detail."
)

SIZE = {
    "small": "a small creature",
    "medium": "a medium-sized creature",
    "large": "a large creature",
    "huge": "a huge boss creature",
}


def sheet_prompt(bestia: dict) -> str:
    return " ".join([
        f"Character turnaround sheet of {bestia['name']}, {SIZE[bestia['size']]}.",
        bestia["look"],
        "Three views of the same creature side by side at the same scale, standing on one ground line: "
        "front view, side view facing left, back view.",
        # Mesh generators read silhouettes: open poses and hard-edged effects keep the shape clean.
        "Orthographic, no perspective, neutral standing pose, mouth closed, limbs slightly apart from the body, "
        "even flat lighting, no cast shadows, plain very light neutral grey background (#f0f0f0). Draw fire, glow and smoke as solid shapes "
        "with clear edges.",
        CLEAN_ANIME,
        "No text, no labels, no frames, no floor drawn.",
    ])


def compendium_prompt(bestia: dict) -> str:
    return " ".join([
        f"Hand-drawn watercolour illustration of {bestia['name']} for a naturalist's bestiary.",
        bestia["look"],
        f"It is shown {bestia['setting']}, in a lively, natural pose.",
        "Loose pencil underdrawing, soft transparent watercolour washes with gentle blooms, visible paper grain, "
        "the scene fading out to plain white paper at the edges, white background.",
        "Simple, clean creature design with clear shapes and friendly appeal, like 1990s monster-collecting game "
        "artwork, not realistic.",
        "No text, no labels, no border.",
    ])


VARIANTS = [
    ("sheet", "16:9", sheet_prompt),
    ("compendium", "1:1", compendium_prompt),
]


def main():
    bestias = yaml.safe_load((ART_DIR / "bestias.yaml").read_text())
    with open(ART_DIR / "prompts.csv", "w", newline="") as out:
        writer = csv.writer(out)
        writer.writerow(["id", "name", "variant", "aspect_ratio", "file", "prompt"])
        for bestia in bestias:
            for variant, aspect_ratio, prompt in VARIANTS:
                file = f"{bestia['id']}_{bestia['slug']}_{variant}.png"
                writer.writerow([bestia["id"], bestia["name"], variant, aspect_ratio, file, prompt(bestia)])
    print(f"{len(bestias)} bestia, {len(bestias) * len(VARIANTS)} prompts -> {ART_DIR / 'prompts.csv'}")


if __name__ == "__main__":
    main()
