#!/usr/bin/env python3
"""Grow the app's species list from the published one, many machines at once. Doesn't change the app.

  find <more>              the next most-seen species on iNaturalist                      -> grow/found.json
  counts <shard> <shards>  sightings of every species by country, from GBIF                  -> grow/part-<shard>.json
  count_all                the parts together                                               -> grow/counts.json
  look <shard> <shards>    their family, countries, sightings, Wikipedia text              -> grow/look-<shard>.json
  text <shard> <shards>    describe them with BioCLIP 2.5                                  -> grow/text-<shard>.npz
  report                   score today's list and longer ones on the photos of the "Teach with photos" and
                           "Insect photo trial" runs, also with compactly stored fingerprints -> grow/grow.md
  pack                     the files for the "models" release                              -> grow/pack/

Needs species_list.json (and for report and pack the other files) of the "models" release in grow/.
See .github/workflows/grow_list.yml.
"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_species_data as b  # noqa: E402
import extend_list as ext  # noqa: E402

W = Path(__file__).resolve().parent.parent / "grow"
GONE = {"Canis familiaris"}  # in the list as Canis lupus familiaris
STYLE = "taxonomic"  # as model_pack.TUNED["v2.5"]
# With 100,000 species, most new ones are seldom seen: the Common, Uncommon and Rare cards of today keep their rating.
# New species start this far behind (in logits), so seldom-seen lookalikes don't take over: measured by "tune"
HANDICAP = 1.4
CUTS = (0.05, 0.30, 0.72, 0.90)


def say(x):
    print(x, flush=True)


def find(more):
    listed = json.loads((W / "species_list.json").read_text())
    ext.MIN_SEEN = 40
    found = ext.candidates(b, set(listed["ids"]) | GONE)
    names = sorted(found, key=lambda n: (-found[n][0], n))[: int(more)]
    say(f"{len(found):,} more species with {ext.MIN_SEEN}+ verified sightings; taking {len(names):,}, the last with {found[names[-1]][0]}")
    say(Counter(found[n][2] or "other" for n in names).most_common())
    (W / "found.json").write_text(json.dumps([[n, *found[n]] for n in names], ensure_ascii=False))
    if len(names) < int(more):
        say("Fewer than asked for")


class Busy(Exception):
    pass


def ask(url, tries=12, timeout=60):
    """The JSON answer; None if there is none (404 or empty). Waits when a server is busy, and never mistakes that for "none"."""
    for k in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": b.UA, "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                raw = r.read()
            return json.loads(raw) if raw.strip() else None
        except urllib.error.HTTPError as e:
            if e.code in (400, 404):
                return None
            busy[e.code] += 1
            wait = e.headers.get("Retry-After") or ""
            time.sleep(min(180, max(int(wait) if wait.isdigit() else 0, 2 ** k)))
        except Exception:  # noqa: BLE001
            busy["network"] += 1
            time.sleep(min(60, 2 ** k))
    raise Busy(url)


busy = Counter()


def counts(shard, shards):
    """Wild sightings, countries and conservation status of every species GBIF has, asked country by country:
    a few hundred requests, where one per species gets blocked."""
    base = "https://api.gbif.org/v1/occurrence/search?limit=0&basisOfRecord=HUMAN_OBSERVATION&occurrenceStatus=PRESENT"

    def facet(where, field, start=0):
        d = ask(f"{base}&{where}&facet={field}&facetLimit=1000&facetOffset={start}", timeout=300)
        time.sleep(0.2)
        return {x["name"]: x["count"] for x in ((d or {}).get("facets") or [{}])[0].get("counts", [])}

    ranks = ["kingdomKey", "phylumKey", "classKey", "orderKey", "familyKey", "genusKey"]

    def species(where, level=0):
        """GBIF lists 1,000 species at a time and stops after about 10,000; longer lists are asked for group by group."""
        out = {}
        # Too long? Then don't read what the groups below give anyway. (Every species has a kingdom and a phylum, but not always a class.)
        if level < 2 and len(facet(where, "speciesKey", 9000)) == 1000:
            for key in facet(where, ranks[level]):
                out.update(species(f"{where}&{ranks[level]}={key}", level + 1))
            return out
        for start in range(0, 10000, 1000):
            rows = facet(where, "speciesKey", start)
            out.update(rows)
            if len(rows) < 1000:
                return out
        if level < len(ranks):
            for key in facet(where, ranks[level]):
                out.update(species(f"{where}&{ranks[level]}={key}", level + 1))
        return out

    shard, shards = int(shard), int(shards)
    status, places, done = {}, [(x["name"], x["count"]) for x in ask(f"{base}&facet=country&facetLimit=300", timeout=300)["facets"][0]["counts"]], {}
    say(f"{len(places)} countries")
    start = time.time()
    todo = [("status", code, 0) for code in ("LC", "DD", "NT", "VU", "EN", "CR", "EW", "EX")] if shard == 0 else []
    todo += [("country", place, n) for place, n in places[shard::shards]]
    failed = Counter()
    while todo:
        what, name, n = todo.pop(0)
        try:
            got = species(f"iucnRedListCategory={name}" if what == "status" else f"country={name}")
        except Busy as e:
            failed[name] += 1
            say(f"  {name}: busy, later again ({failed[name]}): {dict(busy)} {e}")
            if failed[name] > 5:
                raise
            todo.append((what, name, n))
            time.sleep(120)
            continue
        if what == "status":
            status.update(dict.fromkeys(got, name))
        else:
            done[name] = got
        say(f"  {name}: {n:,} sightings, {len(got):,} species, {(time.time() - start) / 60:.0f} min; busy {dict(busy)}")
        (W / f"part-{shard}.json").write_text(json.dumps({"all": [p for p, _ in places], "status": status, "countries": done}))


def count_all():
    parts = [json.loads(f.read_text()) for f in W.glob("part-*.json")]
    total, seen, status = Counter(), {}, {}
    missing = set(parts[0]["all"]) - {p for x in parts for p in x["countries"]}
    if missing:
        sys.exit(f"countries still to count: {sorted(missing)}")
    for x in parts:
        status |= x["status"]
        for place, got in x["countries"].items():
            for key, c in got.items():
                total[key] += c
                if c >= b.MIN_COUNTRY_RECORDS and len(place) == 2 and place != "ZZ":
                    seen.setdefault(key, []).append(place)
    say(f"{len(total):,} species counted; house sparrow {total.get('5231190', 0):,}; {Counter(status.values())}")
    assert len(total) > 200000, "too few species counted"
    (W / "counts.json").write_text(json.dumps({key: [c, status.get(key, "NE"), sorted(seen.get(key, []))] for key, c in total.items()}))


def sightings(key):
    occ, status, places = COUNTED.get(str(key), (0, "NE", []))
    return {"occ": occ, "iucn": status, "countries": places}


COUNTED = {}


def wikipedia(names):
    """First paragraph of each species' English Wikipedia page, 20 at a time: {name: (title, text, description)}."""
    out = {}
    for k in range(0, len(names), 20):
        part = names[k:k + 20]
        d = ask("https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1&prop=extracts%7Cdescription%7Cpageprops&ppprop=disambiguation"
                "&exintro=1&explaintext=1&exlimit=20&titles=" + b.q("|".join(part)))
        d = (d or {}).get("query", {})
        to = {x["from"]: x["to"] for w in ("normalized", "redirects") for x in d.get(w, [])}
        pages = {p["title"]: p for p in d.get("pages", []) if not p.get("missing") and "pageprops" not in p}
        for n in part:
            t = n
            for _ in range(3):
                t = to.get(t, t)
            if p := pages.get(t):
                text = next((x.strip() for x in (p.get("extract") or "").split("\n") if len(x.strip()) > 40), "")
                text = re.sub(r"\s*\([\s;,]*\)", "", text)
                if text:
                    out[n] = (t, text, p.get("description") or "")
        time.sleep(0.5)
    return out


