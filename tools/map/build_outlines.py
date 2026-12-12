#!/usr/bin/env python3
"""Build the azimuthal map's outline file from Natural Earth GeoJSON (public domain).

Usage: build_outlines.py <ne_50m_land.geojson> <ne_50m_admin_0_boundary_lines_land.geojson> <out.bin>

Format, big-endian (read by OutlineSource):
  "FT8M", version u8 = 1, layer count u8
  per layer: kind u8 (0 land polygons, 1 border lines), path count u32
    per path: point count u32, then per point lat, lon as int16 in hundredths of a degree
Consecutive points that round to the same value are merged.
"""
import json
import struct
import sys

LAND, BORDERS = 0, 1


def paths(geojson, kind):
    for feature in json.load(open(geojson, encoding="utf-8"))["features"]:
        geometry = feature["geometry"]
        kinds = {"Polygon": [geometry["coordinates"]],
                 "MultiPolygon": geometry["coordinates"],
                 "LineString": [[geometry["coordinates"]]],
                 "MultiLineString": [geometry["coordinates"]]}[geometry["type"]]
        for part in kinds:
            # Land keeps only outer rings: Natural Earth's land holes are inland seas we do not fill.
            for ring in (part[:1] if kind == LAND else part):
                yield ring


def quantize(path):
    out = []
    for lon, lat in path:
        point = (round(lat * 100), round(lon * 100))
        if not out or out[-1] != point:
            out.append(point)
    return out


def main(land, borders, target):
    layers = []
    for kind, source in ((LAND, land), (BORDERS, borders)):
        layer = [q for q in (quantize(p) for p in paths(source, kind)) if len(q) >= 2]
        layers.append((kind, layer))
    with open(target, "wb") as out:
        out.write(b"FT8M" + struct.pack(">BB", 1, len(layers)))
        for kind, layer in layers:
            out.write(struct.pack(">BI", kind, len(layer)))
            for path in layer:
                out.write(struct.pack(">I", len(path)))
                out.write(b"".join(struct.pack(">hh", lat, lon) for lat, lon in path))
    for kind, layer in layers:
        print(("land" if kind == LAND else "borders"), len(layer), "paths",
              sum(len(p) for p in layer), "points")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
