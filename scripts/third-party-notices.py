#!/usr/bin/env python3
"""Regenerate THIRD-PARTY-NOTICES.md for the components FT8YL ships in its APK.

Rust crates come from `cargo metadata` of the Digibrig library (normal dependencies
only), with copyright lines read from each crate's own licence files. The Java,
native and asset lists below are maintained by hand: update them when a
dependency changes, then rerun this script and commit the result.
"""

import json
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "THIRD-PARTY-NOTICES.md"
OWN_CRATES = {"digibrig-android", "ft8yl-digibrig-transport"}

NATIVE = [
    ("Hamlib", "LGPL-2.1-or-later", "Copyright Hamlib contributors",
     "https://github.com/Hamlib/Hamlib — dynamically linked; source revision, patches and "
     "COPYING.LIB ship under third-party/hamlib"),
    ("ft8_lib (in libft8tw.so)", "MIT", "Copyright (c) 2018 Kārlis Goba",
     "https://github.com/kgoba/ft8_lib — vendored source; licence ships as third-party/ft8_lib/LICENSE"),
    ("KISS FFT (in libft8tw.so)", "BSD-3-Clause", "Copyright (c) 2003-2010 Mark Borgerding",
     "https://github.com/mborgerding/kissfft"),
    ("LLVM libc++ (libc++_shared.so)", "Apache-2.0 WITH LLVM-exception",
     "Copyright LLVM project contributors", "https://llvm.org — from the Android NDK"),
]
JAVA = [
    ("AndroidX libraries", "Apache-2.0", "Copyright The Android Open Source Project",
     "https://developer.android.com/jetpack/androidx"),
    ("Material Components for Android", "Apache-2.0", "Copyright Google LLC",
     "https://github.com/material-components/material-components-android"),
    ("listenablefuture", "Apache-2.0", "Copyright The Guava Authors",
     "https://github.com/google/guava"),
    ("Error Prone annotations", "Apache-2.0", "Copyright Google LLC", "https://github.com/google/error-prone"),
    ("JSpecify", "Apache-2.0", "Copyright The JSpecify Authors", "https://jspecify.dev"),
    ("Kotlin standard library, kotlinx.coroutines, kotlinx.serialization", "Apache-2.0",
     "Copyright JetBrains s.r.o. and Kotlin contributors", "https://github.com/JetBrains/kotlin"),
    ("JetBrains annotations", "Apache-2.0", "Copyright JetBrains s.r.o.", "https://github.com/JetBrains/java-annotations"),
    ("Apache Commons Net, Apache Commons IO", "Apache-2.0", "Copyright The Apache Software Foundation",
     "https://commons.apache.org"),
    ("MPAndroidChart", "Apache-2.0", "Copyright 2020 Philipp Jahoda", "https://github.com/PhilJay/MPAndroidChart"),
    ("TapTargetView", "Apache-2.0", "Copyright 2016 Keepsafe Software Inc.", "https://github.com/KeepSafe/TapTargetView"),
    ("NanoHTTPD (vendored source)", "BSD-3-Clause", "Copyright (c) 2012-2013 by Paul S. Hawke, "
     "2001,2005-2013 by Jarno Elonen, 2010 by Konstantinos Togias", "https://github.com/NanoHttpd/nanohttpd"),
]
ASSETS = [
    ("Lucide icons", "ISC", "Copyright (c) Lucide Contributors", "https://lucide.dev"),
    ("cty.dat country data", "Free to distribute", "Jim Reisert AD1C", "https://www.country-files.com"),
    ("Natural Earth land and borders (grid tracker map)", "Public domain",
     "Natural Earth",
     "https://www.naturalearthdata.com"),
    ("P.1239 decile factors (p1239.bin)", "ITU-R implementation terms",
     "ITU-R Study Group 3",
     "[P.533 reference data and terms](https://github.com/ITU-R-Study-Group-3/ITU-R-HF/tree/82017594a1c6cacfaa7e86954c4ae7b3a5825a3d), packed by tools/map/p1239.c"),
    ("CCIR foF2 / M(3000)F2 maps, via PyIRI and IRI (MUF overlay)", "MIT (PyIRI); IRI licence",
     "victoriyaforsythe (PyIRI); International Reference Ionosphere",
     "https://github.com/victoriyaforsythe/PyIRI, https://irimodel.org; see assets/third-party/ccir/LICENSE"),
    ("NOAA SWPC solar cycle, Kp, D-RAP, OVATION and GloTEC (grid tracker)", "US Government work",
     "NOAA Space Weather Prediction Center",
     "https://www.swpc.noaa.gov"),
    ("Propotrack F2 corrections and Sporadic E model", "MIT",
     "Copyright (c) 2026 Kristaps Karlsons", "https://propo.yl3ask.radio"),
    ("Effective solar flux and regional F2 and Es estimates via Propotrack", "CC BY-NC-SA 4.0 with GIRO sharing conditions",
     "Contributing ionosonde observatories and Lowell GIRO Data Center via KC2G",
     "[KC2G](https://prop.kc2g.com/) · [GIRO terms](https://giro.uml.edu/didbase/RulesOfTheRoad.html) · [Reinisch and Galkin, 2011](https://doi.org/10.5047/eps.2011.03.001)"),
    ("PSK Reporter spots (live, grid tracker map)", "Free to use under the feed's terms",
     "PSK Reporter by Philip Gladstone; MQTT feed by Tom Fanning M0LTE",
     "https://pskreporter.info, https://www.mqtt.pskreporter.info — credited on the map"),
]