def look(shard, shards):
    shard, shards = int(shard), int(shards)
    COUNTED.update(json.loads((W / "counts.json").read_text()))
    rows = json.loads((W / "found.json").read_text())[shard::shards]
    pages = wikipedia([r[0] for r in rows])
    say(f"{len(pages):,} of {len(rows):,} have a Wikipedia page")
    page = {n: {"title": t, "extract": x, "description": d} for n, (t, x, d) in pages.items()}
    b.wiki_summary = page.get
    b.get_json = ask
    asked = {}
    b.sightings = lambda key: asked[key]["occ"] if key else None
    b.gbif_iucn = lambda key: asked[key]["iucn"]

    def one(row):
        name, seen, common, group, kingdom = row
        m = b.gbif_match(name, kingdom) or {}
        if m.get("key"):
            asked[m["key"]] = sightings(m["key"])
        info = {k: m.get(k) for k in ("kingdom", "phylum", "class", "order", "family")}
        info |= {"common": common, "group": group or ext.OTHER_GROUPS.get(m.get("class"), "other"), "key": m.get("key"), "seen": seen,
                 "countries": asked[m["key"]]["countries"] if m.get("key") else None}
        return name, info, b.lookup_extra((name, info))[1] | {"inat": seen}

    # Species of today's list with gaps from earlier busy servers
    info, sp = json.loads((W / "species_list.json").read_text())["info"], json.loads((W / "species.json").read_text())["species"]
    gaps = [i for i, e in sp.items() if info.get(i, {}).get("key") and (not e["occ"] or not e["iucn"] or not e.get("countries"))][shard::shards]
    bare = [i for i, e in sp.items() if " is a member of the family " in e["summary"]][shard::shards]
    with ThreadPoolExecutor(3) as ex:
        out = []
        for k, r in enumerate(ex.map(one, rows)):
            out.append(r)
            if k % 500 == 0:
                say(f"  {k:,}/{len(rows):,}; busy: {dict(busy)}")
        mended = dict(zip(gaps, ex.map(lambda i: sightings(info[i]["key"]), gaps)))
    for i, (t, x, d) in wikipedia(bare).items():
        if b.wiki_is_about(i, {"title": t, "extract": x, "description": d}):
            mended.setdefault(i, {}).update(text=x, title=t)
    lost = sum(not r[1]["key"] for r in out)
    say(f"{len(out):,} done, {lost} unknown to GBIF, {sum(not r[2]['occ'] for r in out)} without sightings, {sum(not r[2]['countries'] for r in out)} without countries, "
        f"{sum(' is a member of the family ' in r[2]['summary'] for r in out)} without a Wikipedia text; status {Counter(r[2]['iucn'] for r in out).most_common()}")
    say(f"today's list: {len(gaps)} with gaps, now {sum(not mended[i]['occ'] for i in gaps)} without sightings; {sum('text' in m for m in mended.values())} of {len(bare)} texts found; busy: {dict(busy)}")
    if lost > len(out) * 0.1:
        sys.exit("Too many failed lookups")
    (W / f"look-{shard}.json").write_text(json.dumps({"new": out, "mended": mended}, ensure_ascii=False))


