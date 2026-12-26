"""Builds the furniture from Quaternius' Fantasy Props MegaKit.

    python3 tools/client/build_furniture.py

Writes into clients/godot/src/Game/World/Props/Furniture/:

- <name>.glb for each of MODELS, at the kit's own size and standing on its origin, one surface per material
- <material>_albedo.webp and <material>_normal.webp, the kit's trim sheets, which all of them share

A model's materials are the .tres files beside it, set in its import settings. Copy those for a new model.
"""
from pathlib import Path

from PIL import Image

from glb import GlbWriter, GltfFile
from raw_assets import raw_assets_root

REPO_ROOT = Path(__file__).resolve().parents[2]
KIT = raw_assets_root(REPO_ROOT) / "third_party" / "quaternius_fantasy-props-megakit_standard"
OUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "World" / "Props" / "Furniture"

MODELS = {
    "barrel": "Barrel",
    "bed": "Bed_Twin1",
    "bookcase": "Bookcase_2",
    "books_leaning": "BookGroup_Medium_1",
    "books_upright": "BookGroup_Medium_2",
    "cabinet": "Cabinet",
    "candlestick": "CandleStick_Triple",
    "chair": "Chair_1",
    "chest": "Chest_Wood",
    "mug": "Mug",
    "stool": "Stool",
    "table": "Table_Large",
}
# The books are one grey sheet that each model's vertices colour.
SURFACES = {
    "MI_Trim_Furniture": "wood", "MI_Trim_Metal": "iron", "MI_Trim_Cloth": "cloth",
    "MI_Trim_Props": "wax", "MI_Trim_Props_Vertex": "books"}
COLOURED = ("books",)
# The iron and the wax cover too little for a texture.
TEXTURED = {"wood": "T_Trim_Furniture", "cloth": "T_Trim_Cloth", "books": "T_Trim_Props"}
TEXTURE_SIZE = 1024


def surfaces_of(kit):
    """The primitives of all the kit file's meshes by the surface they are drawn with. A chest's lid is its own mesh."""
    surfaces = {}
    for mesh in kit.document["meshes"]:
        for primitive in mesh["primitives"]:
            material = kit.document["materials"][primitive["material"]]["name"]
            surfaces.setdefault(SURFACES[material], []).append(primitive)

    return surfaces


def build_model(name, kit_name):
    kit = GltfFile(KIT / "Exports" / "glTF" / f"{kit_name}.gltf")
    glb = GlbWriter("build_furniture.py")
    surfaces = surfaces_of(kit)
    glb.document["materials"] = [{"name": surface} for surface in surfaces]
    primitives = []
    triangles = 0
    for material, (surface, parts) in enumerate(surfaces.items()):
        vertices = {"POSITION": [], "NORMAL": [], "TEXCOORD_0": []}
        if surface in COLOURED:
            vertices["COLOR_0"] = []
        indices = []
        for part in parts:
            start = len(vertices["POSITION"])
            for attribute, rows in vertices.items():
                rows.extend(kit.read(part["attributes"][attribute]))
            indices.extend(start + i for (i,) in kit.read(part["indices"]))

        attributes = {
            attribute: glb.store_vertices(rows, bounds=attribute == "POSITION") for attribute, rows in vertices.items()}
        primitives.append({"attributes": attributes, "indices": glb.store_indices(indices), "material": material})
        triangles += len(indices) // 3

    glb.add_mesh(name, primitives)
    glb.write(OUT / f"{name}.glb")
    print(f"{name:14s} {triangles:5d} triangles  {', '.join(surfaces)}")


def write_textures():
    for surface, texture in TEXTURED.items():
        for kind, suffix in (("BaseColor", "albedo"), ("Normal", "normal")):
            image = Image.open(KIT / "Textures" / f"{texture}_{kind}.png").convert("RGB")
            path = OUT / f"{surface}_{suffix}.webp"
            image.resize((TEXTURE_SIZE, TEXTURE_SIZE), Image.LANCZOS).save(path, quality=90, method=6)
            print(f"{path.name} {path.stat().st_size // 1024} KiB")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, kit_name in MODELS.items():
        build_model(name, kit_name)
    write_textures()


if __name__ == "__main__":
    main()
