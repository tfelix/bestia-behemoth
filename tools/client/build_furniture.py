"""Builds the furniture and the crafting stations from Quaternius' Fantasy Props MegaKit.

    python3 tools/client/build_furniture.py

Writes into clients/godot/src/Game/World/Props/Furniture/:

- <name>.glb for each of MODELS, at the kit's own size and standing on its origin: one mesh, one surface per material
- <material>_albedo.webp and <material>_normal.webp, the kit's trim sheets, which all of them share, and
  props_metallic.webp

A model's materials are the .tres files beside it, set in its import settings. Copy those for a new model.
"""
from pathlib import Path

from PIL import Image

from glb import GlbWriter, GltfFile
from raw_assets import raw_assets_root

REPO_ROOT = Path(__file__).resolve().parents[2]
KIT = raw_assets_root(REPO_ROOT) / "third_party" / "quaternius_fantasy-props-megakit_standard"
OUT = REPO_ROOT / "clients" / "godot" / "src" / "Game" / "World" / "Props" / "Furniture"

# A kit model, or several with where each stands: x, y up and z to the front, in metres.
MODELS = {
    "alchemy_laboratory": {
        "Workbench": (0, 0, -0.48), "Shelf_Small_Bottles": (-0.3, 0.91, -0.95), "Potion_1": (0.45, 0.89, -0.45),
        "Potion_2": (0.62, 0.89, -0.6), "Potion_4": (0.8, 0.89, -0.4), "Cauldron": (0, 0, 0.5)},
    "barrel": "Barrel",
    "bed": "Bed_Twin1",
    "bookcase": "Bookcase_2",
    "books_leaning": "BookGroup_Medium_1",
    "books_upright": "BookGroup_Medium_2",
    "cabinet": "Cabinet",
    "candlestick": "CandleStick_Triple",
    "chair": "Chair_1",
    "chest": "Chest_Wood",
    "forge": {"WeaponStand": (-1.1, 0, -0.3), "Anvil_Log": (0.45, 0, 0.1), "Bucket_Metal": (1.3, 0, 0.4)},
    "gem_cut_station": {"Whetstone": (0, 0, -0.08)},
    "mug": "Mug",
    "stool": "Stool",
    "table": "Table_Large",
    "workbench": {"Workbench": (0, 0, 0), "Workbench_Drawers": (0, 0, 0)},
}
SURFACES = {
    "MI_Trim_Furniture": "wood", "MI_Trim_Metal": "iron", "MI_Trim_Cloth": "cloth",
    "MI_Trim_Props": "props", "MI_Trim_Props_Vertex": "props_coloured"}
# Drawn with the texture of the props, times the colour of the model's vertices.
COLOURED = ("props_coloured",)
# The iron covers too little for a texture.
TEXTURED = {"wood": "T_Trim_Furniture", "cloth": "T_Trim_Cloth", "props": "T_Trim_Props"}
TEXTURE_SIZE = 1024


def parts_by_surface(models):
    """Every primitive of the kit's models, with its file and where it stands, by the surface it is drawn with."""
    surfaces = {}
    for kit_name, place in models.items():
        kit = GltfFile(KIT / "Exports" / "glTF" / f"{kit_name}.gltf")
        for mesh in kit.document["meshes"]:
            for primitive in mesh["primitives"]:
                material = kit.document["materials"][primitive["material"]]["name"]
                surfaces.setdefault(SURFACES[material], []).append((kit, primitive, place))

    return surfaces


def build_model(name, models):
    glb = GlbWriter("build_furniture.py")
    surfaces = parts_by_surface(models)
    glb.document["materials"] = [{"name": surface} for surface in surfaces]
    primitives = []
    triangles = 0
    for material, (surface, parts) in enumerate(surfaces.items()):
        vertices = {"POSITION": [], "NORMAL": [], "TEXCOORD_0": []}
        if surface in COLOURED:
            vertices["COLOR_0"] = []
        indices = []
        for kit, primitive, place in parts:
            start = len(vertices["POSITION"])
            for attribute, rows in vertices.items():
                part = kit.read(primitive["attributes"][attribute])
                rows.extend(moved(part, place) if attribute == "POSITION" else part)
            indices.extend(start + i for (i,) in kit.read(primitive["indices"]))

        attributes = {
            attribute: glb.store_vertices(rows, bounds=attribute == "POSITION") for attribute, rows in vertices.items()}
        primitives.append({"attributes": attributes, "indices": glb.store_indices(indices), "material": material})
        triangles += len(indices) // 3

    glb.add_mesh(name, primitives)
    glb.write(OUT / f"{name}.glb")
    print(f"{name:18s} {triangles:5d} triangles  {', '.join(surfaces)}")


def moved(positions, place):
    if not any(place):
        return positions  # Adding 0 turns a -0.0 into 0.0, which changes the file but not the model.
    return [tuple(axis + offset for axis, offset in zip(position, place)) for position in positions]


def write_textures():
    for surface, texture in TEXTURED.items():
        for kind, suffix in (("BaseColor", "albedo"), ("Normal", "normal")):
            write_texture(Image.open(KIT / "Textures" / f"{texture}_{kind}.png").convert("RGB"), f"{surface}_{suffix}")

    # The tools on the anvil's log are metal, the log is not, and both are on this sheet.
    write_texture(Image.open(KIT / "Textures" / "T_Trim_Props_ORM.png").getchannel("B"), "props_metallic")


def write_texture(image, name):
    path = OUT / f"{name}.webp"
    image.resize((TEXTURE_SIZE, TEXTURE_SIZE), Image.LANCZOS).save(path, quality=90, method=6)
    print(f"{path.name} {path.stat().st_size // 1024} KiB")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, models in MODELS.items():
        build_model(name, {models: (0, 0, 0)} if isinstance(models, str) else models)
    write_textures()


if __name__ == "__main__":
    main()
