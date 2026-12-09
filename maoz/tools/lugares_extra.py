#!/usr/bin/env python3
"""Más lugares y las esquinas de Guayaquil para lugares.db (MAOZ 3.6). Lo usa lugares_db.py.

Fuentes (todas abiertas; Google Maps y Waze no dejan copiar sus datos):
- Puntos del mapa incluido (OpenStreetMap, © colaboradores de OpenStreetMap, ODbL): farmacias, paradas, colegios…
  → mapa_pois.py gye-manabi.map pois.jsonl
- Overture Maps (CDLA Permissive 2.0 / ODbL): barrios y ciudadelas (divisions), paradas y terminales (base/infrastructure),
  ciudadelas, colegios y parques (base/land_use), islas y cerros (base/land), esteros y ríos (base/water), edificios
  con nombre (buildings) → extras_bajar.py <tema> <archivo>
- Calles de Overture (transportation/segment) para las esquinas → calles_bajar.py segs.jsonl
"""
import collections, json, math, os, re, unicodedata

def norm(s):
    s = unicodedata.normalize("NFD", (s or "").lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()

def dist_m(la1, lo1, la2, lo2):
    dy = (la2 - la1) * 111320; dx = (lo2 - lo1) * 111320 * math.cos(math.radians((la1 + la2) / 2))
    return math.hypot(dx, dy)

def jsonl(p):
    return [json.loads(l) for l in open(p, encoding="utf-8")] if p and os.path.exists(p) else []

# ───────────── puntos de OpenStreetMap (los del mapa incluido) ─────────────
# (clave, valor) → categoría de Overture (para que los botones «farmacias», «gasolineras»… también los encuentren)
# o (texto, grupo, palabras extra)
OSM = {
    ("amenity", "pharmacy"): "pharmacy_and_drug_store", ("amenity", "hospital"): "hospital",
    ("amenity", "clinic"): "outpatient_care_facility", ("amenity", "doctors"): "health_care",
    ("amenity", "dentist"): "dental_clinic", ("healthcare", "laboratory"): "diagnostics_imaging_or_lab_service",
    ("amenity", "fuel"): "gas_station", ("amenity", "restaurant"): "restaurant", ("amenity", "fast_food"): "fast_food_restaurant",
    ("amenity", "cafe"): "cafe", ("amenity", "bar"): "bar", ("amenity", "pub"): "bar", ("amenity", "ice_cream"): "food_service",
    ("amenity", "bank"): "bank_or_credit_union", ("amenity", "atm"): "atm", ("amenity", "bureau_de_change"): "financial_service",
    ("amenity", "school"): "elementary_school", ("amenity", "university"): "college_university", ("amenity", "college"): "college_university",
    ("amenity", "kindergarten"): "preschool", ("amenity", "place_of_worship"): "christian_place_of_worship",
    ("amenity", "police"): "police_station", ("amenity", "fire_station"): "fire_station", ("amenity", "courthouse"): "courthouse",
    ("amenity", "townhall"): ("Municipio", 12, "municipio alcaldia gobierno"), ("amenity", "post_office"): ("Correos", 12, "correos"),
    ("amenity", "bus_station"): ("Terminal de buses", 12, "terminal buses"), ("amenity", "parking"): "parking",
    ("amenity", "cinema"): "movie_theater", ("amenity", "theatre"): ("Teatro", 13, "teatro"), ("amenity", "marketplace"): "market",
    ("amenity", "car_wash"): ("Lavadora de autos", 10, "lavadora carros autos"), ("amenity", "veterinary"): "animal_or_pet_service",
    ("amenity", "library"): ("Biblioteca", 8, "biblioteca"), ("amenity", "community_centre"): ("Centro comunitario", 12, ""),
    ("amenity", "embassy"): "embassy", ("amenity", "ferry_terminal"): ("Muelle", 12, "muelle embarcadero"),
    ("shop", "supermarket"): "food_and_beverage_store", ("shop", "convenience"): "convenience_store", ("shop", "mall"): "shopping_mall",
    ("shop", "bakery"): ("Panadería", 4, "panaderia pan"), ("shop", "hairdresser"): "personal_or_beauty_service",
    ("shop", "beauty"): "personal_or_beauty_service", ("shop", "laundry"): "laundry_service", ("shop", "hardware"): "hardware_home_and_garden_store",
    ("shop", "car_repair"): "automotive_service", ("shop", "car_parts"): "vehicle_parts_store", ("shop", "car"): "auto_dealer",
    ("shop", "tyres"): ("Llantera", 10, "llantas vulcanizadora"), ("shop", "clothes"): "fashion_and_apparel_store",
    ("shop", "shoes"): ("Zapatería", 5, "zapatos"), ("shop", "electronics"): "electronics_store", ("shop", "mobile_phone"): "electronics_store",
    ("shop", "optician"): "vision_or_eye_care_clinic", ("shop", "department_store"): "department_store", ("shop", "butcher"): ("Carnicería", 5, "carniceria"),
    ("shop", "motorcycle"): ("Motos", 10, "motos"), ("shop", "bicycle"): ("Bicicletas", 5, "bicicletas"), ("shop", "books"): "books_music_and_video_store",
    ("shop", "stationery"): "office_supply_store", ("shop", "furniture"): ("Muebles", 5, "muebles"), ("shop", "florist"): "flowers_and_gifts_store",
    ("tourism", "hotel"): "hotel", ("tourism", "hostel"): "lodging", ("tourism", "motel"): ("Motel", 7, "motel"),
    ("tourism", "guest_house"): "lodging", ("tourism", "attraction"): "historic_site", ("tourism", "museum"): "museum",
    ("tourism", "viewpoint"): ("Mirador", 14, "mirador"), ("tourism", "camp_site"): ("Camping", 14, "camping"),
    ("tourism", "information"): ("Información", 0, "informacion"), ("historic", "memorial"): "historic_site",
    ("historic", "monument"): ("Monumento", 13, "monumento"), ("leisure", "park"): "park", ("leisure", "stadium"): "stadium_arena",
    ("leisure", "sports_centre"): "gym", ("leisure", "fitness_centre"): "gym", ("leisure", "playground"): ("Juegos infantiles", 14, "juegos"),
    ("highway", "bus_stop"): ("Parada de bus", 12, "parada bus metrovia"), ("railway", "station"): ("Estación", 12, "estacion"),
    ("aeroway", "aerodrome"): "airport", ("natural", "peak"): "mountain", ("barrier", "toll_booth"): ("Peaje", 12, "peaje"),
    ("office", "government"): "government_office", ("office", "company"): "corporate_or_business_office",
}
PLACE = {"suburb": ("Barrio", "barrio"), "neighbourhood": ("Barrio", "barrio"), "quarter": ("Barrio", "barrio"),
         "hamlet": ("Recinto", "localidad"), "village": ("Pueblo", "localidad"), "town": ("Ciudad", "localidad"),
         "city": ("Ciudad", "localidad"), "locality": ("Sector", "localidad"), "isolated_dwelling": ("Sector", "localidad")}
SKIP_OSM = {("amenity", "drinking_water"), ("amenity", "toilets"), ("amenity", "post_box"), ("amenity", "bench"),
            ("amenity", "waste_basket"), ("amenity", "fountain"), ("highway", "traffic_signals"), ("barrier", "gate")}

def row(n, la, lo, cf, c=None, lab=None, grp=0, extra="", addr=""):
    r = {"n": n.strip(), "la": la, "lo": lo, "cf": cf, "a": addr, "_src": "x"}
    if lab: r.update({"_lab": lab, "_grp": grp, "_extra": extra, "_c": c or "other"})
    else: r["c"] = c
    return r

def osm_rows(path, cat):
    out = []
    for p in jsonl(path):
        t = p.get("t") or {}
        n = (p.get("n") or "").strip()
        if not n or len(n) < 2: continue
        kv = [(k, v) for k, v in t.items() if k not in ("ele", "religion", "wheelchair", "denomination", "cuisine", "brand")]
        if any(x in SKIP_OSM for x in kv): continue
        if "place" in t:
            lab, c = PLACE.get(t["place"], ("Sector", "localidad"))
            out.append(row(n, p["la"], p["lo"], 0.7, c, lab, 0, "barrio sector ciudadela " + c)); continue
        m = None
        for x in kv:
            if x in OSM: m = OSM[x]; break
        if m is None:
            k, v = kv[0] if kv else ("", "")
            out.append(row(n, p["la"], p["lo"], 0.55, "osm_" + k, (v or k or "Lugar").replace("_", " ").capitalize(), 0, v.replace("_", " ")))
            continue
        addr = (p.get("hn") or "")
        if isinstance(m, tuple): out.append(row(n, p["la"], p["lo"], 0.7, "osm_" + kv[0][1], m[0], m[1], m[2], addr))
        elif m in cat: out.append(row(n, p["la"], p["lo"], 0.7, m, addr=addr))
    return out

# ───────────── Overture: barrios, ciudadelas, paradas, edificios… ─────────────
DIV = {"neighborhood": ("Barrio", "barrio"), "microhood": ("Barrio", "barrio"), "macrohood": ("Sector", "barrio"),
       "locality": ("Recinto", "localidad"), "county": ("Cantón", "localidad"), "localadmin": ("Parroquia", "localidad")}
INFRA = {"bus_stop": ("Parada de bus", 12, "parada bus metrovia"), "bus_station": ("Terminal de buses", 12, "terminal buses"),
         "ferry_terminal": ("Muelle", 12, "muelle embarcadero"), "railway_station": ("Estación", 12, "estacion"),
         "stop_position": ("Parada de bus", 12, "parada bus metrovia"), "platform": ("Parada de bus", 12, "parada metrovia"),
         "airport": ("Aeropuerto", 12, "aeropuerto"), "parking": ("Parqueadero", 11, "parqueadero parqueo estacionamiento"),
         "toll_booth": ("Peaje", 12, "peaje"), "information": ("Referencia", 0, "manzana mz"), "viewpoint": ("Mirador", 14, "mirador"),
         "artwork": ("Monumento", 13, "monumento escultura"), "atm": ("Cajero", 6, "cajero automatico"),
         "substation": ("Subestación eléctrica", 0, "subestacion"), "plant": ("Planta", 0, "planta"),
         "bridge": ("Puente", 0, "puente"), "fountain": ("Pileta", 13, "pileta")}
LANDUSE = {"residential": ("Ciudadela", 0, "ciudadela cooperativa urbanizacion barrio", "barrio"),
           "school": ("Escuela o colegio", 8, "escuela colegio unidad educativa", "school"),
           "university": ("Universidad", 8, "universidad", "college_university"), "college": ("Universidad", 8, "universidad instituto", "college_university"),
           "education": ("Educación", 8, "escuela colegio", "school"), "park": ("Parque", 14, "parque", "park"),
           "industrial": ("Industria", 0, "fabrica industria planta", "industrial"), "retail": ("Comercio", 5, "comercio plaza", "retail"),
           "commercial": ("Comercio", 5, "comercio", "commercial"), "pitch": ("Cancha", 13, "cancha", "pitch"),
           "hospital": ("Hospital", 1, "hospital clinica", "hospital"), "cemetery": ("Cementerio", 0, "cementerio camposanto", "cemetery"),
           "stadium": ("Estadio", 13, "estadio", "stadium_arena"), "military": ("Militar", 12, "militar", "military"),
           "religious": ("Iglesia", 9, "iglesia", "religious"), "water_park": ("Parque acuático", 13, "piscina parque acuatico", "water_park"),
           "recreation_ground": ("Recreación", 13, "recreacion", "recreation"), "track": ("Pista", 13, "pista", "track"),
           "works": ("Planta", 0, "planta fabrica", "industrial"), "plant_nursery": ("Vivero", 5, "vivero plantas", "nursery"),
           "quarry": ("Cantera", 0, "cantera", "quarry"), "golf_course": ("Golf", 13, "golf", "golf"), "marina": ("Marina", 13, "marina muelle", "marina"),
           "zoo": ("Zoológico", 13, "zoologico", "zoo"), "theme_park": ("Parque de diversiones", 13, "juegos", "theme_park")}
LAND = {"island": "Isla", "islet": "Isla", "wetland": "Humedal", "wood": "Bosque", "forest": "Bosque", "peak": "Cerro",
        "hill": "Cerro", "ridge": "Cerro", "cliff": "Acantilado"}
WATER = {"river": "Estero o río", "stream": "Estero", "canal": "Canal", "lake": "Laguna", "bay": "Bahía", "reservoir": "Represa",
         "ditch": "Canal", "drain": "Canal"}
BUILD = {"medical": ("Centro médico", 1, "centro medico clinica consultorio", "building"),
         "religious": ("Iglesia", 9, "iglesia", "christian_place_of_worship"), "education": ("Escuela o colegio", 8, "escuela colegio", "school"),
         "commercial": ("Comercio", 5, "comercio local", "commercial"), "civic": ("Edificio público", 12, "edificio publico", "civic"),
         "entertainment": ("Diversión", 13, "", "entertainment"), "industrial": ("Industria", 0, "fabrica", "industrial"),
         "transportation": ("Transporte", 12, "terminal", "transport"), "residential": ("Edificio", 0, "edificio", "residential")}
JUNK = re.compile(r"^(pc|psc|p)\s?\d+[a-z]?$|^\d+$", re.I)

# edificios sin clase que por el nombre son otra cosa («Primax Juan Tanca Marengo», «Farmacia Cruz Azul»…)
GUESS = [(re.compile(r"(?i)\b(primax|terpel|petroecuador|mobil|shell|puma energy|gasolinera|lutexsa|petrolrios)\b"), "gas_station"),
         (re.compile(r"(?i)\b(farmacia|fybeca|cruz azul|sana sana|medicity|pharmacy|pharmacys|farmacias)\b"), "pharmacy_and_drug_store"),
         (re.compile(r"(?i)\b(banco|cooperativa de ahorro|produbanco|pichincha|bolivariano)\b"), "bank_or_credit_union"),
         (re.compile(r"(?i)\b(hospital|clinica|clínica)\b"), "hospital"),
         (re.compile(r"(?i)\b(colegio|escuela|unidad educativa|universidad)\b"), "school"),
         (re.compile(r"(?i)\b(iglesia|parroquia|capilla|templo)\b"), "christian_place_of_worship")]
LABEL = {"gas_station": ("Gasolinera", 3, "gasolinera bomba combustible gasolina", "gas_station"),
         "pharmacy_and_drug_store": ("Farmacia", 2, "farmacia botica medicinas", "pharmacy_and_drug_store"),
         "bank_or_credit_union": ("Banco", 6, "banco cooperativa", "bank_or_credit_union"),
         "hospital": ("Hospital", 1, "hospital clinica", "hospital"),
         "school": ("Escuela o colegio", 8, "escuela colegio", "school"),
         "christian_place_of_worship": ("Iglesia", 9, "iglesia", "christian_place_of_worship")}

def guess(n):
    for rx, c in GUESS:
        if rx.search(n or ""): return LABEL[c]
    return None

def ovt_rows(d):
    out = []
    for r in jsonl(os.path.join(d, "division.jsonl")):
        lab, c = DIV.get(r.get("st"), ("Sector", "localidad"))
        if r.get("st") == "locality" and r.get("c") in ("town", "city"): lab = "Ciudad"
        if r.get("st") == "locality" and r.get("c") == "village": lab = "Pueblo"
        out.append(row(r["n"], r["la"], r["lo"], 0.65, c, lab, 0, "barrio sector ciudadela"))
    for r in jsonl(os.path.join(d, "infrastructure.jsonl")):
        m = INFRA.get(r.get("c"))
        if not m: continue
        if r.get("c") == "bridge" and not re.search(r"(?i)puente|paso|viaducto", r["n"]): continue   # un puente que se llama como la calle
        out.append(row(r["n"], r["la"], r["lo"], 0.6, "infra_" + r["c"], m[0], m[1], m[2]))
    for r in jsonl(os.path.join(d, "land_use.jsonl")):
        m = LANDUSE.get(r.get("c")) or LANDUSE.get(r.get("st"))
        if not m or (r.get("sz") or 0) > 6000: continue
        out.append(row(r["n"], r["la"], r["lo"], 0.6, m[3], m[0], m[1], m[2]))
    for r in jsonl(os.path.join(d, "land.jsonl")):
        lab = LAND.get(r.get("c"))
        if lab: out.append(row(r["n"], r["la"], r["lo"], 0.6, "nature", lab, 14, lab.lower()))
    for r in jsonl(os.path.join(d, "water.jsonl")):
        lab = WATER.get(r.get("c"))
        if lab and not JUNK.match(r["n"].strip()): out.append(row(r["n"], r["la"], r["lo"], 0.55, "water", lab, 14, "estero rio canal"))
    for r in jsonl(os.path.join(d, "building.jsonl")):
        m = BUILD.get(r.get("st")) or ("Edificio", 0, "edificio", "building_named")
        g = guess(r["n"])
        if g and r.get("st") not in ("medical", "religious", "education"): m = g
        if r.get("c") == "hospital": m = ("Hospital", 1, "hospital clinica", "hospital")
        elif r.get("c") in ("church", "chapel"): m = ("Iglesia", 9, "iglesia capilla", "christian_place_of_worship")
        elif r.get("c") == "hotel": m = ("Hotel", 7, "hotel", "hotel")
        elif r.get("c") in ("school", "university", "college"): m = ("Escuela o colegio", 8, "escuela colegio universidad", "school")
        out.append(row(r["n"], r["la"], r["lo"], 0.6, m[3], m[0], m[1], m[2]))
    return out

def dedupe(extras, places):
    """Quita los extras que ya están (mismo nombre a menos de 120 m de un lugar, o de otro extra a menos de 150 m)."""
    idx = collections.defaultdict(list)
    for p in places:
        k = norm(p.get("n"))
        if k: idx[k].append((p["la"], p["lo"]))
    out = []
    for r in sorted(extras, key=lambda r: -r["cf"]):
        k = norm(r["n"])
        if not k or len(k) < 2: continue
        rad = 400 if r.get("_c") in ("barrio", "localidad") else 120
        if any(dist_m(la, lo, r["la"], r["lo"]) < rad for la, lo in idx[k]): continue
        idx[k].append((r["la"], r["lo"]))
        out.append(r)
    return out

# ───────────── esquinas ─────────────
TYPE = {"calle", "avenida", "av", "avda", "ave", "via", "pasaje", "psje", "pje", "callejon", "peatonal", "boulevard",
        "bulevar", "blvd", "diagonal", "transversal", "carrera"}
STOPS = {"de", "del", "la", "las", "el", "los", "y", "e"}
ABBR = {"dr": "doctor", "dra": "doctora", "gral": "general", "pdte": "presidente", "sto": "santo", "sta": "santa",
        "ing": "ingeniero", "cap": "capitan", "tnte": "teniente", "tte": "teniente", "cnel": "coronel", "mons": "monsenor",
        "fco": "francisco", "pdre": "padre", "cdla": "ciudadela"}
NUM = {"uno": "1", "primero": "1", "primer": "1", "dos": "2", "segundo": "2", "tres": "3", "tercero": "3", "tercer": "3",
       "cuatro": "4", "cuarto": "4", "cinco": "5", "quinto": "5", "seis": "6", "sexto": "6", "siete": "7", "septimo": "7",
       "ocho": "8", "octavo": "8", "nueve": "9", "noveno": "9", "diez": "10", "decimo": "10", "once": "11", "doce": "12",
       "trece": "13", "catorce": "14", "quince": "15", "dieciseis": "16", "diecisiete": "17", "dieciocho": "18",
       "diecinueve": "19", "veinte": "20", "veintiuno": "21", "veintidos": "22", "veintitres": "23", "veinticuatro": "24",
       "veinticinco": "25", "veintiseis": "26", "veintisiete": "27", "veintiocho": "28", "veintinueve": "29", "treinta": "30"}

ORD = re.compile(r"^(\d+)(ero|era|ro|ra|do|da|to|ta|vo|va|no|na|mo|ma)$")

def fold(x):
    """«1ero» → «1»; la «y» dentro de una palabra vale «i» (Garaycoa = Garaicoa, Ycaza = Icaza)."""
    m = ORD.match(x)
    if m: return m.group(1)
    return x.replace("y", "i") if len(x) > 1 else x

def core(name):
    """Palabras que identifican la calle: sin «calle/avenida…» y sin «de, la…»; con abreviaturas y números normalizados.
    Lo mismo hace Lugares.core() en la radio con lo que se escribe."""
    w = [fold(NUM.get(x, ABBR.get(x, x))) for x in norm(name).split()]
    w = [x for x in w if x not in TYPE]
    k = [x for x in w if x not in STOPS]
    return k if k else w

def streets(path):
    segs = jsonl(path)
    disp = collections.defaultdict(collections.Counter)
    seg_ids = []
    for s in segs:
        names = []
        for v in [s.get("n")] + list(s.get("alt") or []):
            for n in (v or "").split(";"):
                n = n.strip()
                if n and core(n) and not re.fullmatch(r"(?i)calle( urbana)?|eje( [nseo]-[nseo])?|sendero.*|peatonal|pasaje", n):
                    names.append(n)
        ids = set()
        for n in names:
            k = norm(n); disp[k][n] += 1; ids.add(k)
        seg_ids.append(ids)
    keys = sorted(disp)
    sid = {k: i + 1 for i, k in enumerate(keys)}
    names = [(sid[k], disp[k].most_common(1)[0][0], " ".join(core(disp[k].most_common(1)[0][0]))) for k in keys]
    by_conn = collections.defaultdict(list)
    for s, ids in zip(segs, seg_ids):
        if not ids: continue
        g = s["g"]
        cum = [0.0]
        for a, b in zip(g, g[1:]): cum.append(cum[-1] + dist_m(a[0], a[1], b[0], b[1]))
        for cid, at in s["k"]:
            # el punto de la conexión: «at» es la fracción del largo del tramo
            want = at * cum[-1]; i = 0
            while i < len(g) - 2 and cum[i + 1] < want: i += 1
            seg = cum[i + 1] - cum[i] if len(g) > 1 else 0
            t = 0 if seg <= 0 else max(0.0, min(1.0, (want - cum[i]) / seg))
            pt = g[i] if len(g) == 1 else (g[i][0] + (g[i + 1][0] - g[i][0]) * t, g[i][1] + (g[i + 1][1] - g[i][1]) * t)
            by_conn[cid].append((frozenset(sid[k] for k in ids), (round(pt[0], 6), round(pt[1], 6))))
    pairs = collections.defaultdict(list)
    for cid, lst in by_conn.items():
        for i in range(len(lst)):
            for j in range(i + 1, len(lst)):
                a, b = lst[i][0], lst[j][0]
                if a & b: continue
                la, lo = lst[i][1]
                for x in a:
                    for y in b:
                        key = (min(x, y), max(x, y))
                        if any(dist_m(la, lo, p[0], p[1]) < 80 for p in pairs[key]): continue
                        pairs[key].append((la, lo))
    inter = [(a, b, la, lo) for (a, b), pts in pairs.items() for la, lo in pts]
    return names, inter
