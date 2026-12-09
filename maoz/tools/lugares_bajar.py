#!/usr/bin/env python3
"""Baja de Overture Maps (bucket público, sin cuenta) los lugares dentro del recuadro del mapa incluido (Guayas, Santa Elena,
Manabí) a un archivo JSON por línea. Solo lee los grupos de filas que caen en el recuadro (~unos minutos).

Uso: pip install pyarrow ; python3 lugares_bajar.py places.jsonl [versión de Overture, p. ej. 2026-11-18.0]
Luego: python3 lugares_db.py places.jsonl ../src/main/assets/maoz/lugares.db (y subir Lugares.VERSION).
Datos: © Overture Maps Foundation, licencia CDLA Permissive 2.0.
"""
import os, sys, json, pyarrow.fs as pfs, pyarrow.parquet as pq, pyarrow.compute as pc
W, E, S, N = -81.1, -79.2, -3.05, 0.45      # el mismo recuadro que assets/maoz/gye-manabi.map
REL = sys.argv[2] if len(sys.argv) > 2 else "2026-11-18.0"
opts = {}
px = os.environ.get("HTTPS_PROXY") or os.environ.get("https_proxy")
if px: opts["proxy_options"] = px if "://" in px else "http://" + px
s3 = pfs.S3FileSystem(anonymous=True, region="us-west-2", **opts)
base = "overturemaps-us-west-2/release/" + REL + "/theme=places/type=place/"
files = sorted(f.path for f in s3.get_file_info(pfs.FileSelector(base)) if f.path.endswith(".parquet"))
out = open(sys.argv[1], "w", encoding="utf-8")
total = 0
for fi, path in enumerate(files):
    pf = pq.ParquetFile(path, filesystem=s3)
    md = pf.metadata
    names = [md.schema.column(i).path for i in range(md.num_columns)]
    ix = {n: names.index(n) for n in ("bbox.xmin", "bbox.xmax", "bbox.ymin", "bbox.ymax")}
    rgs = []
    for r in range(md.num_row_groups):
        rg = md.row_group(r)
        st = {k: rg.column(i).statistics for k, i in ix.items()}
        if any(s is None or not s.has_min_max for s in st.values()): rgs.append(r); continue
        if st["bbox.xmax"].max < W or st["bbox.xmin"].min > E or st["bbox.ymax"].max < S or st["bbox.ymin"].min > N: continue
        rgs.append(r)
    print(fi, path.rsplit("/", 1)[1][:12], "row groups", len(rgs), "/", md.num_row_groups, flush=True)
    if not rgs: continue
    t = pf.read_row_groups(rgs, columns=["id", "names", "basic_category", "taxonomy", "confidence", "addresses", "operating_status", "bbox", "phones"])
    bb = t.column("bbox")
    x = pc.struct_field(bb, "xmin"); y = pc.struct_field(bb, "ymin")
    m = pc.and_(pc.and_(pc.greater_equal(x, W), pc.less_equal(x, E)), pc.and_(pc.greater_equal(y, S), pc.less_equal(y, N)))
    t = t.filter(m)
    for row in t.to_pylist():
        nm = (row["names"] or {}).get("primary")
        if not nm: continue
        ad = (row["addresses"] or [None])[0] or {}
        tx = row["taxonomy"] or {}
        o = {"n": nm, "c": row["basic_category"] or tx.get("primary"), "h": (tx.get("hierarchy") or [])[:3],
             "la": round(row["bbox"]["ymin"], 6), "lo": round(row["bbox"]["xmin"], 6), "cf": round(row["confidence"] or 0, 3),
             "a": ad.get("freeform"), "l": ad.get("locality"), "s": row["operating_status"],
             "p": (row["phones"] or [None])[0]}
        out.write(json.dumps(o, ensure_ascii=False) + "\n")
        total += 1
    print("   ->", t.num_rows, "total", total, flush=True)
out.close()
print("DONE", total)
