#!/usr/bin/env python3
"""Check all 513 observations per sprite against 2.8.222, starting at the first observed phase."""
import argparse
import collections
import csv
import hashlib
import json
from pathlib import Path
import struct
import sys
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def cycle(image, metadata):
    width, height = struct.unpack(">II", image[16:24])
    config = json.loads(metadata)["animation"]
    require("width" not in config and "height" not in config and height % width == 0,
            "Expected a strip of square frames")
    result = []
    for pos, entry in enumerate(config.get("frames") or range(height // width)):
        index = entry["index"] if isinstance(entry, dict) else entry
        frame = entry if isinstance(entry, dict) else {}
        duration = frame.get("time", config.get("frametime", 1))
        result.extend((pos, index, duration, k, config.get("interpolate", False)) for k in range(duration))
    return result


def compare(original, directory, loader, output):
    actual = collections.defaultdict(list)
    with (directory / "animation.tsv").open(encoding="utf-8") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            track = actual[row["sprite"]]
            require(int(row["tick"]) == len(track), f"Missing or duplicate sample {row}")
            require(row["interpolate"] in ("true", "false"), f"Invalid interpolation state {row}")
            fields = tuple(int(row[key]) for key in ("position", "frame", "duration", "subframe"))
            track.append((*fields, row["interpolate"] == "true"))
    require(len(actual) == 30, f"Unexpected set of animations {list(actual)}")
    with (directory / "animation-control.tsv").open(encoding="utf-8") as stream:
        control = list(csv.DictReader(stream, delimiter="\t"))
    require(len(control) == 513, "Incomplete vanilla water control")
    for tick, sample in enumerate(control):
        require(int(sample["tick"]) == tick, f"Missing control sample {tick}")
        first = int(control[0]["phase"])
        period = int(control[0]["period"])
        require(period > 1 and int(sample["period"]) == period, "Unexpected water cycle")
        require(int(sample["phase"]) == (first + tick) % period,
                f"Vanilla water clock discontinuity at tick {tick}. Repeat the capture without pauses.")
    path = directory / "mods" / f"ic2-26.4-{loader}.jar"
    with zipfile.ZipFile(path) as mod, zipfile.ZipFile(directory / "ic2/classic-2.8.222.zip") as cache:
        names = mod.read("ic2/legacy-assets.tsv").decode().splitlines()
        for row in csv.reader(names, delimiter="\t"):
            loc, source = row[:2]
            if not loc.endswith(".png.mcmeta"):
                continue
            sprite = loc[len("assets/ic2/textures/"):-len(".png.mcmeta")]
            image, metadata = original.read(source[:-7]), original.read(source)
            require(cache.read(loc[:-7]) == image and cache.read(loc) == metadata, f"Changed files for {sprite}")
            expected = cycle(image, metadata)
            # The item-only water variant uses the same dimensions, sequence
            # and interpolation as the mask from the imported pack.
            sprites = [sprite]
            if sprite == "block/fluid/distilled_water_still":
                sprites.append("block/fluid/water_still")
            for name in sprites:
                track = actual.pop(name)
                require(len(track) == 513 and len(track) > len(expected), f"Missing wraparound for {name}")
                start = expected.index(track[0])
                errors = [k for k, v in enumerate(track) if v != expected[(start + k) % len(expected)]]
                output.writerow([loader, name, expected[-1][0] + 1, len(expected), len(track),
                                 (len(track) - 1) // len(expected), track[0][0], track[0][3], len(errors)])
                require(not errors, f"Different clock for {name} at ticks {errors[:8]}")
    require(not actual, f"Extra animated sprites {list(actual)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("fabric", type=Path, help="Fabric test game directory")
    parser.add_argument("neoforge", type=Path, help="NeoForge test game directory")
    args = parser.parse_args()
    require(hashlib.sha256(args.original.read_bytes()).hexdigest() ==
            "f96b1886b6d060b308fb811029d5c5cc76deb17b835aa368dcb6071f2de290d4", "Expected IC2 2.8.222")
    output = csv.writer(sys.stdout, delimiter="\t", lineterminator="\n")
    output.writerow(["loader", "sprite", "sequence_length", "period", "ticks", "cycles",
                     "first_position", "first_subframe", "mismatches"])
    with zipfile.ZipFile(args.original) as original:
        for loader in ("fabric", "neoforge"):
            compare(original, getattr(args, loader), loader, output)


if __name__ == "__main__":
    main()
