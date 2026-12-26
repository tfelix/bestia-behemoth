"""Reading and writing glTF for the build scripts that need no Blender."""
import json
import struct
from pathlib import Path

WIDTHS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}
FORMATS = {5126: ("f", 4), 5125: ("I", 4), 5123: ("H", 2)}
FLOAT, UNSIGNED_SHORT = 5126, 5123
VERTICES, INDICES = 34962, 34963


class GltfFile:
    """A .gltf with its .bin beside it, or a .glb."""

    def __init__(self, path: Path):
        if path.suffix == ".gltf":
            self.document = json.loads(path.read_text())
            self.data = (path.parent / self.document["buffers"][0]["uri"]).read_bytes()
        else:
            content = path.read_bytes()
            (length,) = struct.unpack_from("<I", content, 12)
            self.document = json.loads(content[20:20 + length])
            self.data = content[20 + length + 8:]

    def read(self, index):
        """The accessor's rows. The only normalized ones the kits have are shorts."""
        accessor = self.document["accessors"][index]
        view = self.document["bufferViews"][accessor["bufferView"]]
        width = WIDTHS[accessor["type"]]
        code, size = FORMATS[accessor["componentType"]]
        offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        stride = view.get("byteStride", width * size)
        rows = [struct.unpack_from(f"<{width}{code}", self.data, offset + i * stride) for i in range(accessor["count"])]
        return [tuple(x / 65535 for x in row) for row in rows] if accessor.get("normalized") else rows


class GlbWriter:
    """Collects accessors and meshes and writes them as one .glb, one node per mesh."""

    def __init__(self, generator):
        self.document = {
            "asset": {"version": "2.0", "generator": generator},
            "scene": 0, "scenes": [{"nodes": []}],
            "nodes": [], "meshes": [], "accessors": [], "bufferViews": [],
        }
        self.data = bytearray()

    def store_vertices(self, rows, bounds=False):
        return self._store(rows, "f", FLOAT, f"VEC{len(rows[0])}", VERTICES, bounds)

    def store_indices(self, indices):
        return self._store([(i,) for i in indices], "H", UNSIGNED_SHORT, "SCALAR", INDICES, False)

    def add_mesh(self, name, primitives):
        self.document["scenes"][0]["nodes"].append(len(self.document["nodes"]))
        self.document["nodes"].append({"name": name, "mesh": len(self.document["meshes"])})
        self.document["meshes"].append({"name": name, "primitives": primitives})

    def _store(self, rows, code, component, kind, target, bounds):
        accessor = {
            "bufferView": len(self.document["bufferViews"]), "componentType": component, "count": len(rows),
            "type": kind}
        if bounds:
            accessor["min"] = [min(axis) for axis in zip(*rows)]
            accessor["max"] = [max(axis) for axis in zip(*rows)]
        packed = b"".join(struct.pack(f"<{len(row)}{code}", *row) for row in rows)
        self.document["bufferViews"].append(
            {"buffer": 0, "byteOffset": len(self.data), "byteLength": len(packed), "target": target})
        self.data.extend(packed + b"\0" * (-len(packed) % 4))
        self.document["accessors"].append(accessor)
        return len(self.document["accessors"]) - 1

    def write(self, path: Path):
        self.document["buffers"] = [{"byteLength": len(self.data)}]
        text = json.dumps(self.document, separators=(",", ":")).encode()
        text += b" " * (-len(text) % 4)
        total = 12 + 8 + len(text) + 8 + len(self.data)
        path.write_bytes(
            struct.pack("<4sII", b"glTF", 2, total)
            + struct.pack("<I4s", len(text), b"JSON") + text
            + struct.pack("<I4s", len(self.data), b"BIN\0") + bytes(self.data))
