#!/usr/bin/env python3
"""Saca los puntos con nombre (farmacias, tiendas, paradas…) de un mapa de mapsforge (.map) a JSONL.

Uso: python3 mapa_pois.py ../src/main/assets/maoz/gye-manabi.map pois.jsonl
Los puntos del mapa son de OpenStreetMap (© colaboradores de OpenStreetMap, ODbL); Overture places no los trae.
"""
import json, math, struct, sys
from guayaquil_region import contains

class Buf:
    def __init__(s, d, p=0): s.d, s.p = d, p
    def u8(s): v = s.d[s.p]; s.p += 1; return v
    def i16(s): v = struct.unpack_from(">h", s.d, s.p)[0]; s.p += 2; return v
    def i32(s): v = struct.unpack_from(">i", s.d, s.p)[0]; s.p += 4; return v
    def i64(s): v = struct.unpack_from(">q", s.d, s.p)[0]; s.p += 8; return v
    def uvar(s):
        v = sh = 0
        while s.d[s.p] & 0x80: v |= (s.d[s.p] & 0x7f) << sh; sh += 7; s.p += 1
        v |= s.d[s.p] << sh; s.p += 1; return v
    def svar(s):
        v = sh = 0
        while s.d[s.p] & 0x80: v |= (s.d[s.p] & 0x7f) << sh; sh += 7; s.p += 1
        b = s.d[s.p]; s.p += 1
        v |= (b & 0x3f) << sh
        return -v if b & 0x40 else v
    def str(s, n=None):
        n = s.uvar() if n is None else n
        v = s.d[s.p:s.p + n].decode("utf-8", "replace"); s.p += n; return v

def tags(b):
    out = []
    for _ in range(b.i16() & 0xffff):
        t = b.str(); k, _, v = t.partition("="); out.append((k, v))
    return out

def var_value(b, v):
    if len(v) != 2 or v[0] != "%": return v
    c = v[1]
    if c == "b": return str(b.u8())
    if c == "h": return str(b.i16())
    if c == "i": return str(b.i32())
    if c == "f": return str(round(struct.unpack(">f", struct.pack(">i", b.i32()))[0]))
    if c == "s": return b.str()
    return v

def tile_lat(y, z):
    n = math.pi - 2 * math.pi * y / (1 << z)
    return math.degrees(math.atan(math.sinh(n)))

def tx(lon, z): return int((lon + 180) / 360 * (1 << z))
def ty(lat, z):
    r = math.radians(lat)
    return int((1 - math.log(math.tan(r) + 1 / math.cos(r)) / math.pi) / 2 * (1 << z))

def main(src, dst):
    d = open(src, "rb").read()
    assert d[:20] == b"mapsforge binary OSM"
    b = Buf(d, 24)
    ver = b.i32(); b.i64(); b.i64()
    minLat, minLon, maxLat, maxLon = (b.i32() / 1e6 for _ in range(4))
    b.i16(); b.str(); fl = b.u8(); debug = bool(fl & 0x80)
    if fl & 0x40: b.i32(); b.i32()
    if fl & 0x20: b.u8()
    for bit in (0x10, 0x08, 0x04):
        if fl & bit: b.str()
    poi = tags(b); tags(b)
    subs = []
    for _ in range(b.u8()):
        base, zmin, zmax = b.u8(), b.u8(), b.u8(); start, size = b.i64(), b.i64()
        subs.append((base, zmin, zmax, start, size))
    base, zmin, zmax, start, size = max(subs, key=lambda s: s[2])
    left, right, top, bottom = tx(minLon, base), tx(maxLon, base), ty(maxLat, base), ty(minLat, base)
    w, h = right - left + 1, bottom - top + 1
    ist = start + (16 if debug else 0)
    def entry(i): return int.from_bytes(d[ist + i * 5: ist + i * 5 + 5], "big") & 0x7fffffffff
    out = open(dst, "w", encoding="utf-8"); n = 0; seen = set()
    for i in range(w * h):
        off = entry(i); nxt = entry(i + 1) if i + 1 < w * h else size
        if nxt <= off: continue
        row, col = divmod(i, w)
        tLat = tile_lat(top + row, base); tLon = (left + col) / (1 << base) * 360 - 180
        bb = Buf(d[start + off:start + nxt])
        try:
            if debug: bb.str(32)
            cp = 0
            for _ in range(zmax - zmin + 1): cp += bb.uvar(); bb.uvar()
            bb.uvar()
            for _ in range(cp):
                if debug: bb.str(32)
                la = tLat + bb.svar() / 1e6; lo = tLon + bb.svar() / 1e6
                sp = bb.u8(); ids = [bb.uvar() for _ in range(sp & 0x0f)]
                tg = {}
                for t in ids:
                    k, v = poi[t]; tg[k] = var_value(bb, v)
                f = bb.u8()
                name = bb.str() if f & 0x80 else None
                hn = bb.str() if f & 0x40 else None
                if f & 0x20: bb.svar()
                if name:
                    name = name.split("\r")[0].strip()
                    if not name or not contains(la, lo): continue
                    key = (name, round(la, 5), round(lo, 5))
                    if key in seen: continue
                    seen.add(key)
                    out.write(json.dumps({"n": name, "la": round(la, 6), "lo": round(lo, 6), "t": tg, "hn": hn}, ensure_ascii=False) + "\n"); n += 1
        except (IndexError, struct.error):
            pass
    out.close(); print("puntos con nombre:", n)

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