def crates():
    meta = json.loads(subprocess.check_output(
        ["cargo", "metadata", "--format-version", "1", "--offline",
         "--manifest-path", str(ROOT / "digibrig-android/Cargo.toml")]))
    nodes = {n["id"]: n for n in meta["resolve"]["nodes"]}
    seen, stack = set(), [meta["resolve"]["root"]]
    while stack:
        node = stack.pop()
        if node in seen:
            continue
        seen.add(node)
        for dep in nodes[node]["deps"]:
            if any(kind["kind"] is None for kind in dep["dep_kinds"]):
                stack.append(dep["pkg"])
    rows = []
    for pkg in meta["packages"]:
        if pkg["id"] not in seen or pkg["name"] in OWN_CRATES:
            continue
        rows.append((pkg["name"], pkg["version"], pkg.get("license") or "see repository",
                     copyright_of(Path(pkg["manifest_path"]).parent), pkg.get("repository") or ""))
    return sorted(rows)


def copyright_of(directory):
    lines = []
    for path in sorted(directory.glob("*")):
        if not re.match(r"(LICEN[CS]E|COPYING|COPYRIGHT|NOTICE)", path.name, re.I) or not path.is_file():
            continue
        for line in path.read_text(errors="replace").splitlines():
            line = line.strip()
            if re.match(r"(Copyright\s*(\(c\)|©|\d)|\(c\)\s*\d|©\s*\d)", line, re.I) \
                    and "[yyyy]" not in line and "{" not in line and len(line) < 160 and line not in lines:
                lines.append(line)
    return "; ".join(lines[:3]) or "Copyright the crate authors"


def license_text(crate, name):
    """Full licence text, read from a crate in the local Cargo registry."""
    for registry in sorted(Path.home().glob(".cargo/registry/src/*")):
        for directory in sorted(registry.glob(crate + "-[0-9]*"), reverse=True):
            if (directory / name).is_file():
                return (directory / name).read_text().strip()
    raise SystemExit(f"{name} of {crate} not found; run cargo fetch for digibrig-android")


def table(rows):
    out = ["| Component | Licence | Copyright | Source |", "|---|---|---|---|"]
    out += [f"| {a} | {b} | {c} | {d} |" for a, b, c, d in rows]
    return "\n".join(out)


def main():
    rust = crates()
    text = f"""# Third-party notices

FT8YL is MIT licensed (see LICENSE). It includes the components below. Their
licences permit redistribution on the condition that their copyright notices and
licence terms are reproduced. The licence texts follow the lists.

This file is generated by `scripts/third-party-notices.py` and ships in the app
(Settings → About).

## Native libraries

{table(NATIVE)}

## Java and Kotlin libraries

{table(JAVA)}

## Rust crates (Digibrig library)

Where a crate offers a choice of licences, FT8YL uses it under the first permissive
licence listed.

| Crate | Version | Licence | Copyright | Source |
|---|---|---|---|---|
""" + "\n".join(f"| {n} | {v} | {l} | {c} | {r} |" for n, v, l, c, r in rust) + f"""

## Data and assets

{table(ASSETS)}

## Licence texts

### MIT

Permission is hereby granted, free of charge, to any person obtaining a copy of this
software and associated documentation files (the "Software"), to deal in the Software
without restriction, including without limitation the rights to use, copy, modify,
merge, publish, distribute, sublicense, and/or sell copies of the Software, and to
permit persons to whom the Software is furnished to do so, subject to the following
conditions:

The above copyright notice and this permission notice shall be included in all copies
or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A
PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE
OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

### ISC

Permission to use, copy, modify, and/or distribute this software for any purpose with
or without fee is hereby granted, provided that the above copyright notice and this
permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD TO
THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO
EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL
DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER
IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN
CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.

### BSD-3-Clause

Redistribution and use in source and binary forms, with or without modification, are
permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this list of
   conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice, this list
   of conditions and the following disclaimer in the documentation and/or other
   materials provided with the distribution.
3. Neither the name of the copyright holder nor the names of its contributors may be
   used to endorse or promote products derived from this software without specific
   prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL
THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT,
STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF
THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

### GNU LGPL 2.1 (Hamlib)

Shipped in the app as third-party/hamlib/COPYING.LIB, with Hamlib's source revision
and FT8YL's patches.

### Apache-2.0

The LLVM exception additionally permits shipping compiled libc++ without attribution
requirements beyond this licence.

```
{license_text("anyhow", "LICENSE-APACHE")}
```

### MPL-2.0 (serialport)

FT8YL uses the serialport crate unmodified; its source is available from crates.io.

```
{license_text("serialport", "LICENSE.txt")}
```

### Unicode-3.0

```
{license_text("unicode-ident", "LICENSE-UNICODE")}
```
"""
    OUT.write_text(text)
    print(f"wrote {OUT.relative_to(ROOT)}: {len(rust)} crates")


if __name__ == "__main__":
    main()
