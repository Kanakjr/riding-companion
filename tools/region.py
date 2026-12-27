"""Reads the box of a Mapsforge map file and prints the line to add to `regions` in phone/.../Maps.kt.
usage: python3 tools/region.py FILE.map "Name" FOLDER     FOLDER is the part between /v5/ and the file, e.g. europe"""
import os, struct, sys

if len(sys.argv) != 4: sys.exit(__doc__)
path, name, folder = sys.argv[1:]
with open(path, 'rb') as f: head = f.read(60)
assert head[:20] == b'mapsforge binary OSM', 'not a Mapsforge map'
south, west, north, east = (v / 1e6 for v in struct.unpack_from('>4i', head, 44))
print('Region("%s", "%s", "", %d, %.2f, %.2f, %.2f, %.2f, "%s"),' % (os.path.basename(path), name, os.path.getsize(path) / 1e6 + .5, south, west, north, east, folder.strip('/')))
