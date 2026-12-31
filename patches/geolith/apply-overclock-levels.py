#!/usr/bin/env python3
"""Turn Geolith's on/off 68000 overclock into selectable levels, 100% to 200%.

The "geolith_oc" option keeps "off" (100%) and "on" (200%), which behave as
upstream does, and also accepts a percentage such as "150".
"""
from pathlib import Path
import sys

ROOT = Path("third_party/geolith")
MARKER = "geo_set_oc_percent"

EDITS = {
    "src/geo.h": [(
        "void geo_set_div68k(int);\n",
        "void geo_set_div68k(int);\n"
        "void geo_set_oc_percent(unsigned);\n",
    )],
    "libretro/libretro.c": [(
        """        if (!strcmp(var.value, "on"))
            geo_set_div68k(0);
        else
            geo_set_div68k(1);
""",
        """        // "on" is the upstream 200%; a number is a percentage of 12MHz
        geo_set_oc_percent(!strcmp(var.value, "on") ?
            200 : (unsigned)atoi(var.value));
""",
    )],
    "src/geo.c": [
        (
            """// Remove the 68K Clock Divider
unsigned oc = 0;
unsigned irq2_fragmask = 0x01;
""",
            """// 68K clock as a percentage of the real 12MHz, and the division remainder
static unsigned oc_percent = 100;
static unsigned oc_rem = 0;
""",
        ),
        (
            """// Set the 68K Clock Divider on or off
void geo_set_div68k(int d) {
    oc = !d;
    irq2_fragmask = oc ? 0x03 : 0x01;
""",
            """// Set the 68K clock speed, from 100% to 200%
void geo_set_oc_percent(unsigned percent) {
    oc_percent = percent < 100 ? 100 : percent > 200 ? 200 : percent;
    oc_rem = 0;
}

// Set the 68K Clock Divider on or off
void geo_set_div68k(int d) {
    geo_set_oc_percent(d ? 100 : 200);
""",
        ),
        (
            """void geo_exec(void) {
    while (mcycs < MCYC_PER_FRAME) {
        icycs = geo_m68k_run(1);
        mcycs += (icycs * DIV_M68K) >> oc;
""",
            """void geo_exec(void) {
    // The remainder starts over each frame, so save states need not keep it
    oc_rem = 0;

    while (mcycs < MCYC_PER_FRAME) {
        icycs = geo_m68k_run(1);

        // How long that took, in cycles of the real 12MHz clock
        unsigned rcycs = icycs;
        if (oc_percent != 100) {
            unsigned scaled = icycs * 100 + oc_rem;
            rcycs = scaled / oc_percent;
            oc_rem = scaled % oc_percent;
        }
        mcycs += rcycs * DIV_M68K;
""",
        ),
        (
            "            geo_rtc_sync(icycs >> oc);\n",
            "            geo_rtc_sync(rcycs);\n",
        ),
        (
            """        ngsys.irq2_dec = (icycs >> 1) >> oc; // Measured in pixel clocks
        ngsys.irq2_frags += icycs & irq2_fragmask;
        if (ngsys.irq2_frags >= (2U << oc)) {
            ngsys.irq2_frags -= (2U << oc);
            ++ngsys.irq2_dec;
        }
""",
            """        unsigned pixels = ngsys.irq2_frags + rcycs;
        ngsys.irq2_dec = pixels >> 1; // Measured in pixel clocks
        ngsys.irq2_frags = pixels & 1;
""",
        ),
        (
            "        geo_lspc_run(icycs >> oc);\n",
            "        geo_lspc_run(rcycs);\n",
        ),
        (
            "            geo_cd_tick((icycs * DIV_M68K) >> oc);\n",
            "            geo_cd_tick(rcycs * DIV_M68K);\n",
        ),
    ],
}


def main() -> int:
    sources = {}
    for name in EDITS:
        path = ROOT / name
        if not path.is_file():
            print(f"Missing {path}", file=sys.stderr)
            return 2
        sources[name] = path.read_text(encoding="utf-8")

    if all(MARKER in source for source in sources.values()):
        print("Overclock levels already applied.")
        return 0

    for name, edits in EDITS.items():
        for old, new in edits:
            if sources[name].count(old) != 1:
                print(f"Expected exactly one match in {name}:\n{old}",
                      file=sys.stderr)
                return 3
            sources[name] = sources[name].replace(old, new)

    # Write only once every edit matched, so a mismatch changes nothing.
    for name, source in sources.items():
        (ROOT / name).write_text(source, encoding="utf-8")
    print("Applied overclock levels.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