def looked():
    order = {r[0]: k for k, r in enumerate(json.loads((W / "found.json").read_text()))}
    out = [r for f in W.glob("look-*.json") for r in json.loads(f.read_text())["new"]]
    assert len(out) == len(order), f"{len(out)} of {len(order)} looked up"
    return sorted(out, key=lambda r: order[r[0]])


def text(shard, shards):
    import compare_models as c
    from bioclip_export import prompts
    rows = [prompts(n, i)[STYLE] for n, i, _ in looked()[int(shard)::int(shards)]]
    say(rows[:2])
    torch, m, _, tok = c.load("v2.5")
    out = []
    with torch.no_grad():
        for k in range(0, len(rows), 256):
            t = m.encode_text(tok(rows[k:k + 256]))
            out.append((t / t.norm(dim=-1, keepdim=True)).numpy().astype(np.float16))
            if k % 1024 == 0:
                say(f"  {k:,}/{len(rows):,}")
    np.savez(W / f"text-{shard}.npz", shards=int(shards), text=np.concatenate(out))


def everything():
    """Names and fingerprints of today's list, the new species, and "not a living thing", in that order."""
    meta = json.loads((W / "bioclip-2.5_meta.json").read_text())
    now = np.fromfile(W / "bioclip-2.5_text_f16.bin", "<f2").reshape(-1, meta["dim"]).astype(np.float32)
    n = sum(not i.startswith("_none:") for i in meta["ids"])
    new = looked()
    more = np.zeros((len(new), meta["dim"]), np.float32)
    parts = {int(f.stem.split("-")[1]): np.load(f) for f in W.glob("text-*.npz")}
    step = int(next(iter(parts.values()))["shards"])
    assert len(parts) == step
    for k, p in parts.items():
        more[k::step] = p["text"]
    assert np.allclose(np.linalg.norm(more, axis=1), 1, atol=0.01)
    return meta, n, new, meta["ids"][:n] + [r[0] for r in new] + meta["ids"][n:], np.concatenate([now[:n], more, now[n:]])


