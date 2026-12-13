#!/usr/bin/env python3
"""Builds the theme the TV gets, in build/theme/, from theme/ and the owner's optional private/theme/.

Every subfolder of a theme's gallery/ is a collection, and any folder name works: adding one needs no code change.
A collection holds pictures (AVIF, JPEG, PNG or WebP) and an optional captions.json:

    {"label": "Landscape masters",
     "images": {"hokusai-great-wave.avif": {"title": "The Great Wave off Kanagawa — Hokusai", "line": "c. 1831"}}}

A picture without a caption gets a title from its file name. "lum" and "hi" may be given; otherwise they are measured.

How the two themes merge:
- config.json: the private file's top-level keys replace the public ones (the city, input labels).
- gallery/: collections from both, by folder name; within a folder, a private file wins over a public file of
  the same name.
- wallpapers/: a private wallpapers/ with any picture replaces the public set, with its own captions.txt.

The launcher reads one flat folder, so each picture becomes gallery/<folder>--<name>.avif. gallery.json tags
every picture with its "folder" and lists the collections under "folders", so the launcher can offer them as
choices without knowing their names in advance.

Pictures are cropped to cover 1920x1080 with even sides, because the TV's AVIF decoder fails on odd widths and
heights. A ready AVIF is copied as it is, keeping its timestamp so `adb push --sync` skips it next time.
"lum" is the mean L* (0-100) of a 64x36 thumbnail and "hi" its 90th percentile, for the night filter (gallery_tone).
Both are cached in build/theme-cache.json by path, size and timestamp.

Usage: scripts/build_theme.py [--private DIR] [--out DIR]    (needs ImageMagick 7, `magick`, with AVIF)
"""

import argparse
import json
import os
import re
import shutil
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IMAGE = re.compile(r"\.(avif|jpe?g|png|webp)$", re.I)
W, H = 1920, 1080


def safe(name):
    """A name the TV-side tools accept: [A-Za-z0-9_.-], no '..'."""
    s = re.sub(r"[^A-Za-z0-9_.-]+", "-", name).strip("-.")
    return re.sub(r"\.{2,}", ".", s) or "x"


