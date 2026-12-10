#!/usr/bin/env python3
"""Baja de Overture Maps los elementos con nombre de un tema (barrios, paradas, ciudadelas, edificios…) en Guayaquil.
Uso: python3 extras_bajar.py theme=divisions/type=division division.jsonl   (necesita pyarrow y shapely)"""
import os, sys, json, pyarrow.fs as pfs, pyarrow.parquet as pq, pyarrow.compute as pc
from shapely import wkb
from guayaquil_region import W, E, S, N
s3 = pfs.S3FileSystem(anonymous=True, region="us-west-2", proxy_options=os.environ.get("HTTPS_PROXY"))
rel = "overturemaps-us-west-2/release/2026-11-18.0/"
theme = sys.argv[1]; out = open(sys.argv[2], "w", encoding="utf-8"); total = 0
base = rel + theme + "/"
files = sorted(f.path for f in s3.get_file_info(pfs.FileSelector(base)) if f.path.endswith(".parquet"))
print(len(files), "files", flush=True)
for fi, path in enumerate(files):
    pf = pq.ParquetFile(path, filesystem=s3); md = pf.metadata
    names = [md.schema.column(i).path for i in range(md.num_columns)]
    ix = {n: names.index(n) for n in ("bbox.xmin", "bbox.xmax", "bbox.ymin", "bbox.ymax")}
    rgs = []
    for r in range(md.num_row_groups):
        rg = md.row_group(r); st = {k: rg.column(i).statistics for k, i in ix.items()}
        if any(s is None or not s.has_min_max for s in st.values()): rgs.append(r); continue
        if st["bbox.xmax"].max < W or st["bbox.xmin"].min > E or st["bbox.ymax"].max < S or st["bbox.ymin"].min > N: continue
        rgs.append(r)
    if not rgs: continue
    top = [f.name for f in pf.schema_arrow]
    cols = [c for c in ("id", "names", "subtype", "class", "geometry", "bbox", "country", "street", "number", "unit",
                        "postcode", "address_levels", "height", "level") if c in top]
    t = pf.read_row_groups(rgs, columns=cols)
    bb = t.column("bbox")
    m = pc.and_(pc.and_(pc.greater_equal(pc.struct_field(bb, "xmax"), W), pc.less_equal(pc.struct_field(bb, "xmin"), E)),
                pc.and_(pc.greater_equal(pc.struct_field(bb, "ymax"), S), pc.less_equal(pc.struct_field(bb, "ymin"), N)))
    t = t.filter(m)
    for row in t.to_pylist():
        nm = row.get("names") or {}
        if "names" in row and not (nm.get("primary") or row.get("street")): continue
        g = wkb.loads(row["geometry"])
        try: c = g.representative_point() if g.geom_type in ("Polygon", "MultiPolygon") else g.interpolate(0.5, normalized=True) if g.geom_type in ("LineString", "MultiLineString") else g.centroid
        except Exception: c = g.centroid
        o = {"id": row["id"], "n": nm.get("primary"), "alt": [r["value"] for r in (nm.get("rules") or []) if r.get("value")],
             "st": row.get("subtype"), "c": row.get("class"), "la": round(c.y, 6), "lo": round(c.x, 6), "gt": g.geom_type}
        if g.geom_type != "Point":
            b = g.bounds; o["sz"] = round(max(b[2] - b[0], b[3] - b[1]) * 111000)
        for k in ("street", "number", "unit", "postcode", "country", "address_levels"):
            if row.get(k): o[k] = row[k]
        out.write(json.dumps(o, ensure_ascii=False, default=str) + "\n"); total += 1
    print(fi, "rgs", len(rgs), "kept", t.num_rows, "total", total, flush=True)
out.close(); print("DONE", total, flush=True)
