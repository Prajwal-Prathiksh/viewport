"""Compile-checks the launcher's GLSL ES shaders with glslangValidator, so a shader that fails to compile fails CI
instead of failing on the TV when the Now playing scene opens.

Each .vert and .frag in launcher/app/src/main/assets/shaders/ is prepared exactly as the launcher's Shaders.load does:
`#include "name"` lines are replaced by that file, and the #defines go in after the #version line, with the values
read from NowPlayingRenderer.java so they are never written down twice. Keep this in step with Shaders.java.

Usage: python3 scripts/check_shaders.py   (needs glslangValidator: apt install glslang-tools, pacman -S glslang)
"""

import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SHADERS = ROOT / "launcher/app/src/main/assets/shaders"
RENDERER = ROOT / "launcher/app/src/main/java/com/viewport/tv/NowPlayingRenderer.java"
STAGES = {".vert": "vert", ".frag": "frag"}


def defines() -> str:
    """The #defines Shaders.load receives, from the constants NowPlayingRenderer passes it."""
    src = RENDERER.read_text()
    out = ""
    for name in ("PTS", "HIST"):
        m = re.search(rf"\b{name} = (\d+)\b", src)
        if not m:
            sys.exit(f"check_shaders: {name} not found in {RENDERER.name}")
        out += f"#define {name} {m.group(1)}\n"
    return out


def prepare(path: pathlib.Path, defs: str) -> str:
    """The source as the driver gets it: includes expanded, defines after #version."""
    lines = path.read_text().split("\n")
    out = []
    for i, line in enumerate(lines):
        t = line.strip()
        m = re.fullmatch(r'#include "([^"]+)"', t)
        out.append((SHADERS / m.group(1)).read_text() if m else line)
        if i == 0 and t.startswith("#version"):
            out.append(defs.rstrip("\n"))
    return "\n".join(out)


def main() -> int:
    defs = defines()
    failed = 0
    files = sorted(p for p in SHADERS.iterdir() if p.suffix in STAGES)
    for path in files:
        result = subprocess.run(
            ["glslangValidator", "--stdin", "-S", STAGES[path.suffix]],
            input=prepare(path, defs), capture_output=True, text=True,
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
