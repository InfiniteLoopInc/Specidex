"""Repairs sighting counts that belong to something else, then works out rarity again.

  python tools/fix_counts.py species.json species_list.json counts.json

GBIF doesn't know some newer names. Its lookup then answers with the family, or even "all animals", and the species got that count.
It also files some species under a relative, whose count they then got. Both make rare species look Common.
New count: GBIF's own under that name (counts.json, from tools/grow_list.py counts), or what iNaturalist's count suggests."""
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from pathlib import Path
from statistics import median

import build_species_data as b

FINE = ("SPECIES", "SUBSPECIES", "VARIETY", "FORM")
FAR = 10  # times more sightings per iNaturalist sighting than is normal for the group
AGENT = "Specidex/1.0 (https://github.com/InfiniteLoopInc/Specidex; free offline species app)"
STATUS = {"Q211005": "LC", "Q719675": "NT", "Q278113": "VU", "Q96377276": "EN", "Q11394": "EN", "Q219127": "CR", "Q239509": "EW", "Q237350": "EX"}
RANKS = {"Q35409": "family", "Q36602": "order", "Q37517": "class"}


def wikidata(names):
    """Conservation status, family, order and class by scientific name."""
    out = defaultdict(dict)
    for k in range(0, len(names), 40):
        part = " ".join(json.dumps(n) for n in names[k:k + 40])
        for query, take in ((f"SELECT ?n ?s WHERE {{ VALUES ?n {{ {part} }} ?t wdt:P225 ?n; wdt:P141 ?s }}", "status"),
                            (f"SELECT ?n ?r ?name WHERE {{ VALUES ?n {{ {part} }} VALUES ?r {{ {' '.join('wd:' + r for r in RANKS)} }} ?t wdt:P225 ?n; wdt:P171+ ?p . ?p wdt:P105 ?r; wdt:P225 ?name }}", "tree")):
            req = urllib.request.Request("https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": query, "format": "json"}), headers={"User-Agent": AGENT})
            rows = []
            for _ in range(5):
                try:
                    with urllib.request.urlopen(req, timeout=90) as r:
                        rows = json.load(r)["results"]["bindings"]
                    break
                except urllib.error.HTTPError as e:  # asked to slow down: wait as long as it says
                    wait = e.headers.get("Retry-After") or ""
                    print(f"  {take} {k}: {e}, waiting {wait or 60} s")
                    time.sleep(int(wait) + 5 if wait.isdigit() else 60)
            else:
                print(f"  no {take} for {k}")
            for x in rows:
                x = {a: v["value"].rsplit("/", 1)[-1] for a, v in x.items()}
                if take == "status":
                    out[x["n"]]["iucn"] = STATUS.get(x["s"])
                else:
                    out[x["n"]].setdefault(RANKS[x["r"]], x["name"])
            time.sleep(6)
    return out


