#!/usr/bin/env python3
"""Check two IconDiff reports against the same IC² 2.8.222 catalog captures."""
import argparse
from pathlib import Path
import sys


CATALOG = Path(__file__).resolve().parents[2] / "common/src/main/resources/ic2/creative.tsv"
HEADER = "index item variant originalInk actualInk shapeChanged exact changedOver32 magenta".split()
PIXELS = 32 * 32
# 25 entries measured on all three visible faces of the legacy models.
CUBES = (2, *range(70, 78), 93, 94, *range(115, 124), 125, 126, 127, 129, 130)
PIPES = range(617, 625)
SLOTS = sorted((*CUBES, 67, 105, 108, 190, 197, *PIPES))


def load(path, catalog):
    lines = path.read_text(encoding="utf-8").splitlines()
    if len(lines) != 629 or lines[0].split("\t") != HEADER:
        raise ValueError(f"{path}: expected IconDiff header and 628 rows")
    rows = []
    for index, line in enumerate(lines[1:]):
        fields = line.split("\t")
        if len(fields) != len(HEADER) or fields[:3] != [str(index), *catalog[index]]:
            raise ValueError(f"{path}: wrong slot, item or variant at index {index}")
        if not all(n.isascii() and n.isdecimal() and int(n) <= PIXELS for n in fields[3:]):
            raise ValueError(f"{path}: invalid pixel count at index {index}")
        before, after, shape, exact, over32, magenta = map(int, fields[3:])
        if (max(shape, over32) > PIXELS - exact or magenta > after
                or not abs(before - after) <= shape <= min(before + after, 2 * PIXELS - before - after)
                or (before + after - shape) % 2):
            raise ValueError(f"{path}: inconsistent pixel counts at index {index}")
        rows.append((before, PIXELS - exact, over32))
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fabric", type=Path)
    parser.add_argument("neoforge", type=Path)
    parser.add_argument("--strict", action="store_true", help="Require exact pixels even for pipes")
    args = parser.parse_args()
    try:
        if args.fabric.samefile(args.neoforge):
            raise ValueError("Supply separate Fabric and NeoForge reports")
        catalog = [s.partition("\t")[::2] for s in CATALOG.read_text(encoding="utf-8").splitlines()]
        if len(catalog) != 628:
            raise ValueError(f"{CATALOG}: expected 628 entries")
        fabric = load(args.fabric, catalog)
        neoforge = load(args.neoforge, catalog)
        for i in range(len(catalog)):
            if fabric[i][0] != neoforge[i][0]:
                raise ValueError(f"Different reference ink at index {i}")
    except (OSError, ValueError) as error:
        parser.error(str(error))

    failed = False
    print("loader\tindex\titem\tvariant\tdifferentPixels\tchangedOver32\tstatus")
    for loader, rows in (("Fabric", fabric), ("NeoForge", neoforge)):
        exact = tolerated = 0
        for i in SLOTS:
            ink, changed, over32 = rows[i]
            if ink and not changed:
                exact += 1
                continue
            allowed = ink and not args.strict and i in PIPES and changed == 1 and not over32
            if allowed:
                tolerated += 1
            else:
                failed = True
            print(loader, i, *catalog[i], changed, over32, "tolerated" if allowed else "FAIL", sep="\t")
        print(f"{loader}: {exact}/{len(SLOTS)} exact, {tolerated} tolerated, "
              f"{len(SLOTS) - exact - tolerated} failed", file=sys.stderr)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
