#!/usr/bin/env python3
"""Baja las calles (transportation/segment, subtype road) de Overture Maps en Guayaquil a JSONL, para las esquinas.
Uso: AWS_CA_BUNDLE=… python3 calles_bajar.py segs.jsonl   (necesita pyarrow y shapely; datos: Overture Maps, ODbL)"""
import os, sys, json, pyarrow.fs as pfs, pyarrow.parquet as pq, pyarrow.compute as pc
from shapely import wkb
W, E, S, N = -80.12, -79.70, -2.40, -1.85     # Guayaquil, Durán, Samborondón, La Aurora
s3 = pfs.S3FileSystem(anonymous=True, region="us-west-2", proxy_options=os.environ.get("HTTPS_PROXY"))
base = "overturemaps-us-west-2/release/2026-11-18.0/theme=transportation/type=segment/"
files = sorted(f.path for f in s3.get_file_info(pfs.FileSelector(base)) if f.path.endswith(".parquet"))
out = open(sys.argv[1], "w", encoding="utf-8"); total = 0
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
    t = pf.read_row_groups(rgs, columns=["id", "names", "subtype", "class", "connectors", "geometry", "bbox"])
    bb = t.column("bbox")
    m = pc.and_(pc.and_(pc.greater_equal(pc.struct_field(bb, "xmax"), W), pc.less_equal(pc.struct_field(bb, "xmin"), E)),
                pc.and_(pc.greater_equal(pc.struct_field(bb, "ymax"), S), pc.less_equal(pc.struct_field(bb, "ymin"), N)))
    t = t.filter(m)
    for row in t.to_pylist():
        if row["subtype"] != "road": continue
        g = wkb.loads(row["geometry"])
        nm = row["names"] or {}
        alts = [r["value"] for r in (nm.get("rules") or []) if r.get("value")]
        o = {"id": row["id"], "n": nm.get("primary"), "alt": alts, "c": row["class"],
             "k": [[c["connector_id"], c["at"]] for c in (row["connectors"] or [])],
             "g": [[round(y, 6), round(x, 6)] for x, y in g.coords]}
        out.write(json.dumps(o, ensure_ascii=False) + "\n"); total += 1
    print(fi, "rgs", len(rgs), "kept", t.num_rows, "total", total, flush=True)
out.close(); print("DONE", total)
