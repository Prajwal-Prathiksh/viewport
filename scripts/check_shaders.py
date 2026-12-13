"""Compile-checks the launcher's GLSL ES shaders with glslangValidator, so a shader that fails to compile fails CI
instead of failing on the TV when the Now playing scene opens.

Each .vert and .frag in launcher/app/src/main/assets/shaders/ is prepared exactly as the launcher's Shaders.load does:
`#include "name"` lines are replaced by that file. Keep this in step with Shaders.java.

Usage: python3 scripts/check_shaders.py   (needs glslangValidator: apt install glslang-tools, pacman -S glslang)
"""

import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SHADERS = ROOT / "launcher/app/src/main/assets/shaders"
STAGES = {".vert": "vert", ".frag": "frag"}


def prepare(path: pathlib.Path) -> str:
    """The source as the driver gets it: includes expanded."""
    lines = path.read_text().split("\n")
    out = []
    for line in lines:
        m = re.fullmatch(r'#include "([^"]+)"', line.strip())
        out.append((SHADERS / m.group(1)).read_text() if m else line)
    return "\n".join(out)


def main() -> int:
    failed = 0
    files = sorted(p for p in SHADERS.iterdir() if p.suffix in STAGES)
    for path in files:
        result = subprocess.run(
            ["glslangValidator", "--stdin", "-S", STAGES[path.suffix]],
            input=prepare(path),
            capture_output=True,
            text=True,
        )
        if result.returncode != 0:
            failed += 1
            print(f"FAIL {path.name}\n{result.stdout}{result.stderr}")
        else:
            print(f"ok   {path.name}")
    print(f"{len(files) - failed}/{len(files)} shaders compile")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
