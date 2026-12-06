#!/usr/bin/env python3
"""Push a theme's gallery/ folder (gallery_mode images and gallery.json) to the launcher, incrementally.

Usage: TV_HOST=<tv ip> tools/theme_gallery.py <theme>/gallery        (called by tools/theme.sh)

Only files whose md5 differs from the copy on the TV are sent (b64push.py, then written through the launcher's
ThemeProvider like theme.sh's other files, with a cp fallback); images on the TV that are no longer in the folder
are deleted. Names must match [A-Za-z0-9_.-]+ with an image extension (jpg, jpeg, png, webp, avif) or be
gallery.json. Exit 0 done, 1 a transfer failed (files before it are on the TV), 2 nothing was sent.
"""
import hashlib
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PKG = "com.gathin.tvhome"
DIR = f"/sdcard/Android/data/{PKG}/files/gallery"
URI = f"content://{PKG}.theme/gallery"
TMP = "/data/local/tmp/cyt-gallery-"
NAME = re.compile(r"^[A-Za-z0-9_.-]+\.(jpg|jpeg|png|webp|avif)$", re.I)


def py():
    for p in ("venv/bin/python", "venv/Scripts/python.exe"):
        if os.path.exists(os.path.join(HERE, p)):
            return os.path.join(HERE, p)
    return sys.executable


def tv(cmd):
    r = subprocess.run([py(), "-I", os.path.join(HERE, "tv.py"), cmd], capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError(r.stderr.strip() or f"tv.py failed: {cmd[:80]}")
    return r.stdout


def md5(path):
    h = hashlib.md5()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    if len(sys.argv) != 2 or not os.path.isdir(sys.argv[1]):
        print(__doc__, file=sys.stderr)
        return 2
    folder = sys.argv[1]
    local = {}
    for n in sorted(os.listdir(folder)):
        p = os.path.join(folder, n)
        if not os.path.isfile(p):
            continue
        if NAME.match(n) or n == "gallery.json":
            if ".." in n:
                print(f"unsupported gallery filename: {n}. Nothing was sent.", file=sys.stderr)
                return 2
            local[n] = p
        elif not n.startswith("."):
            print(f"skipping {n}: not a gallery image or gallery.json", file=sys.stderr)
    try:
        # What the TV has: the shell's own md5sum where it can read Android/data, else read through the provider.
        listing = tv(f"for f in $(ls {DIR} 2>/dev/null); do m=$(md5sum {DIR}/$f 2>/dev/null | cut -d' ' -f1); "
                     f"[ -n \"$m\" ] || m=$(content read --uri {URI}/$f 2>/dev/null | md5sum | cut -d' ' -f1); "
                     f"echo \"$f $m\"; done")
    except RuntimeError as e:
        print(f"{e}. Nothing was sent.", file=sys.stderr)
        return 2
    remote = dict(line.split()[:2] for line in listing.splitlines() if len(line.split()) >= 2)
    sent = kept = 0
    for n, p in local.items():
        if remote.get(n) == md5(p):
            kept += 1
            continue
        stage = TMP + n
        r = subprocess.run([py(), "-I", os.path.join(HERE, "b64push.py"), p, stage])
        if r.returncode != 0:
            print(f"The gallery stopped at {n}.", file=sys.stderr)
            return 1
        out = tv(f"rm -f {DIR}/{n} 2>/dev/null; w=; {{ o=$(content write --uri {URI}/{n} < {stage} 2>&1) && "
                 f"case \"$o\" in *'Unsupported operation'*|*'Error while accessing provider'*) false ;; esac && w=1; }} "
                 f"|| {{ mkdir -p {DIR} 2>/dev/null; cp {stage} {DIR}/{n} 2>/dev/null && w=1; }}; "
                 f"s=$(wc -c < {stage}); rm -f {stage}; "
                 f"[ -n \"$w\" ] && [ \"$(content read --uri {URI}/{n} 2>/dev/null | wc -c)\" = \"$s\" ] || echo NOT_WRITTEN")
        if "NOT_WRITTEN" in out:
            print(f"The TV took neither the provider write nor the copy of gallery/{n}.", file=sys.stderr)
            return 1
        sent += 1
    gone = [n for n in remote if n not in local and (NAME.match(n) or n == "gallery.json")]
    for n in gone:
        tv(f"rm -f {DIR}/{n} 2>/dev/null; content delete --uri {URI}/{n} 2>/dev/null")
    print(f"gallery: {sent} sent, {kept} already on the TV, {len(gone)} removed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