def compact(mat):
    """One byte per number, with one scale per species."""
    scale = np.abs(mat).max(axis=1) / 127
    return np.round(mat / scale[:, None]).astype(np.int8), scale.astype("<f4")


def often(ids, info, sp):
    """How often people see each species: the log of its verified sightings on iNaturalist (or its share of GBIF's)."""
    known = [(e["occ"], info[i].get("seen") or e.get("inat")) for i, e in sp.items() if i in info and e["occ"] and (info[i].get("seen") or e.get("inat"))]
    ratio = float(np.median([y / x for x, y in known]))
    out = np.full(len(ids), np.log(1000.0), np.float32)  # "not a living thing" counts like a species of middling fame
    for k, i in enumerate(ids):
        if not i.startswith("_none:"):
            e = sp.get(i, {})
            n = (info.get(i) or {}).get("seen") or e.get("inat") or (e.get("occ") or 0) * ratio
            out[k] = np.log(np.clip(n, 30, 100000))
    return out - np.log(1000.0)


def tune():
    """Should species that people see more often get the benefit of the doubt, and by how much?"""
    import random
    import photo_teach as full
    meta, n, new, ids, mat = everything()
    info = json.loads((W / "species_list.json").read_text())["info"] | {r[0]: r[1] for r in new}
    sp = json.loads((W / "species.json").read_text())["species"] | {r[0]: r[2] for r in new}
    tests, img, share = photos(ids, new)
    full.kin = kin
    fame, late = often(ids, info, sp), np.zeros(len(ids), np.float32)
    late[n:n + len(new)] = -1
    conf = meta["min_confidence"]
    ways = {"seen more often": (0.1, 0.2, 0.3, 0.45), "only against new species": (0.7, 1.4, 2.1)}
    rnd = random.Random(9)
    half = [rnd.random() < 0.5 for _ in tests]
    rows_out = []
    for title, extra in ((f"Today ({n:,})", 0), ("+20,000", min(20000, len(new))), (f"+{len(new):,}", len(new))):
        rows = np.r_[np.arange(n + extra), np.arange(n + len(new), len(ids))]
        names = [ids[i] for i in rows]
        zero = np.zeros((len(rows), meta["dim"]), np.float32)
        full.G.clear()
        full.G.update(img=img, tests=tests, names=names, info=info, real=np.array([not i.startswith("_none:") for i in names]), scale=meta["logit_scale"],
                      text=mat[rows], ways={"seen more often": (zero, fame[rows]), "only against new species": (zero, late[rows])}, lead=meta["min_lead"], masks={}, merge=True)
        configs = [(None, 0, 1.0, [conf])] + [(w, a, 1.0, [conf]) for w, xs in ways.items() for a in xs if extra or w == "seen more often"]
        for (w, a, _, _), res in zip(configs, full.run(configs)):
            rows_out.append((f"{title}" + (f", {w} {a}" if w else ""), res))
    groups = ["insect", *full.TESTS]
    size = Counter((info[i].get("group") or "other") for i in ids[:n])

    def rate(a, ks):
        x = [r[0] for k in ks for r in a[k]]
        return np.array([100 * np.mean([r == w for r in x]) for w in ("right", "group", "unsure", "wrong")]) if x else np.zeros(4)

    cell = lambda r: f"{r[0]:.1f} / {r[1]:.1f} / {r[2]:.1f} / {r[3]:.1f}"  # noqa: E731
    L = ["| Setup | everyday (half 1) | everyday (half 2) | one each (half 1) | one each (half 2) | everyday, new species | reptiles, each | insects, each | fish, everyday | pets |", "|---|" + "---|" * 9]
    total = sum(share[g] for g in groups)
    pickk = lambda st, g, h=None: [k for k, t in enumerate(tests) if t["set"] == st and (g is None or t["group"] == g) and (h is None or half[k] == h)]  # noqa: E731
    for name, a in rows_out:
        every = [sum(share[g] / total * rate(a, pickk("everyday", g, h)) for g in groups) for h in (True, False)]
        each = [np.mean([rate(a, pickk("each", g, h)) for g in groups], axis=0) for h in (True, False)]
        fresh = [k for k in pickk("everyday", None) if (tests[k]["rank"] or 0) >= 0 and tests[k]["rank"] is not None]
        L.append(f"| {name} | " + " | ".join(cell(x) for x in [*every, *each, rate(a, fresh), rate(a, pickk("each", "reptile or amphibian")), rate(a, pickk("each", "insect")),
                                                              rate(a, pickk("everyday", "fish")), rate(a, pickk("pets", None))]) + " |")
    say("\n".join(L))