def read_json(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        return default


def magick(*args, capture=False):
    return subprocess.run(["magick", *args], check=True, capture_output=capture).stdout


def collections(themes):
    """{folder: {"label", "captions", "files": {name: source path}}}, later themes winning per file."""
    out = {}
    for theme in themes:
        g = os.path.join(theme, "gallery")
        if not os.path.isdir(g):
            continue
        for folder in sorted(os.listdir(g)):
            d = os.path.join(g, folder)
            if not os.path.isdir(d):
                continue
            c = out.setdefault(folder, {"label": None, "captions": {}, "files": {}})
            caps = read_json(os.path.join(d, "captions.json"), {})
            c["label"] = caps.get("label") or c["label"]
            c["captions"].update(caps.get("images", {}))
            for f in sorted(os.listdir(d)):
                if IMAGE.search(f):
                    c["files"][f] = os.path.join(d, f)
    return out


def build_picture(src, dst, cache):
    """Writes dst from src when src changed; returns (cache key, [lum, hi])."""
    st = os.stat(src)
    key = f"{src}:{st.st_size}:{int(st.st_mtime)}"
    hit = cache.get(key)
    if hit is None or not os.path.exists(dst):
        size = (
            magick("identify", "-format", "%w %h\n", src, capture=True).split()[:2]
            if src.lower().endswith(".avif")
            else None
        )
        if size and int(size[0]) % 2 == 0 and int(size[1]) % 2 == 0:
            shutil.copy2(src, dst)
        else:
            magick(
                src,
                "-resize",
                f"{W}x{H}^>",
                "-crop",
                "%[fx:floor(w/2)*2]x%[fx:floor(h/2)*2]+0+0",
                "+repage",
                "-quality",
                "62",
                dst,
            )
            os.utime(dst, (st.st_mtime, st.st_mtime))
        v = sorted(
            magick(
                dst,
                "-resize",
                "64x36!",
                "-colorspace",
                "Lab",
                "-channel",
                "R",
                "-separate",
                "-depth",
                "8",
                "gray:-",
                capture=True,
            )
        )
        hit = [round(sum(v) / len(v) / 2.55), round(v[int(len(v) * 0.9)] / 2.55)]
    return key, hit


def title_from(name):
    text = " ".join(os.path.splitext(name)[0].replace("_", " ").replace("-", " ").split())
    return text[:1].upper() + text[1:]


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--private", default=os.path.join(ROOT, "private", "theme"))
    ap.add_argument("--out", default=os.path.join(ROOT, "build", "theme"))
    args = ap.parse_args()
    public = os.path.join(ROOT, "theme")
    themes = [public] + ([args.private] if os.path.isdir(args.private) else [])
    out_gallery = os.path.join(args.out, "gallery")
    os.makedirs(out_gallery, exist_ok=True)

    config = read_json(os.path.join(public, "config.json"), {})
    if len(themes) > 1:
        config.update(read_json(os.path.join(args.private, "config.json"), {}))
    with open(os.path.join(args.out, "config.json"), "w", encoding="utf-8") as f:
        json.dump(config, f, indent=2, ensure_ascii=False)
        f.write("\n")

    # Atlas's places hold coordinates, so they only ever come from the private theme.
    places, out_places = os.path.join(args.private, "places.json"), os.path.join(args.out, "places.json")
    if len(themes) > 1 and os.path.isfile(places):
        shutil.copyfile(places, out_places)
    elif os.path.exists(out_places):
        os.remove(out_places)

    cache_path = os.path.join(os.path.dirname(args.out), "theme-cache.json")
    cache, used = read_json(cache_path, {}), {}
    images, folders, written = {}, [], set()
    for folder, c in sorted(collections(themes).items(), key=lambda kv: kv[0].lower()):
        if not c["files"]:
            continue
        folders.append({"id": folder, "label": c["label"] or title_from(folder), "count": len(c["files"])})
        for name, src in c["files"].items():
            flat = f"{safe(folder)}--{safe(os.path.splitext(name)[0])}.avif"
            key, (lum, hi) = build_picture(src, os.path.join(out_gallery, flat), cache)
            used[key] = [lum, hi]
            cap = c["captions"].get(name, {})
            images[flat] = {
                "title": cap.get("title") or title_from(name),
                "line": cap.get("line", ""),
                "meta": "",
                "lum": cap.get("lum", lum),
                "hi": cap.get("hi", hi),
                "folder": folder,
            }
            written.add(flat)
    for f in os.listdir(out_gallery):
        if f not in written and f != "gallery.json":
            os.remove(os.path.join(out_gallery, f))
    with open(os.path.join(out_gallery, "gallery.json"), "w", encoding="utf-8") as f:
        json.dump({"version": 1, "folders": folders, "images": images}, f, indent=1, ensure_ascii=False)
        f.write("\n")
    with open(cache_path, "w", encoding="utf-8") as f:
        json.dump(used, f)

    # Wallpapers: the last theme that has any replaces the set.
    src_wall = next(
        (
            os.path.join(t, "wallpapers")
            for t in reversed(themes)
            if os.path.isdir(os.path.join(t, "wallpapers"))
            and any(IMAGE.search(n) for n in os.listdir(os.path.join(t, "wallpapers")))
        ),
        None,
    )
    out_wall = os.path.join(args.out, "wallpapers")
    if os.path.isdir(out_wall):
        shutil.rmtree(out_wall)
    if src_wall:
        os.makedirs(out_wall)
        for n in sorted(os.listdir(src_wall)):
            if IMAGE.search(n) or n == "captions.txt":
                shutil.copy2(os.path.join(src_wall, n), os.path.join(out_wall, n))

    walls = len(os.listdir(out_wall)) - os.path.exists(os.path.join(out_wall, "captions.txt")) if src_wall else 0
    print(
        f"build/theme: {len(images)} gallery pictures in {len(folders)} folders "
        f"({', '.join(f['id'] for f in folders)}), {walls} wallpapers, "
        f"{'with' if len(themes) > 1 else 'without'} private/theme"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
