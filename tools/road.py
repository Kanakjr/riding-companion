"""Reads the watch's raw road recordings (watch/.../RoadSense.kt) and prints one line a second.
usage: python3 tools/road.py FILE.raw [--csv]     --csv prints every reading: phone-calendar ms,x,y,z"""
import struct, sys, time

def blocks(path):
    d = open(path, 'rb').read()
    magic, wall, el = struct.unpack_from('>iqq', d, 0)
    assert magic == 0x524F4144, 'not a road recording'
    i = 20
    while i + 18 <= len(d):
        a, b, n = struct.unpack_from('>qqh', d, i); i += 18
        if i + n * 6 > len(d): break                 # cut off by a flat battery
        v = struct.unpack_from('>%dh' % (n * 3), d, i); i += n * 6
        yield wall + (a - el) / 1e6, wall + (b - el) / 1e6, [(v[k] / 100, v[k + 1] / 100, v[k + 2] / 100) for k in range(0, n * 3, 3)]

if __name__ == '__main__':
    for a, b, v in blocks(sys.argv[1]):
        if '--csv' in sys.argv:
            for k, p in enumerate(v): print('%.1f,%.2f,%.2f,%.2f' % (a + (b - a) * k / max(1, len(v) - 1), *p))
        else:
            m = [(x * x + y * y + z * z) ** .5 for x, y, z in v]; mean = sum(m) / len(m)
            print(time.strftime('%H:%M:%S', time.localtime(a / 1000)), '%3d readings  shake %.2f  peak %.2f' % (len(v), (sum((q - mean) ** 2 for q in m) / len(m)) ** .5, max(abs(q - mean) for q in m)))