def kin(i):
    return i if i.startswith("Canis lupus") else " ".join(i.split()[:2])


def photos(ids, new):
    """The test photos of both photo runs, their fingerprints, and how common each kind of life is among sightings."""
    import photo_teach as full
    tests, img, share = [], [], None
    for folder in ("old", "teach"):
        plan = json.loads((W / folder / "plan.json").read_text())
        _, _, t, e = full.load(W / folder, plan)
        tests += t
        img.append(e)
        share = plan.get("share") or share
    listed, fresh = set(ids), {r[0]: k for k, r in enumerate(new)}
    for t in tests:
        t.setdefault("group", "insect")
        if "answers" not in t:
            t["answers"] = [t["answer"]] if t["answer"] else []
        if not t["answers"] and t["species"] in listed:
            t["answers"] = [t["species"]]
        t["rank"] = min((fresh.get(a, -1) for a in t["answers"]), default=None)  # -1: in today's list; None: in no list
    return tests, np.concatenate(img), share


def report():
    import photo_teach as full
    meta, n, new, ids, mat = everything()
    info = json.loads((W / "species_list.json").read_text())["info"] | {r[0]: r[1] for r in new}
    tests, img, share = photos(ids, new)
    full.kin = kin
    q, s = compact(mat)
    lists = {f"Today ({n:,})": (0, mat), "+20,000": (min(20000, len(new)), mat), f"+{len(new):,}": (len(new), mat), f"+{len(new):,}, stored compactly": (len(new), q * s[:, None])}
    results = {}
    for name, (extra, m) in lists.items():
        rows = np.r_[np.arange(n + extra), np.arange(n + len(new), len(ids))]
        names = [ids[i] for i in rows]
        full.G.clear()
        full.G.update(img=img, tests=tests, names=names, info=info, real=np.array([not i.startswith("_none:") for i in names]), scale=meta["logit_scale"],
                      text=m[rows], ways={}, lead=meta["min_lead"], masks={}, merge=True)
        results[name] = full.run([(None, 0, 1.0, [meta["min_confidence"]])])[0]

    def rate(a, ks):
        x = [r for k in ks for r in a[k]]
        return np.array([100 * np.mean([r[0] == w for r in x]) for w in ("right", "group", "unsure", "wrong")])

    cell = lambda r: f"{r[0]:.1f} / {r[1]:.1f} / {r[2]:.1f} / {r[3]:.1f}"  # noqa: E731
    L = ["## A longer species list: exact / right group / not sure / wrong, in %", "", f"{len(tests):,} photos taken since July 2026.", "",
         "| Photos | | " + " | ".join(lists) + " |", "|---|---|" + "---|" * len(lists)]
    groups = ["insect", *full.TESTS]
    for st in ("everyday", "each"):
        by = {g: [k for k, t in enumerate(tests) if t["set"] == st and t["group"] == g] for g in groups}
        if st == "everyday":
            total = sum(share[g] for g in groups)
            L.append("| **everyday, mixed as in real life** | | " + " | ".join(f"**{cell(sum(share[g] / total * rate(a, by[g]) for g in groups))}**" for a in results.values()) + " |")
        L += [f"| {st}: {g} | {len(ks)} | " + " | ".join(cell(rate(a, ks)) for a in results.values()) + " |" for g, ks in by.items()]
    for title, f in (("species already in the list", lambda r: r == -1), ("among the first 20,000 new ones", lambda r: r is not None and 0 <= r < 20000),
                     ("among the last 30,000 new ones", lambda r: r is not None and r >= 20000), ("still not in the list", lambda r: r is None)):
        ks = [k for k, t in enumerate(tests) if t["set"] == "everyday" and f(t["rank"])]
        if ks:
            L.append(f"| everyday, {title} | {len(ks)} | " + " | ".join(cell(rate(a, ks)) for a in results.values()) + " |")
    ks = [k for k, t in enumerate(tests) if t["set"] == "pets"]
    L.append(f"| pets | {len(ks)} | " + " | ".join(cell(rate(a, ks)) for a in results.values()) + " |")
    a, z = list(results.values())[2:4]
    L += ["", f"Compact storage gives the same answer {100 * np.mean([x[3] == y[3] for p, r in zip(a, z) for x, y in zip(p, r)]):.2f}% of the time."]
    md = "\n".join(L) + "\n"
    (W / "grow.md").write_text(md)
    say(md)


