#!/usr/bin/env python3
"""Builds the compact offline time-zone map bundled with Sun Tracker.

Input: ``combined-with-oceans.json`` from a timezone-boundary-builder release
(https://github.com/evansiroky/timezone-boundary-builder, data © OpenStreetMap
contributors, ODbL). Output: ``tzmap.bin`` read by ``TimeZoneMap`` in the shared module.

Usage: python3 -I build_tz_map.py <combined-with-oceans.json> <out tzmap.bin> <release tag>

The world is split into 10° × 10° tiles. Each tile is rasterised at 1024 × 1024 cells
(about 1 km) and stored as a quadtree. Open-ocean zones (Etc/*) and cells outside every
zone are "don't care": a node whose cells all belong to one zone, ignoring don't-care
cells, becomes a leaf. Coastal water therefore resolves to the coastal zone, the data only
stores borders between real zones, and the app derives open-ocean zones from longitude.
Water in a tile that also holds land can take a mapped zone up to a few hundred kilometres
offshore; tiles without land use the nautical zone.

Format (all integers big-endian):
  magic "TZQ1", u8 version tag length + ASCII tag, u16 zone count, zone ids (u8 len + ASCII),
  u8 tile degrees, u8 depth, u16 tile columns, u16 tile rows,
  u32 offset per tile (row-major from 90°N, 180°W) into the node stream, then the node stream.
  Nodes are pre-order varints: 0 = split into NW, NE, SW, SE; 1 = no zone; n ≥ 2 = zone n − 2.
"""
import json
import struct
import sys

import numpy as np
from PIL import Image, ImageDraw

TILE_DEG = 10
DEPTH = 10
SIZE = 1 << DEPTH
COLS, ROWS = 360 // TILE_DEG, 180 // TILE_DEG
NONE = 0


def varint(n, out):
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return


def polygons(geometry):
    if geometry["type"] == "Polygon":
        return [geometry["coordinates"]]
    if geometry["type"] == "MultiPolygon":
        return geometry["coordinates"]
    raise ValueError(geometry["type"])


def ring_area(ring):
    xs = np.asarray([p[0] for p in ring])
    ys = np.asarray([p[1] for p in ring])
    return abs(np.dot(xs, np.roll(ys, 1)) - np.dot(ys, np.roll(xs, 1))) / 2


def build_tree(grid, x, y, size, out):
    block = grid[y:y + size, x:x + size]
    values = np.unique(block[block != NONE])
    if len(values) <= 1:
        varint(1 if len(values) == 0 else int(values[0]) + 1, out)
        return
    half = size // 2
    out.append(0)
    for dy, dx in ((0, 0), (0, half), (half, 0), (half, half)):
        build_tree(grid, x + dx, y + dy, half, out)


def main(source, target, tag):
    with open(source, encoding="utf-8") as f:
        features = json.load(f)["features"]
    zones = sorted({f["properties"]["tzid"] for f in features if not f["properties"]["tzid"].startswith("Etc/")})
    index = {z: i + 1 for i, z in enumerate(zones)}  # raster value; 0 is NONE

    # (value, exterior, holes, bbox, area); larger shapes first so enclaves are drawn on top.
    shapes = []
    for f in features:
        tzid = f["properties"]["tzid"]
        if tzid.startswith("Etc/"):
            continue
        for poly in polygons(f["geometry"]):
            ext = poly[0]
            xs = [p[0] for p in ext]
            ys = [p[1] for p in ext]
            shapes.append((index[tzid], ext, poly[1:], (min(xs), min(ys), max(xs), max(ys)), ring_area(ext)))
    shapes.sort(key=lambda s: -s[4])

    stream = bytearray()
    offsets = []
    for row in range(ROWS):
        north = 90 - row * TILE_DEG
        for col in range(COLS):
            west = -180 + col * TILE_DEG
            east, south = west + TILE_DEG, north - TILE_DEG
            scale = SIZE / TILE_DEG
            img = Image.new("I", (SIZE, SIZE), NONE)
            draw = ImageDraw.Draw(img)

            def px(ring):
                return [((lon - west) * scale, (north - lat) * scale) for lon, lat in ring]

            for value, ext, holes, (x0, y0, x1, y1), _ in shapes:
                if x1 < west or x0 > east or y1 < south or y0 > north:
                    continue
                draw.polygon(px(ext), fill=value)
                for hole in holes:
                    draw.polygon(px(hole), fill=NONE)
            grid = np.asarray(img, dtype=np.int32)
            offsets.append(len(stream))
            build_tree(grid, 0, 0, SIZE, stream)
        print(f"row {row + 1}/{ROWS}, {len(stream)} bytes", file=sys.stderr)

    header = bytearray(b"TZQ1")
    header.append(len(tag))
    header += tag.encode("ascii")
    header += struct.pack(">H", len(zones))
    for z in zones:
        header.append(len(z))
        header += z.encode("ascii")
    header += struct.pack(">BBHH", TILE_DEG, DEPTH, COLS, ROWS)
    for o in offsets:
        header += struct.pack(">I", o)
    with open(target, "wb") as f:
        f.write(header + stream)
    print(f"{len(zones)} zones, {len(header) + len(stream)} bytes", file=sys.stderr)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2], sys.argv[3])
