#!/usr/bin/env python3
"""Pack the CCIR foF2 / M(3000)F2 numerical-map coefficients for the MUF overlay.

Usage: build_ccir.py <dir with ccir11.asc .. ccir22.asc> <out.bin>

The ccirMM.asc files (MM = month + 10) come from PyIRI (MIT) and IRI; each holds 2858
values: foF2 13 x 76 x 2 then M(3000)F2 9 x 49 x 2, in Fortran order, the last index
being solar activity 0 and 100. Output, big-endian (read by Ccir): "CCIR", version
u8 = 1, then for each month 1-12 the 2858 values as float32, in file order.
"""
import re
import struct
import sys

VALUES = 2858
NUMBER = re.compile(r"[-+]?\d*\.\d+(?:[eE][-+]?\d+)?")


def main(source, target):
    with open(target, "wb") as out:
        out.write(b"CCIR" + struct.pack(">B", 1))
        for month in range(1, 13):
            values = NUMBER.findall(open(f"{source}/ccir{month + 10}.asc", encoding="ascii").read())
            if len(values) != VALUES:
                sys.exit(f"ccir{month + 10}.asc: {len(values)} values, expected {VALUES}")
            out.write(struct.pack(f">{VALUES}f", *map(float, values)))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
