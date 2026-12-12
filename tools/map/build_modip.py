#!/usr/bin/env python3
"""Precompute the modified dip latitude (modip) grid for the MUF overlay.

Usage: build_modip.py <decimal year> <out.bin>     (needs PyIRI: pip install PyIRI)

modip = atan(I / sqrt(cos lat)) from the IGRF inclination I, as IRI uses it to place the
CCIR maps. The field drifts about 0.1 degree a year, so rebuilding every few years keeps
it current. Output, big-endian (read by Modip): "MDIP", version u8 = 1, epoch float32,
lat rows u16 from -90 step 2, lon columns u16 from -180 step 4, then float32 degrees,
row by row.
"""
import os
import struct
import sys

import numpy as np
import PyIRI.igrf_library as igrf
import PyIRI.main_library as ml


def main(year, target):
    lats = np.arange(-90, 90.001, 2.0)
    lons = np.arange(-180, 180.001, 4.0)
    lon_grid, lat_grid = np.meshgrid(lons, lats)
    coeffs = os.path.join(os.path.dirname(ml.__file__), "coefficients")
    inc = igrf.inclination(coeffs, float(year), lon_grid.ravel(), lat_grid.ravel())
    modip = np.ravel(igrf.inc2modip(inc, lat_grid.ravel()))
    with open(target, "wb") as out:
        out.write(b"MDIP" + struct.pack(">BfHH", 1, float(year), len(lats), len(lons)))
        out.write(struct.pack(f">{modip.size}f", *modip.astype(float)))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
