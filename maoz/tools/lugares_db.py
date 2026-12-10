#!/usr/bin/env python3
"""Arma assets/maoz/lugares.db (SQLite + FTS4) con los lugares de Overture Maps (places) de la zona del mapa incluido.

Uso: python3 lugares_bajar.py places.jsonl   (baja los lugares de Guayas/Manabí desde el bucket público de Overture)
     python3 lugares_db.py places.jsonl ../src/main/assets/maoz/lugares.db [--osm pois.jsonl] [--ovt carpeta] [--calles segs.jsonl]
     (3.6: --osm puntos del mapa incluido [mapa_pois.py], --ovt barrios/paradas/edificios de Overture [extras_bajar.py],
      --calles calles de Overture para buscar esquinas «José Mascote y Huancavilca» [calles_bajar.py]; ver lugares_extra.py)

Datos: © Overture Maps Foundation (overturemaps.org), licencia CDLA Permissive 2.0, con datos de Meta, Microsoft y otros.
"""
import json, math, re, sqlite3, sys, unicodedata, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lugares_extra
from guayaquil_region import contains

def norm(s):
    s = unicodedata.normalize("NFD", (s or "").lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()

# categoría de Overture → (texto que se muestra, grupo, palabras extra para buscar)
# grupos: 1 salud, 2 farmacia, 3 gasolinera, 4 comida, 5 compras, 6 banco, 7 hotel, 8 educación, 9 iglesia,
#         10 carro, 11 parqueo, 12 gobierno, 13 diversión, 14 naturaleza, 0 otros
CAT = {
 "hospital": ("Hospital", 1, "hospital clinica"), "health_care": ("Salud", 1, "medico consultorio doctor salud"),
 "dental_clinic": ("Dentista", 1, "dentista odontologo odontologia clinica dental"),
 "diagnostics_imaging_or_lab_service": ("Laboratorio e imágenes", 1, "laboratorio rayos x ecografia imagen examenes"),
 "outpatient_care_facility": ("Centro médico", 1, "centro medico clinica consultorio"),
 "specialized_health_care": ("Especialista", 1, "medico especialista consultorio"),
 "behavioral_or_mental_health_clinic": ("Salud mental", 1, "psicologo psiquiatra"),
 "surgery": ("Cirugía", 1, "cirujano cirugia clinica"), "vision_or_eye_care_clinic": ("Oftalmólogo", 1, "oftalmologo ojos optica"),
 "reproductive_perinatal_and_womens_care": ("Ginecología", 1, "ginecologo ginecologia obstetra fertilidad"),
 "physical_medicine_and_rehabilitation": ("Rehabilitación", 1, "fisioterapia terapia fisica rehabilitacion"),
 "complementary_and_alternative_medicine": ("Medicina alternativa", 1, "medicina natural"),
 "medical_service": ("Servicio médico", 1, "medico consultorio"), "pediatric_clinic": ("Pediatra", 1, "pediatra pediatria ninos"),
 "primary_care_or_general_clinic": ("Medicina general", 1, "medico general clinica"),
 "specialized_medical_facility": ("Centro médico", 1, "centro medico"), "emergency_or_urgent_care_facility": ("Emergencias", 1, "emergencia urgencias"),
 "emergency_department": ("Emergencias", 1, "emergencia urgencias"), "senior_living_facility": ("Geriátrico", 1, "asilo geriatrico"),
 "pharmacy_and_drug_store": ("Farmacia", 2, "farmacia botica medicinas"),
 "gas_station": ("Gasolinera", 3, "gasolinera bomba combustible gasolina"),
 "restaurant": ("Restaurante", 4, "restaurante comida"), "casual_eatery": ("Comida", 4, "comida restaurante"),
 "fast_food_restaurant": ("Comida rápida", 4, "comida rapida"), "cafe": ("Cafetería", 4, "cafe cafeteria"),
 "coffee_shop": ("Cafetería", 4, "cafe cafeteria"), "bar": ("Bar", 4, "bar"), "food_service": ("Comida", 4, "comida"),
 "food_and_drink": ("Comida", 4, "comida"), "food_truck_stand": ("Comida", 4, "comida"), "smoothie_juice_bar": ("Jugos", 4, "jugos batidos"),
 "lounge": ("Bar", 4, "bar"), "brewery": ("Cervecería", 4, "cerveza"),
 "food_and_beverage_store": ("Supermercado", 5, "supermercado tienda viveres"), "convenience_store": ("Tienda", 5, "tienda minimarket"),
 "shopping_mall": ("Centro comercial", 5, "centro comercial mall"), "shopping": ("Tienda", 5, "tienda"),
 "fashion_and_apparel_store": ("Ropa", 5, "ropa tienda"), "electronics_store": ("Electrónica", 5, "electronica celulares"),
 "hardware_home_and_garden_store": ("Ferretería y hogar", 5, "ferreteria hogar"), "department_store": ("Almacén", 5, "almacen"),
 "superstore": ("Hipermercado", 5, "supermercado hipermercado"), "warehouse_club_store": ("Almacén", 5, "almacen"),
 "personal_care_and_beauty_store": ("Belleza", 5, "belleza cosmeticos"), "flowers_and_gifts_store": ("Flores y regalos", 5, "floristeria regalos"),
 "books_music_and_video_store": ("Librería", 5, "libreria"), "office_supply_store": ("Papelería", 5, "papeleria"),
 "sporting_goods_store": ("Deportes", 5, "deportes"), "market": ("Mercado", 5, "mercado"), "farmers_market": ("Mercado", 5, "mercado"),
 "discount_store": ("Tienda", 5, "tienda"), "animal_and_pet_store": ("Mascotas", 5, "mascotas"),
 "bank_or_credit_union": ("Banco", 6, "banco cooperativa"), "atm": ("Cajero", 6, "cajero automatico"), "financial_service": ("Finanzas", 6, "finanzas"),
 "hotel": ("Hotel", 7, "hotel hospedaje"), "lodging": ("Hospedaje", 7, "hospedaje hostal"), "private_lodging": ("Hospedaje", 7, "hospedaje"),
 "resort": ("Resort", 7, "hotel"), "bed_and_breakfast": ("Hostal", 7, "hostal"), "inn": ("Hostal", 7, "hostal"),
 "place_of_learning": ("Educación", 8, "escuela colegio"), "education": ("Educación", 8, "escuela colegio"),
 "college_university": ("Universidad", 8, "universidad"), "elementary_school": ("Escuela", 8, "escuela"), "high_school": ("Colegio", 8, "colegio"),
 "middle_school": ("Colegio", 8, "colegio"), "preschool": ("Guardería", 8, "guarderia"), "specialty_school": ("Academia", 8, "academia curso"),
 "christian_place_of_worship": ("Iglesia", 9, "iglesia"), "religious_organization": ("Iglesia", 9, "iglesia"), "place_of_worship": ("Iglesia", 9, "iglesia"),
 "automotive_service": ("Taller", 10, "taller mecanica lubricadora"), "vehicle_parts_store": ("Repuestos", 10, "repuestos"),
 "auto_dealer": ("Concesionario", 10, "concesionario autos"), "vehicle_dealer": ("Concesionario", 10, "concesionario"),
 "vehicle_service": ("Taller", 10, "taller"), "parking": ("Parqueadero", 11, "parqueadero parqueo estacionamiento"),
 "government_office": ("Oficina pública", 12, "gobierno oficina"), "community_and_government": ("Oficina pública", 12, "gobierno"),
 "police_station": ("Policía", 12, "policia upc"), "fire_station": ("Bomberos", 12, "bomberos"), "courthouse": ("Juzgado", 12, "juzgado"),
 "embassy": ("Embajada", 12, "embajada consulado"), "airport": ("Aeropuerto", 12, "aeropuerto"), "train_station": ("Estación", 12, "estacion"),
 "public_transit_facility_or_service": ("Transporte", 12, "terminal transporte"),
 "gym": ("Gimnasio", 13, "gimnasio gym"), "park": ("Parque", 14, "parque"), "beach": ("Playa", 14, "playa"), "museum": ("Museo", 13, "museo"),
 "movie_theater": ("Cine", 13, "cine"), "stadium_arena": ("Estadio", 13, "estadio"), "dance_club": ("Discoteca", 13, "discoteca"),
 "historic_site": ("Lugar histórico", 13, "historico"), "river": ("Río", 14, "rio"), "lake": ("Lago", 14, "lago"), "mountain": ("Cerro", 14, "cerro"),
 "personal_or_beauty_service": ("Belleza", 0, "peluqueria salon belleza"), "real_estate_service": ("Inmobiliaria", 0, "inmobiliaria"),
 "attorney_or_law_firm": ("Abogado", 0, "abogado"), "legal_service": ("Abogado", 0, "abogado"), "laundry_service": ("Lavandería", 0, "lavanderia"),
 "animal_or_pet_service": ("Veterinaria", 0, "veterinaria mascotas"), "corporate_or_business_office": ("Oficina", 0, "oficina empresa"),
 "professional_service": ("Servicios", 0, ""), "technical_service": ("Servicio técnico", 0, "servicio tecnico"),
 "travel_service": ("Agencia de viajes", 0, "viajes"), "wellness_service": ("Bienestar", 0, "spa masajes"),
}
SKIP_STATUS = {"permanently_closed"}


# ---- edificios y torres médicas que salen de las direcciones (p. ej. «Omni Hospital Torre 1», «Torre Médica Xima») ----
def normmap(s):
    out=[];idx=[];prev_sp=True
    for i,ch in enumerate(s or ""):
        d="".join(c for c in unicodedata.normalize("NFD",ch.lower()) if unicodedata.category(c)!="Mn")
        for c in d:
            if c.isascii() and c.isalnum(): out.append(c);idx.append(i);prev_sp=False
            elif not prev_sp: out.append(" ");idx.append(i);prev_sp=True
    while out and out[-1]==" ": out.pop();idx.pop()
    return "".join(out),idx
KEY=r"(?:torre medica|torre|edificio|edif|centro medico|medical center|centro comercial|cc|c c|mall|omni ?hospital|hospital|clinica|policentro|plaza)"
STOP=set("piso pisos local locales consultorio consultorios cons cons. oficina oficinas of ofic suite planta pb pa av avenida calle entre y frente junto diagonal km mz manzana villa interior seccion sector junto al a la lado atras cerca dentro parqueadero parqueo ingreso nivel bloque mezzanine segundo primer tercer cuarto quinto sexto norte sur este oeste guayaquil ecuador samborondon? e de del".split())
STOP_START=set("piso local consultorio cons oficina of ofic suite planta pb av avenida calle entre frente junto diagonal km mz villa interior nivel bloque mezzanine guayaquil ecuador".split())
GEN=set("torre medica medico edificio edif centro comercial cc c hospital clinica mall plaza policentro de del la el los las 1 2 3 4 5 i ii iii a b".split())
ROMAN={"i":"1","ii":"2","iii":"3","iv":"4"}
def phrases(a):
    n,idx=normmap(a)
    m=re.search(r"\b"+KEY+r"\b",n)
    if not m: return None
    words=n[m.start():].split()
    starts=[];pos=m.start()
    # walk words keeping original spans
    out=[];spans=[]
    p=m.start()
    for w in words:
        if out and w in STOP_START: break
        if len(out)>=7: break
        out.append(w); spans.append((p,p+len(w))); p+=len(w)+1
    # keep digit/roman/letter only right after torre/medica
    keep=[]
    for i,w in enumerate(out):
        if (w.isdigit() or w in ROMAN or len(w)==1) and not (i>0 and out[i-1] in ("torre","medica","bloque")):
            if w.isdigit() and i>0 and keep and keep[-1][0] not in GEN: pass  # e.g. san francisco 300
            else: break
        if w in ("y","e") : break
        keep.append((w,spans[i]))
    while keep and keep[-1][0] in ("de","del","la","el","los","las","torre","medica","y"): keep.pop()
    if len(keep)<2: return None
    ws=[w for w,_ in keep]
    if all(w in GEN for w in ws): return None
    canon=" ".join(ROMAN.get(w,w) if i>0 and ws[i-1] in("torre","medica") else w for i,w in enumerate(ws))
    canon=canon.replace("omnihospital","omni hospital").replace("edif ","edificio ").replace("c c ","centro comercial ")
    if canon.startswith("cc "): canon="centro comercial "+canon[3:]
    canon=re.sub(r"\b(\d+(?:to|vo|ro|do|mo|no)|piso\d*|consultorios?|nueva|al lado.*|en sambo.*)$","",canon).strip()
    canon=canon.replace("torre media","torre medica").replace("torre medica dos","torre medica 2").replace("torre dos","torre 2").replace("torre uno","torre 1").replace("vitalitis","vitalis")
    if len(canon.split())<2 or all(w in GEN for w in canon.split()): return None
    s0,e0=keep[0][1][0],keep[-1][1][1]
    disp=a[idx[s0]:idx[e0-1]+1]
    disp=re.sub(r"\s+"," ",disp).strip(" ,.-")
    return canon,disp

def dist_m(a, b):
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))