def pack():
    out = W / "pack"
    out.mkdir(exist_ok=True)
    meta, n, new, ids, mat = everything()
    q, s = compact(mat)
    with open(out / "bioclip-2.5_text_i8.bin", "wb") as f:  # all rows, then their scales
        f.write(q.tobytes())
        f.write(s.tobytes())
    (out / "bioclip-2.5_meta.json").write_text(json.dumps(meta | {"ids": ids, "late_from": n, "late_to": n + len(new), "late_handicap": HANDICAP}))
    listed = json.loads((W / "species_list.json").read_text())
    db = json.loads((W / "species.json").read_text())
    sp = db["species"]
    before = {i: x["rarity"] for i, x in sp.items()}
    fixed = Counter()
    for f in W.glob("look-*.json"):
        for i, m in json.loads(f.read_text())["mended"].items():
            e = sp[i]
            for k in ("occ", "iucn", "countries"):
                if not e.get(k) and m.get(k) and i not in b.WILD:
                    e[k] = m[k]
                    fixed[k] += 1
                    if k == "countries":
                        listed["info"][i]["countries"] = m[k]
            if m.get("text"):
                cut = m["text"][:700]
                e["summary"] = m["text"] if len(m["text"]) <= 700 else cut[: cut.rfind(". ") + 1] or cut + "…"
                if e["common"].lower() == i.lower() and m["title"].lower() != i.lower():
                    e["common"] = re.sub(r"\s*\(.*\)$", "", m["title"]).strip()
                fixed["text"] += 1
    say(f"gaps filled in today's list: {dict(fixed)}")
    for name, _, card in new:
        card["occ"] = card["occ"] or card["inat"]  # GBIF files some species under another name; iNaturalist's count then
        sp.setdefault(name, card)
    for i, e in sp.items():
        if not e["occ"] and e.get("inat"):
            e["occ"] = e["inat"]
    known = ("Canis lupus", "Panthera uncia", "Panthera tigris", "Panthera leo", "Hirundo rustica", "Lucanus cervus", "Upupa epops", "Amanita phalloides", "Vulpes ferrilata", "Chloris chloris",
             "Chelonia mydas", "Ursus maritimus", "Loxodonta africana", "Giraffa camelopardalis", "Acinonyx jubatus", "Saiga tatarica", "Rhincodon typus", "Parnassius apollo", "Bubo scandiacus",
             "Falco peregrinus", "Strigops habroptilus", "Ornithorhynchus anatinus", "Welwitschia mirabilis", "Rafflesia arnoldii", "Hericium erinaceus", "Latimeria chalumnae")
    for cuts in (CUTS, (0.04, 0.22, 0.60, 0.88), (0.06, 0.30, 0.66, 0.90), (0.08, 0.32, 0.70, 0.90), CUTS):  # the last one stays
        b.assign_rarity(sp, cuts)
        now, all_ = Counter((before[i], sp[i]["rarity"]) for i in before), Counter(e["rarity"] for e in sp.values())
        say(f"{cuts}: {len(sp):,} species: {[(b.TIERS[t], all_[t]) for t in range(5)]}; new ones {[(b.TIERS[t], c) for t, c in sorted(Counter(sp[r[0]]['rarity'] for r in new).items())]}")
        for t in range(5):
            say(f"  was {b.TIERS[t]}: " + ", ".join(f"{b.TIERS[u]} {now[t, u]}" for u in range(5) if now[t, u]))
        say("  " + "; ".join(f"{sp[i]['common']} ({sp[i]['occ']:,}, {sp[i]['iucn']}) {b.TIERS[before[i]] if i in before else 'new'} -> {b.TIERS[sp[i]['rarity']]}" for i in known if i in sp))
    for g in sorted({e["group"] for e in sp.values()}):
        v = sorted(e["occ"] for e in sp.values() if e["group"] == g and e["occ"])
        say(f"  {g}: {len(v):,}; sightings at 4, 16, 30, 45, 60, 72, 80, 90%: {[v[int(len(v) * c)] for c in (0.04, 0.16, 0.3, 0.45, 0.6, 0.72, 0.8, 0.9)]}")
    say(f"still without sightings: {sum(not e['occ'] for e in sp.values())}; without countries: {sum(not e.get('countries') for e in sp.values())}")
    down = sorted((i for i in before if before[i] == 4 and sp[i]["rarity"] < 4 and sp[i]["iucn"] in ("VU", "NT")), key=lambda i: -(sp[i].get("inat") or 0))
    say(f"threatened, no longer Legendary: {len(down)}: {[(sp[i]['common'], sp[i]['occ'], sp[i]['iucn'], b.TIERS[sp[i]['rarity']]) for i in down[:40]]}")
    (out / "species_list.json").write_text(json.dumps({"ids": listed["ids"] + [r[0] for r in new], "info": listed["info"] | {r[0]: r[1] for r in new}}, ensure_ascii=False))
    (out / "species.json").write_text(json.dumps(db, ensure_ascii=False, separators=(",", ":")))


if __name__ == "__main__":
    W.mkdir(exist_ok=True)
    stage, *rest = sys.argv[1:]
    {"find": find, "counts": counts, "count_all": count_all, "look": look, "text": text, "report": report, "tune": tune, "pack": pack}[stage](*rest)
