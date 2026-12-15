#!/usr/bin/env python3
"""
Legge le strade esportate da OpenStreetMap (GeoJSON Sequence, una riga per strada)
e tiene SOLO le corsie preferenziali / strade riservate a bus e taxi.
Scrive un GeoJSON Sequence pronto per tippecanoe.

Uso: python3 filtra_preferenziali.py ingresso.geojsonseq uscita.geojsonseq
"""
import json
import sys

LANE_VALUES = {"lane", "opposite_lane", "track", "opposite_track", "share_busway", "opposite_share_busway"}
DESIGNATED = {"designated"}
NO = {"no", "private"}


def has_designated_lane(value):
    """bus:lanes / psv:lanes tipo 'yes|designated' → c'è almeno una corsia riservata"""
    if not value:
        return False
    return any(p.strip() in DESIGNATED for p in value.split("|"))


def classify(p):
    hw = p.get("highway")
    if not hw:
        return None
    # Strada intera riservata ai bus
    if hw == "busway":
        return "strada"
    # Strada chiusa alle auto ma aperta a bus/taxi
    closed = (p.get("motor_vehicle") in NO or p.get("motorcar") in NO or p.get("access") in NO
              or p.get("vehicle") in NO)
    if closed and (p.get("bus") in DESIGNATED | {"yes"} or p.get("psv") in DESIGNATED | {"yes"}
                   or p.get("taxi") in DESIGNATED | {"yes"}):
        return "strada"
    # Corsie preferenziali dentro una strada normale
    for k in ("busway", "busway:left", "busway:right", "busway:both"):
        if p.get(k) in LANE_VALUES:
            return "corsia"
    for k in ("bus:lanes", "psv:lanes", "bus:lanes:forward", "bus:lanes:backward",
              "psv:lanes:forward", "psv:lanes:backward", "taxi:lanes"):
        if has_designated_lane(p.get(k)):
            return "corsia"
    for k in ("lanes:bus", "lanes:psv", "lanes:bus:forward", "lanes:bus:backward",
              "lanes:psv:forward", "lanes:psv:backward"):
        try:
            if float(str(p.get(k, "0")).split(";")[0]) > 0:
                return "corsia"
        except ValueError:
            pass
    return None


def read_features(src):
    """Legge GeoJSON Sequence (osmium) oppure JSON di Overpass (out tags geom)"""
    if src.endswith(".json"):
        data = json.load(open(src, encoding="utf-8"))
        for el in data.get("elements", []):
            if el.get("type") != "way" or not el.get("geometry"):
                continue
            coords = [[g["lon"], g["lat"]] for g in el["geometry"] if g]
            if len(coords) < 2:
                continue
            yield json.dumps({"type": "Feature", "geometry": {"type": "LineString", "coordinates": coords},
                              "properties": el.get("tags", {})})
    else:
        with open(src, encoding="utf-8") as f:
            for line in f:
                yield line


def main(src, dst):
    kept = 0
    with open(dst, "w", encoding="utf-8") as out:
        for line in read_features(src):
            line = line.strip().lstrip("\x1e")
            if not line:
                continue
            try:
                feat = json.loads(line)
            except json.JSONDecodeError:
                continue
            geom = feat.get("geometry") or {}
            if geom.get("type") not in ("LineString", "MultiLineString"):
                continue
            props = feat.get("properties") or {}
            tipo = classify(props)
            if not tipo:
                continue
            out.write(json.dumps({
                "type": "Feature",
                "geometry": geom,
                "properties": {"tipo": tipo, "nome": props.get("name", "")},
            }, ensure_ascii=False) + "\n")
            kept += 1
    print(f"Preferenziali trovate: {kept}")
    if kept == 0:
        sys.exit("Nessuna preferenziale trovata: qualcosa non va")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