def edificios(rows, names):
    groups = {}
    for r in rows:
        ph = phrases(r.get("a"))
        if ph:
            k = frozenset(ph[0].split()) - {"medica", "edificio", "de", "del", "la", "el"}
            groups.setdefault(k, []).append((r["la"], r["lo"], ph[1], ph[0]))
    out = []
    for k, pts in groups.items():
        left, clusters = pts[:], []
        while len(left) >= 3:
            best = max((([q for q in left if dist_m(p, q) < 250]) for p in left), key=len)
            if len(best) < 3: break
            la = sorted(q[0] for q in best)[len(best) // 2]; lo = sorted(q[1] for q in best)[len(best) // 2]
            clusters.append((len(best), la, lo, best))
            left = [q for q in left if q not in best]
        if not clusters: continue
        main = clusters[0]
        near = [c for c in clusters[1:] if dist_m(main[1:3], c[1:3]) < 3000]
        if any(c[0] >= main[0] * 0.5 for c in near): continue          # es un barrio, no un edificio (p. ej. «Plaza Dañín»)
        for c in [main] + [c for c in clusters[1:] if c not in near]:
            n, la, lo, best = c
            disp = max(set(q[2] for q in best), key=lambda d: (sum(1 for q in best if q[2] == d), d[:1].isupper()))
            if disp == disp.lower() or disp == disp.upper(): disp = disp.title()
            disp = re.sub(r"\s*[,.-]\s*$", "", disp)
            if any(dist_m((la, lo), o) < 200 for o in names.get(norm(disp), ())): continue
            if any(dist_m((la, lo), o) < 300 for o in names.get(norm(disp).replace(" ", ""), ())): continue   # «Omni Hospital» = «Omnihospital»
            cw = " ".join(sorted(k))
            if re.search(r"torre|medic|hospital|clinica|vitalis|policentro", cw): lab, grp = "Edificio médico", 1
            elif re.search(r"centro comercial|mall|plaza|shopping", " ".join(q[3] for q in best)): lab, grp = "Centro comercial", 5
            else: lab, grp = "Edificio", 0
            out.append({"n": disp, "la": la, "lo": lo, "cf": 0.9, "_lab": lab, "_grp": grp,
                        "_sub": "%s · %d consultorios y negocios adentro" % (lab, n) if grp == 1 else "%s · %d negocios adentro" % (lab, n),
                        "_extra": "edificio torre " + " ".join(q[3] for q in best[:1]), "_c": "building"})
    return out

def pretty(c):
    if not c: return None
    if c in CAT: return CAT[c][0]
    return c.replace("_", " ").capitalize()

def main(src, dst, osm=None, ovt=None, calles=None):
    rows = [r for l in open(src, encoding="utf-8") if contains((r := json.loads(l))["la"], r["lo"])]
    # repetidos: mismo nombre a menos de 40 m → se queda el de más confianza
    rows.sort(key=lambda r: -(r.get("cf") or 0))
    kept, seen = [], {}
    for r in rows:
        if r.get("s") in SKIP_STATUS or not r.get("n"): continue
        k = norm(r["n"])
        if not k: continue
        dup = False
        for o in seen.get(k, ()):
            dy = (o["la"] - r["la"]) * 111320; dx = (o["lo"] - r["lo"]) * 111320 * math.cos(math.radians(r["la"]))
            if dx * dx + dy * dy < 40 * 40: dup = True; break
        if dup: continue
        seen.setdefault(k, []).append(r); kept.append(r)
    names = {}
    for r in kept:
        names.setdefault(norm(r["n"]), []).append((r["la"], r["lo"]))
        names.setdefault(norm(r["n"]).replace(" ", ""), []).append((r["la"], r["lo"]))
    ed = edificios(rows, names)
    kept += ed
    extras = []
    if osm: extras += lugares_extra.osm_rows(osm, CAT)
    if ovt: extras += lugares_extra.ovt_rows(ovt)
    extras = [r for r in extras if contains(r["la"], r["lo"])]
    extras = lugares_extra.dedupe(extras, kept)
    kept += extras
    if os.path.exists(dst): os.remove(dst)
    db = sqlite3.connect(dst)
    db.execute("PRAGMA page_size=4096")
    db.execute("CREATE TABLE p(id INTEGER PRIMARY KEY, n TEXT, s TEXT, la REAL, lo REAL, cf REAL, g INTEGER, c TEXT)")
    db.execute("CREATE VIRTUAL TABLE f USING fts4(nm, ad, ct, content="", tokenize=simple)")
    kept.sort(key=lambda r: (round(r["la"], 2), r["lo"]))   # cerca en el archivo lo que está cerca en el mapa
    for i, r in enumerate(kept, 1):
        c = r.get("c")
        lab, grp, extra = CAT.get(c, (pretty(c), 0, ""))
        if "_lab" in r: lab, grp, extra, c = r["_lab"], r["_grp"], r.get("_extra", ""), r.get("_c", "building")
        addr = (r.get("a") or "").strip()
        loc = (r.get("l") or "").strip()
        parts = [p for p in (lab, addr, loc if loc and loc.lower() not in addr.lower() else None) if p]
        sub = r.get("_sub") or " · ".join(parts)[:140]
        nm = norm(r["n"])
        words = nm.split()
        if len(words) > 1: nm += " " + "".join(words)            # «omni hospital» también como «omnihospital»
        hier = " ".join(norm(h) for h in (r.get("h") or []) if h)
        db.execute("INSERT INTO p VALUES(?,?,?,?,?,?,?,?)", (i, r["n"].strip()[:90], sub, r["la"], r["lo"], round(r.get("cf") or 0, 2), grp, c or ""))
        db.execute("INSERT INTO f(docid, nm, ad, ct) VALUES(?,?,?,?)", (i, nm, norm(addr + " " + loc), norm((lab or "") + " " + extra + " " + (c or "").replace("_", " ") + " " + hier)))
    db.execute("CREATE INDEX pla ON p(la)")
    db.execute("INSERT INTO f(f) VALUES('optimize')")
    nst = nx = 0
    if calles:
        # 3.6: esquinas. cl = calles (k = palabras que la identifican), fc = buscador de calles, x = cruces
        st, inter = lugares_extra.streets(calles)
        inter = [x for x in inter if contains(x[2], x[3])]
        used = {edge for x in inter for edge in x[:2]}
        st = [r for r in st if r[0] in used]
        db.execute("CREATE TABLE cl(id INTEGER PRIMARY KEY, n TEXT, k TEXT)")
        db.execute("CREATE VIRTUAL TABLE fc USING fts4(k, content="", tokenize=simple)")
        db.executemany("INSERT INTO cl VALUES(?,?,?)", st)
        db.executemany("INSERT INTO fc(docid, k) VALUES(?,?)", [(i, k) for i, _, k in st])
        db.execute("CREATE TABLE x(a INTEGER, b INTEGER, la REAL, lo REAL)")
        db.executemany("INSERT INTO x VALUES(?,?,?,?)", inter)
        db.execute("CREATE INDEX xa ON x(a)")
        db.execute("CREATE INDEX xb ON x(b)")
        db.execute("INSERT INTO fc(fc) VALUES('optimize')")
        nst, nx = len(st), len(inter)
    db.execute("CREATE INDEX pc ON p(c, la)")
    db.execute("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)")
    db.executemany("INSERT INTO meta VALUES(?,?)", [
        ("source", "Overture Maps Foundation 2026-11-18.0 (places, divisions, base, buildings, transportation; CDLA Permissive 2.0 / ODbL)"
                   + (" + OpenStreetMap contributors (ODbL), puntos del mapa incluido" if osm else "")),
        ("rows", str(len(kept))), ("streets", str(nst)), ("intersections", str(nx))])
    db.commit()
    db.execute("VACUUM")
    db.close()
    print("edificios sacados de las direcciones:", len(ed), "· lugares extra (OSM y Overture):", len(extras))
    print("calles:", nst, "· esquinas:", nx)
    print("lugares:", len(rows), "->", len(kept), "sin repetidos;", os.path.getsize(dst) // 1024, "KB")

if __name__ == "__main__":
    a = sys.argv[1:]
    opt = {k: a[a.index("--" + k) + 1] for k in ("osm", "ovt", "calles") if "--" + k in a}
    main(a[0], a[1], **opt)