def main():
    path = Path(sys.argv[1])
    db, info = json.loads(path.read_text()), json.loads(Path(sys.argv[2]).read_text())["info"]
    counted = json.loads(Path(sys.argv[3]).read_text())["names"]
    sp = db["species"]
    before = {i: (e["rarity"], e["occ"]) for i, e in sp.items()}
    skip = set(b.DOMESTIC) | set(b.WILD) | {b.DINGO[0]}
    seen = lambda i: max(sp[i].get("inat") or 0, (info.get(i) or {}).get("seen") or 0)  # noqa: E731
    same = Counter((e["group"], e["occ"]) for e in sp.values() if e["occ"])
    everywhere = Counter(e["occ"] for e in sp.values() if e["occ"])
    normal = {g: median([e["occ"] / seen(i) for i, e in sp.items() if e["group"] == g and e["occ"] and seen(i) >= 50 and same[g, e["occ"]] == 1] or [1]) for g in {e["group"] for e in sp.values()}}
    print("sightings on GBIF per sighting on iNaturalist:", {g: round(x, 1) for g, x in normal.items()})

    odd = lambda i, n: bool(seen(i)) and n > FAR * normal[sp[i]["group"]] * seen(i)  # noqa: E731
    whole, lumped = [], []
    for i, e in sp.items():
        if i in skip or len(i.split()) != 2 or not e["occ"]:
            continue
        if (e["rank"] not in FINE and e["rank"]) or e["occ"] > 60_000_000 or (e["occ"] > 5_000_000 and (everywhere[e["occ"]] >= 2 or odd(i, e["occ"]) or e["occ"] > 20 * (counted.get(i) or [0])[0])):
            whole.append(i)
        elif same[e["group"], e["occ"]] >= 2 and e["occ"] > 2000 and odd(i, e["occ"]):
            lumped.append(i)
    print(f"{len(whole)} species with a whole group's count, {len(lumped)} with a relative's")
    how, facts = Counter(), wikidata(whole)
    for i in whole + lumped:
        e = sp[i]
        n = (counted.get(i) or [0])[0]
        if n and n != e["occ"] and not odd(i, n) and n >= seen(i) / 2:  # far fewer than iNaturalist alone: still split over two names
            how["GBIF under its own name"] += 1
        elif seen(i):
            n = round(seen(i) * normal[e["group"]])
            how["from iNaturalist"] += 1
        else:
            n = None
            how["unknown"] += 1
        e["occ"] = n
    for i in whole:
        e, f = sp[i], facts.get(i, {})
        e["rank"] = "SPECIES"
        if e["iucn"] in (None, "NE") and f.get("iucn"):
            e["iucn"] = f["iucn"]
            how["conservation status added"] += 1
        if not e["family"] and f.get("family"):
            for k in ("family", "order", "class"):
                e[k] = e[k] or f.get(k)
            how["family added"] += 1
        if not e.get("countries") and i in counted:
            e["countries"] = counted[i][1]
    groups = []
    for i, e in sp.items():  # "Coucal", "Isopod": the sum of their species
        if len(i.split()) == 1 and (e["occ"] or 0) > 60_000_000:
            parts = [x["occ"] or 0 for j, x in sp.items() if len(j.split()) == 2 and i in (j.split()[0], x["family"], x["order"], x["class"])]
            e["occ"] = sum(parts) or None
            groups.append(i)
            print(f"  {i} ({e['common']}): {before[i][1]:,} -> {e['occ'] or 0:,}")
    print(dict(how))
    b.assign_rarity(sp, b.LONG_CUTS)
    T, touched = b.TIERS, set(whole) | set(lumped)
    moved = [i for i in sp if sp[i]["rarity"] != before[i][0]]
    races = {i for i in sp if len(i.split()) == 3 and " ".join(i.split()[:2]) in touched}
    for i in moved:  # species near a border whose own numbers didn't change keep their rarity
        if i not in touched | races:
            sp[i]["rarity"] = before[i][0]
    print("repaired species:", {f"{T[a]} -> {T[c]}": n for (a, c), n in Counter((before[i][0], sp[i]["rarity"]) for i in touched).most_common()})
    print(f"others near a border, left as they were: {sum(i not in touched for i in moved)}")
    for title, ids in (("whole", whole), ("relative", lumped)):
        for i in sorted(ids, key=lambda i: -(before[i][1] or 0))[:70]:
            e = sp[i]
            print(f"  {title}: {i} ({e['common']}, {e['group']}, {e['family']}): {before[i][1]:,} -> {e['occ'] or 0:,} (iNat {seen(i):,}), {e['iucn']}, {T[before[i][0]]} -> {T[e['rarity']]}")
    print("others:", [(i, T[before[i][0]], T[sp[i]["rarity"]]) for i in races if sp[i]["rarity"] != before[i][0]])
    left = sorted(((e["occ"], i) for i, e in sp.items() if e["occ"]), reverse=True)[:12]
    print("most seen now:", left)
    path.write_text(json.dumps(db, ensure_ascii=False, separators=(",", ":")))


if __name__ == "__main__":
    main()
