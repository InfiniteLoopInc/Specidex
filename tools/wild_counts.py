#!/usr/bin/env python3
"""How often are wild animals with a farm or pet form really seen in the wild? Prints counts; changes nothing.

GBIF counts dogs as wolves and chickens as junglefowl. This compares GBIF's count, the same without the domestic
form, and iNaturalist's verified (wild) sightings. Also counts how much of what people see each length of the
species list would cover. Run from .github/workflows/wild_counts.yml.
"""
import json
import sys
import time
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_species_data as b  # noqa: E402
import extend_list as ext  # noqa: E402

PAIRS = {"Canis lupus": ["Canis lupus familiaris", "Canis familiaris"], "Canis lupus dingo": [], "Gallus gallus": ["Gallus gallus domesticus"],
         "Sus scrofa": ["Sus scrofa domesticus"], "Anas platyrhynchos": ["Anas platyrhynchos domesticus"], "Cairina moschata": ["Cairina moschata domestica"],
         "Anser anser": ["Anser anser domesticus"], "Anser cygnoides": ["Anser cygnoides domesticus"], "Columba livia": ["Columba livia domestica"],
         "Felis silvestris": ["Felis silvestris catus"], "Meleagris gallopavo": ["Meleagris gallopavo domesticus"], "Bos taurus": [], "Mustela putorius": ["Mustela putorius furo"],
         "Rangifer tarandus": ["Rangifer tarandus domesticus"], "Lynx lynx": [], "Ursus arctos": [], "Gulo gulo": [], "Canis latrans": []}
GBIF = "https://api.gbif.org/v1/occurrence/search?limit=0&basisOfRecord=HUMAN_OBSERVATION&occurrenceStatus=PRESENT"


def main():
    rows = {}
    for wild, tame in PAIRS.items():
        out = {}
        for name in [wild, *tame]:
            m = b.gbif_match(name) or {}
            d = b.get_json(f"{GBIF}&taxonKey={m['key']}&facet=country&facetLimit=300&facet=datasetKey") if m.get("key") else None
            f = {x["field"]: x["counts"] for x in (d or {}).get("facets", [])}
            out[name] = {"key": m.get("key"), "canonical": m.get("canonical"), "count": (d or {}).get("count"),
                         "countries": {c["name"]: c["count"] for c in f.get("COUNTRY", [])}, "datasets": {c["name"]: c["count"] for c in f.get("DATASET_KEY", [])[:6]}}
            print(wild, "|", name, "| key", out[name]["key"], out[name]["canonical"], "|", out[name]["count"], "|", list(out[name]["countries"].items())[:12], "|", list(out[name]["datasets"].items())[:4], flush=True)
        t = next((x for x in (b.get_json(f"https://api.inaturalist.org/v1/taxa?q={b.q(wild)}&per_page=30") or {}).get("results", []) if x["name"] == wild), None)
        if wild == "Canis lupus dingo":
            t = {"id": 924041}
        if t:
            d = b.get_json(f"https://api.inaturalist.org/v1/observations?taxon_id={t['id']}&quality_grade=research&per_page=0")
            print(f"    iNaturalist verified: {(d or {}).get('total_results')}", flush=True)
        time.sleep(1)
    # every kind of life, by verified sightings
    seen, listed = {}, json.loads(Path("species_list.json").read_text())
    ext.MIN_SEEN = 10
    more = ext.candidates(b, set())
    for n, (count, common, group, kingdom) in more.items():
        seen[n] = (count, group, n in listed["info"], common)
    have = [v[0] for n, v in seen.items() if v[2]]
    rest = sorted(((v[0], v[1] or "other", n, v[3]) for n, v in seen.items() if not v[2]), reverse=True, key=lambda x: x[0])
    total = sum(v[0] for v in seen.values())
    print(f"species with 10+ verified sightings: {len(seen):,}; in the app {len(have):,}, covering {100 * sum(have) / total:.2f}% of those sightings")
    got = sum(have)
    for extra in (5000, 10000, 20000, 30000, 50000, 80000, len(rest)):
        part = rest[:extra]
        if part:
            print(f"  +{len(part):,}: {100 * (got + sum(p[0] for p in part)) / total:.2f}% covered; the last one has {part[-1][0]} sightings; no English name: "
                  f"{100 * sum(not p[3] for p in part) / len(part):.0f}%; {Counter(p[1] for p in part).most_common(9)}")
    print("Most seen but missing:", [(p[2], p[3], p[0]) for p in rest[:25]])
    for g in sorted({v[1] or "other" for v in seen.values()}):
        a = [v[0] for v in seen.values() if (v[1] or "other") == g and v[2]]
        z = [v[0] for v in seen.values() if (v[1] or "other") == g]
        print(f"  {g}: {len(a):,} of {len(z):,} species, {100 * sum(a) / sum(z):.1f}% of sightings")
    Path("seen.json").write_text(json.dumps({n: v[0] for n, v in seen.items()}))
    ms = sorted((v[0], n) for n, v in seen.items() if v[1] == "mammal" and v[2])
    print("mammals:", len(ms), [ms[int(len(ms) * x)][0] for x in (0.04, 0.16, 0.45, 0.8)], [(n, c, round(k / len(ms), 2)) for k, (c, n) in enumerate(ms) if n in PAIRS or n in ("Vulpes vulpes", "Lycaon pictus", "Sciurus vulgaris", "Panthera leo", "Meles meles")])


main()
