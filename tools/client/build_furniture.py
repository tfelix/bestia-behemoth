"""Builds the furniture and the crafting stations from Quaternius' Fantasy Props MegaKit.

    python3 tools/client/build_furniture.py

Writes into clients/godot/src/Game/World/Props/Furniture/:

- <name>.glb for each of MODELS, at the kit's own size and standing on its origin: one mesh with one surface, and the
  texture layer in its second UV
- furniture_albedo.webp and furniture_normal.webp, the kit's trim sheets as layers stacked on each other. The albedo's
  alpha is how metallic it is.

They all share furniture.tres, set in a model's import settings. Copy those for a new model.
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
# The order is the layer index. The roughness and the metal of each are in furniture.tres.
WOOD, CLOTH, PROPS, IRON = range(4)
LAYER_TEXTURES = ["T_Trim_Furniture", "T_Trim_Cloth", "T_Trim_Props", None]
LAYER_OF_MATERIAL = {
    "MI_Trim_Furniture": WOOD, "MI_Trim_Cloth": CLOTH, "MI_Trim_Props": PROPS, "MI_Trim_Props_Vertex": PROPS,
    "MI_Trim_Metal": IRON}
# The kit means the vertex colours of this one only.
COLOURED = "MI_Trim_Props_Vertex"
WHITE = (1.0, 1.0, 1.0, 1.0)
LAYER_SIZE = 1024
# The iron covers too little for a texture.
IRON_COLOUR = (107, 112, 120)
FLAT_NORMAL = (128, 128, 255)


def parts_of(models):
    """Every primitive of the kit's models, with its file, its material and where it stands."""
    for kit_name, place in models.items():
        kit = GltfFile(KIT / "Exports" / "glTF" / f"{kit_name}.gltf")
        for mesh in kit.document["meshes"]:
            for primitive in mesh["primitives"]:
                yield kit, primitive, kit.document["materials"][primitive["material"]]["name"], place


def build_model(name, models):
    glb = GlbWriter("build_furniture.py")
    glb.document["materials"] = [{"name": "furniture"}]
    parts = list(parts_of(models))
    vertices = {"POSITION": [], "NORMAL": [], "TEXCOORD_0": [], "TEXCOORD_1": []}
    if any(material == COLOURED for _, _, material, _ in parts):
        vertices["COLOR_0"] = []

    indices = []
    for kit, primitive, material, place in parts:
        start = len(vertices["POSITION"])
        positions = kit.read(primitive["attributes"]["POSITION"])
        vertices["POSITION"].extend(moved(positions, place))
        for attribute in ("NORMAL", "TEXCOORD_0"):
            vertices[attribute].extend(kit.read(primitive["attributes"][attribute]))
        vertices["TEXCOORD_1"].extend([(float(LAYER_OF_MATERIAL[material]), 0.0)] * len(positions))
        if "COLOR_0" in vertices:
            vertices["COLOR_0"].extend(
                kit.read(primitive["attributes"]["COLOR_0"]) if material == COLOURED else [WHITE] * len(positions))
        indices.extend(start + i for (i,) in kit.read(primitive["indices"]))

    attributes = {
        attribute: glb.store_vertices(rows, bounds=attribute == "POSITION") for attribute, rows in vertices.items()}
    glb.add_mesh(name, [{"attributes": attributes, "indices": glb.store_indices(indices), "material": 0}])
    glb.write(OUT / f"{name}.glb")
    print(f"{name:18s} {len(indices) // 3:5d} triangles {len(vertices['POSITION']):5d} vertices")


def moved(positions, place):
    if not any(place):
        return positions  # Adding 0 turns a -0.0 into 0.0, which changes the file but not the model.
    return [tuple(axis + offset for axis, offset in zip(position, place)) for position in positions]


def write_textures():
    write_layers("BaseColor", "albedo", IRON_COLOUR, with_metal=True)
    write_layers("Normal", "normal", FLAT_NORMAL, with_metal=False)


def write_layers(kind, suffix, plain_colour, with_metal):
    sheet = Image.new("RGB", (LAYER_SIZE, LAYER_SIZE * len(LAYER_TEXTURES)), plain_colour)
    metal = Image.new("L", sheet.size, 255)
    for layer, texture in enumerate(LAYER_TEXTURES):
        if texture is not None:
            sheet.paste(layer_image(f"{texture}_{kind}").convert("RGB"), (0, layer * LAYER_SIZE))

    if with_metal:
        # The tools on the anvil's log are metal, the log is not, and both are on this sheet.
        metal.paste(layer_image(f"{LAYER_TEXTURES[PROPS]}_ORM").getchannel("B"), (0, PROPS * LAYER_SIZE))
        sheet.putalpha(metal)

    path = OUT / f"furniture_{suffix}.webp"
    # exact: or the colour under a part without metal is lost.
    sheet.save(path, quality=90, method=6, exact=True)
    print(f"{path.name} {path.stat().st_size // 1024} KiB")


def layer_image(name):
    image = Image.open(KIT / "Textures" / f"{name}.png")
    return image.resize((LAYER_SIZE, LAYER_SIZE), Image.LANCZOS)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, models in MODELS.items():
        build_model(name, {models: (0, 0, 0)} if isinstance(models, str) else models)
    write_textures()


if __name__ == "__main__":
    main()
