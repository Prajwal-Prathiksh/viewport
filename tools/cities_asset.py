#!/usr/bin/env python3
"""Builds launcher/app/src/main/assets/cities.tsv.gz, the launcher settings' offline city search.

Usage: python3 tools/cities_asset.py cities15000.txt [limit]

cities15000.txt comes from GeoNames (https://download.geonames.org/export/dump/cities15000.zip, CC BY 4.0).
Run on a computer, never on the TV: the launcher has no network. One line per city, largest first:
name, US state code (empty elsewhere), country code, latitude, longitude (two decimals, about 1 km).
The first `limit` cities (default 23500) keep the file under about 300 KB.
"""
import gzip
import os
import sys


def main():
    src = sys.argv[1]
    limit = int(sys.argv[2]) if len(sys.argv) > 2 else 23500
    rows = []
    with open(src, encoding='utf-8') as f:
        for line in f:
            p = line.rstrip('\n').split('\t')
            name = (p[2] or p[1]).replace('\t', ' ')
            cc, a1 = p[8], p[10]
            rows.append((-int(p[14] or 0), name, a1 if cc == 'US' else '', cc, float(p[4]), float(p[5])))
    rows.sort(key=lambda r: r[0])
    text = ''.join('%s\t%s\t%s\t%.2f\t%.2f\n' % r[1:] for r in rows[:limit])
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'launcher', 'app', 'src', 'main',
                       'assets', 'cities.tsv.gz')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with gzip.GzipFile(out, 'wb', compresslevel=9, mtime=0) as g:
        g.write(text.encode('utf-8'))
    print('%d cities, %d bytes' % (min(limit, len(rows)), os.path.getsize(out)))


if __name__ == '__main__':
    main()
