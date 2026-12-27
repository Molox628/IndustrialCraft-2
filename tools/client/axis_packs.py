"""Generate three opt-in resource packs for AxisUvSurvey in a disposable client."""
from itertools import product
from pathlib import Path
import argparse
import json
import struct
import zipfile
import zlib

SIDES = ("down", "up", "north", "south", "west", "east")
WIRE = "ic2:block/energy/copper_cable_0"


def chunk(name, data):
    return struct.pack(">I", len(data)) + name + data + struct.pack(">I", zlib.crc32(name + data))


def gradient(n):
    rows = bytearray()
    for y in range(n):
        rows.append(0)
        for x in range(n):
            rows.extend((x * 255 // (n - 1), y * 255 // (n - 1), 10 if x < y else 250, 255))
    header = struct.pack(">IIBBBBB", n, n, 8, 6, 0, 0, 0)
    return bytes.fromhex("89504e470d0a1a0a") + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


def textures(pack, custom):
    image = gradient(32)
    for name in ("energy/copper_cable_0", "energy/copper_cable_1_red", "energy/detector_cable_active",
                 "energy/glass_cable_white", "pipe_side", "pipe_medium"):
        pack.writestr(f"assets/ic2/textures/block/{name}.png", image)
    if custom:
        faces = {
            "north": dict(texture="#ic2_axis_wire", uv=[1, 2, 3, 4], rotation=90),
            "west": dict(texture="#ic2_axis_wire", uv=[5, 6, 7, 8]),
            "east": dict(texture="#ic2_axis_wire", rotation=270),
            "up": dict(texture="#wire"),
            "down": dict(texture="#wire", uv=[13, 14, 9, 10]),
        }
        model = dict(parent="minecraft:block/block", textures=dict(wire=WIRE, particle="#wire", ic2_axis_wire="#wire"),
                     elements=[{"from": [5, 4, 0], "to": [11, 12, 6], "faces": faces}])
        pack.writestr("assets/ic2/models/block/copper_cable_arm.json", json.dumps(model))


def locked(pack):
    # Compare inherited geometry to a plain model with no projection marker.
    for suffix in ("", "_arm"):
        faces = {side: dict(texture="#wire") for side in SIDES if not suffix or side != "south"}
        element = {"from": [6, 6, 0 if suffix else 6], "to": [10, 10, 6 if suffix else 10], "faces": faces}
        model = dict(parent="minecraft:block/block", textures=dict(particle=WIRE, wire=WIRE), elements=[element])
        pack.writestr(f"assets/ic2probe/models/block/axis_control{suffix}.json", json.dumps(model))
    for block, model in (("copper_cable", "ic2:block/copper_cable"), ("tin_cable", "ic2probe:block/axis_control")):
        parts = []
        for mask, (x, y, z) in enumerate(product(range(0, 360, 90), repeat=3)):
            when = {side: str(bool(mask & (1 << i))).lower() for i, side in enumerate(SIDES)}
            for suffix in ("", "_arm"):
                parts.append(dict(when=when, apply=dict(model=model + suffix, x=x, y=y, z=z, uvlock=True)))
        pack.writestr(f"assets/ic2/blockstates/{block}.json", json.dumps(dict(multipart=parts)))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    target = parser.parse_args().directory
    target.mkdir(exist_ok=True)
    for kind in ("gradient", "author", "lock"):
        with zipfile.ZipFile(target / f"axis-{kind}.zip", "x", zipfile.ZIP_DEFLATED) as archive:
            meta = dict(description=f"IC2 axis test {kind}", min_format=[104, 0], max_format=[104, 0])
            archive.writestr("pack.mcmeta", json.dumps(dict(pack=meta)))
            if kind == "lock":
                locked(archive)
            else:
                textures(archive, kind == "author")
