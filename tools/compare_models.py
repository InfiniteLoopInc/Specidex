#!/usr/bin/env python3
"""Compare identification models and species-list sizes. Doesn't change the app.

Runs in three stages, so GitHub can spread the slow part over several machines
(.github/workflows/compare.yml):

  prepare  build a longer species list and collect test photos      -> compare/plan.json, photos
  text     describe every species with one model                    -> compare/text-<model>-<shard>.npz
  images   run one share of the photos through one model            -> compare/img-<model>-<shard>.npz
  report   score every combination the way the app decides          -> compare.md

Three sets of expert-verified photos, all taken recently, after the models were trained:
  everyday  random observations, so common things are common and unlisted species turn up too
  known     one photo each of random species the app already knows
  new       one photo each of random species only the longer list has
"""
import io
import json
import os
import random
import sys
import time
import urllib.parse
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
ROOT = Path(__file__).resolve().parent.parent
WORK = ROOT / "compare"
MODELS = {"v2": "hf-hub:imageomics/bioclip-2", "v2.5": "hf-hub:imageomics/bioclip-2.5-vith14"}
NAMES = {"v2": "BioCLIP 2 (now)", "v2.5": "BioCLIP 2.5"}
STYLES = ["mixed", "scientific", "taxonomic"]
SIZES = [20000, 30000]
SEED = 11
# --- keep in sync with Classifier.kt
ZOOMS = [1.0, 0.7, 0.45]
MIN_CONFIDENCE, MIN_LEAD, CUTOFF, OTHER_COUNTRY = 0.5, 1.6, 0.15, 0.1
SPECIES_RANKS = {"SPECIES", "SUBSPECIES", "VARIETY", "FORM"}
INAT_DATASET = "50c9509d-22c7-4a22-a47d-8c48425ef4a7"
FROM, TO = date(2026, 8, 1), date(2026, 12, 10)


def two(name):
    return " ".join((name or "").split()[:2])


# ------------------------------------------------------------------ prepare
def longer_list(b):
    """iNaturalist's most-observed species, asked for group by group (each query stops at 10,000)."""
    out = {}
    for iconic, (group, kingdom) in b.ICONIC.items():
        if iconic == "Animalia":
            continue
        got = 0
        for page in range(1, 21):
            d = b.get_json("https://api.inaturalist.org/v1/observations/species_counts?"
                           f"quality_grade=research&iconic_taxa={iconic}&per_page=500&page={page}&locale=en")
            time.sleep(1.0)
            rows = (d or {}).get("results", [])
            for r in rows:
                t = r.get("taxon") or {}
                name = t.get("name") or ""
                if t.get("rank") != "species" or "×" in name or len(name.split()) != 2:
                    continue
                out[name] = (r.get("count") or 0, t.get("preferred_common_name"), group, kingdom)
                got += 1
            if len(rows) < 500:
                break
        print(f"  {iconic}: {got} species", flush=True)
    return out


def fetch(url):
    import urllib.request
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Specidex-accuracy-test/1.0 (https://github.com/InfiniteLoopInc/specidex)"})
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.read()
        except Exception:  # noqa: BLE001
            time.sleep(2 * (attempt + 1))
    return None


def occurrences(**params):
    q = urllib.parse.urlencode({"datasetKey": INAT_DATASET, "mediaType": "StillImage", **params})
    raw = fetch(f"https://api.gbif.org/v1/occurrence/search?{q}")
    return json.loads(raw) if raw else {}


def photo_of(o, kind):
    media = [m for m in o.get("media", []) if m.get("identifier")]
    if not media or not o.get("species") or not o.get("countryCode"):
        return None
    return {"set": kind, "url": media[0]["identifier"].replace("/original.", "/medium."), "country": o["countryCode"],
            "names": sorted({two(o.get(k)) for k in ("species", "scientificName", "acceptedScientificName")} - {""}),
            "key": o.get("speciesKey"), "genus": o.get("genus"), "family": o.get("family"), "order": o.get("order"), "class": o.get("class")}


def everyday(n, rnd):
    out, per_day = [], 4
    days = [FROM + timedelta(rnd.randrange((TO - FROM).days)) for _ in range(n // per_day * 3 // 2)]

    def one(day_seed):
        day, seed = day_seed
        r = random.Random(seed)
        # shallow offsets: GBIF gets very slow deep into a result list
        rows = occurrences(eventDate=day.isoformat(), limit=100, offset=r.randrange(5000)).get("results", [])
        r.shuffle(rows)
        return [p for p in (photo_of(o, "everyday") for o in rows) if p][:per_day]

    jobs = [(d, rnd.random()) for d in days]
    with ThreadPoolExecutor(6) as ex:
        for k in range(0, len(jobs), 30):  # in batches, to stop as soon as there are enough
            for got in ex.map(one, jobs[k:k + 30]):
                out += got
            print(f"  everyday: {len(out)}/{n} photos", flush=True)
            if len(out) >= n:
                break
    rnd.shuffle(out)
    return out[:n]


def one_each(names, n, kind, rnd):
    names = sorted(names)
    rnd.shuffle(names)

    def one(sci):
        for dates in ({"eventDate": f"{FROM},{TO}"}, {"year": 2026}):
            for o in occurrences(scientificName=sci, limit=20, **dates).get("results", []):
                p = photo_of(o, kind)
                if p and sci in p["names"]:
                    return p
        return None

    out = []
    with ThreadPoolExecutor(6) as ex:
        for k in range(0, len(names), 60):
            out += [p for p in ex.map(one, names[k:k + 60]) if p]
            print(f"  {kind}: {len(out)}/{n} photos", flush=True)
            if len(out) >= n or k > n * 3:
                break
    return out[:n]


def prepare():
    import build_species_data as b
    b.load_cache()
    app = json.loads((ROOT / "app/src/main/assets/species.json").read_text())["species"]
    known = [i for i, s in app.items() if "×" not in i and (s.get("rank") in SPECIES_RANKS or (s.get("rank") is None and len(i.split()) >= 2))]
    print(f"The app knows {len(known)} species. Asking iNaturalist for more…", flush=True)
    more = longer_list(b)
    b.save_cache()
    extra = sorted((n for n in more if n not in app), key=lambda n: -more[n][0])[: max(SIZES) - len(known)]
    print(f"{len(more)} species on iNaturalist's lists, taking {len(extra)} new ones "
          f"(the last has {more[extra[-1]][0]} observations)", flush=True)

    info = {}

    def look(name):
        if name in app:
            s = app[name]
            m = b.gbif_match(name) or {}
            return name, {k: s.get(k) for k in ("kingdom", "phylum", "class", "order", "family", "common", "countries", "group")} | {"key": m.get("key")}
        _, common, group, kingdom = more[name]
        m = b.gbif_match(name, kingdom) or {}
        return name, {k: m.get(k) for k in ("kingdom", "phylum", "class", "order", "family")} | {
            "common": common, "group": group, "key": m.get("key"), "countries": b.gbif_countries(m["key"]) if m.get("key") else None}

    ids = sorted(known) + extra  # extra stays most-observed first, so a shorter list is just a prefix
    with ThreadPoolExecutor(12) as ex:
        for k, (name, d) in enumerate(ex.map(look, ids)):
            info[name] = d
            if k % 1000 == 0:
                print(f"  looked up {k}/{len(ids)}", flush=True)
                b.save_cache()
    b.save_cache()

    rnd = random.Random(SEED)
    photos = everyday(int(os.environ.get("EVERYDAY", 600)), rnd)
    each = int(os.environ.get("EACH", 300))
    photos += one_each(known, each, "known", rnd)
    photos += one_each(extra[: SIZES[0] - len(known)], each, "new", rnd)
    WORK.mkdir(exist_ok=True)
    (WORK / "photos").mkdir(exist_ok=True)

    def save(p):
        raw = fetch(p["url"])
        try:
            from PIL import Image
            Image.open(io.BytesIO(raw)).convert("RGB")
        except Exception:  # noqa: BLE001
            return None
        return p, raw

    kept = []
    with ThreadPoolExecutor(8) as ex:
        for got in ex.map(save, photos):
            if got:
                (WORK / "photos" / f"{len(kept):04d}.jpg").write_bytes(got[1])
                kept.append(got[0])
    (WORK / "plan.json").write_text(json.dumps({"known": len(known), "ids": ids, "info": info, "photos": kept}))
    print("Photos:", Counter(p["set"] for p in kept))
    if min(Counter(p["set"] for p in kept).values(), default=0) < 50 or len({p["set"] for p in kept}) < 3:
        sys.exit("Too few photos to be useful")


# ------------------------------------------------------------------ models
def load(model):
    import open_clip
    import torch
    torch.set_num_threads(os.cpu_count() or 2)
    m, _, pre = open_clip.create_model_and_transforms(MODELS[model])
    m.eval()
    return torch, m, pre, open_clip.get_tokenizer(MODELS[model])


def text(model, shard, shards):
    from bioclip_export import NONE_PROMPTS, prompts
    plan = json.loads((WORK / "plan.json").read_text())
    torch, m, _, tok = load(model)
    rows = [prompts(i, plan["info"][i]) for i in plan["ids"][shard::shards]]

    def encode(texts):
        out = []
        with torch.no_grad():
            for k in range(0, len(texts), 256):
                t = m.encode_text(tok(texts[k:k + 256]))
                out.append((t / t.norm(dim=-1, keepdim=True)).numpy().astype(np.float16))
                if k % 5120 == 0:
                    print(f"  {k}/{len(texts)}", flush=True)
        return np.concatenate(out)

    np.savez(WORK / f"text-{model}-{shard}.npz", shards=shards, none=encode(NONE_PROMPTS), scale=float(m.logit_scale.exp()),
             params=sum(p.numel() for p in m.visual.parameters()), **{s: encode([r[s] for r in rows]) for s in STYLES})


def images(model, shard, shards):
    from PIL import Image
    n = len(json.loads((WORK / "plan.json").read_text())["photos"])
    torch, m, pre, _ = load(model)
    mine, embs, times = list(range(shard, n, shards)), [], []
    for i in mine:
        img = Image.open(WORK / "photos" / f"{i:04d}.jpg").convert("RGB")
        w, h = img.size
        crops = []
        for z in ZOOMS:
            s = max(1, int(min(w, h) * z))
            crops.append(pre(img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s))))
        t0 = time.time()
        with torch.no_grad():
            e = m.encode_image(torch.stack(crops))
            e = (e / e.norm(dim=-1, keepdim=True)).numpy()
        times.append(time.time() - t0)
        embs.append(e.astype(np.float32))
        if len(embs) % 25 == 0:
            print(f"  {len(embs)}/{len(mine)}, {np.median(times):.1f} s each", flush=True)
    np.savez(WORK / f"img-{model}-{shard}.npz", index=np.array(mine), emb=np.stack(embs), sec=np.median(times))


# ------------------------------------------------------------------ report
def decide(ranked, info, conf, lead):
    """Mirror of Classifier.identifySpecies: exact species, else the closest shared group, else nothing."""
    if not ranked:
        return "none", None
    top, rival = ranked[0], ranked[1][1] if len(ranked) > 1 else 0
    if top[1] >= conf and top[1] >= rival * lead:
        return "exact", top[0]
    for rank in ("genus", "family", "order", "class"):
        sums = defaultdict(float)
        for i, s in ranked:
            k = i.split()[0] if rank == "genus" else info[i].get(rank)
            if k:
                sums[k] += s
        if sums:
            taxon, total = max(sums.items(), key=lambda x: x[1])
            if total >= conf:
                return "group", taxon
    return "none", None


def report():
    plan = json.loads((WORK / "plan.json").read_text())
    ids, info, photos, known = plan["ids"], plan["info"], plan["photos"], plan["known"]
    by_key = defaultdict(set)
    for i in ids:
        if info[i].get("key"):
            by_key[str(info[i]["key"])].add(i)
    allowed = set(ids)
    truth = [({n for n in p["names"] if n in allowed} | by_key.get(str(p["key"]), set())) for p in photos]
    where = {name: k for k, name in enumerate(ids)}
    masks = {}

    def mask(country):
        if country not in masks:
            masks[country] = np.array([OTHER_COUNTRY if info[i].get("countries") and country not in info[i]["countries"] else 1.0 for i in ids])
        return masks[country]

    embs, texts, secs = {}, {}, {}
    for m in MODELS:
        slices = {int(f.stem.rsplit("-", 1)[1]): np.load(f) for f in WORK.glob(f"text-{m}-*.npz")}
        step = int(slices[0]["shards"])
        assert len(slices) == step, f"{m}: some descriptions are missing"
        texts[m] = {k: slices[0][k] for k in ("none", "scale", "params")}
        for style in STYLES:
            full = np.zeros((len(ids), slices[0][style].shape[1]), np.float16)
            for k, part in slices.items():
                full[k::step] = part[style]
            texts[m][style] = full
        parts = [np.load(f) for f in sorted(WORK.glob(f"img-{m}-*.npz"))]
        e = np.zeros((len(photos),) + parts[0]["emb"].shape[1:], np.float32)
        seen = np.zeros(len(photos), bool)
        for p in parts:
            e[p["index"]] = p["emb"]; seen[p["index"]] = True
        assert seen.all(), f"{m}: some photos weren't run"
        embs[m], secs[m] = e, float(np.median([p["sec"] for p in parts]))

    store = {}

    def ranked_for(m, style, size):
        """Per photo: ([species, score] without a country, the same with the photo's country)."""
        if (m, style, size) in store:
            return store[m, style, size]
        n = known if size == "now" else size
        mat = np.concatenate([texts[m][style][:n], texts[m]["none"]]).astype(np.float32)
        scale, out = float(texts[m]["scale"]), []
        for k, p in enumerate(photos):
            lg = scale * (embs[m][k] @ mat.T)
            q = np.exp(lg - lg.max(axis=1, keepdims=True))
            probs = (q / q.sum(axis=1, keepdims=True)).mean(axis=0)
            pair = []
            for w in (None, mask(p["country"])[:n]):
                v = probs.copy()
                if w is not None:
                    v[:n] *= w; v /= v.sum()
                best = [(ids[i], float(v[i])) for i in np.argsort(-v)[:30] if i < n]
                pair.append([(i, s) for i, s in best if s >= best[0][1] * CUTOFF][:6] if best else [])
            out.append(pair)
        store[m, style, size] = out
        return out

    def tally(rows, which, kind=None, conf=MIN_CONFIDENCE, lead=MIN_LEAD, detail=None):
        c, top1, top3, n = Counter(), 0, 0, 0
        for k, p in enumerate(photos):
            if kind and p["set"] != kind:
                continue
            r = rows[k][which]
            n += 1
            top1 += bool(r) and r[0][0] in truth[k]
            top3 += any(i in truth[k] for i, _ in r[:3])
            what, ans = decide(r, info, conf, lead)
            if what == "exact":
                res = "right" if ans in truth[k] else "wrong"
            elif what == "group":
                res = "group" if ans in {p["genus"], p["family"], p["order"], p["class"]} | {x.split()[0] for x in p["names"]} else "wrong"
            else:
                res = "unsure"
            c[res] += 1
            if detail is not None:
                detail.append((k, res, ans))
        return {x: 100 * c[x] / max(1, n) for x in ("right", "group", "unsure", "wrong")} | {"top1": 100 * top1 / max(1, n), "top3": 100 * top3 / max(1, n), "n": n}

    head = ["| {} | Exact | Right group | Not sure | Wrong | Best guess right | In top 3 |", "|---|---|---|---|---|---|---|"]

    def line(label, t):
        return f"| {label} | {t['right']:.0f}% | {t['group']:.0f}% | {t['unsure']:.0f}% | {t['wrong']:.0f}% | {t['top1']:.0f}% | {t['top3']:.0f}% |"

    sizes = ["now"] + SIZES
    size_name = lambda s: f"{known:,} species" if s == "now" else f"{s:,} species"  # noqa: E731
    counts = Counter(p["set"] for p in photos)
    L = ["## Model and species-list comparison", "",
         f"{len(photos)} expert-verified photos, taken {FROM} to {TO} where possible: " + ", ".join(f"{v} {k}" for k, v in counts.items()) + ".", ""]
    ev = [k for k, p in enumerate(photos) if p["set"] == "everyday"]
    for s in sizes:
        n = known if s == "now" else s
        L.append(f"- {size_name(s)}: covers {100 * np.mean([any(where[t] < n for t in truth[k]) for k in ev]):.0f}% of everyday photos")
    L.append("")
    for kind, title in (("everyday", "Everyday photos"), ("known", "Species the app already knows"), ("new", "Species only the longer list has")):
        for which, hint in ((0, "no country"), (1, "country picked")):
            L += [f"### {title}, {hint} ({counts[kind]} photos)", "", head[0].format("Setup"), head[1]]
            for m in MODELS:
                for s in sizes:
                    L.append(line(f"{NAMES[m]}, {size_name(s)}", tally(ranked_for(m, "mixed", s), which, kind)))
            L.append("")
    L += ["### Wording of the species descriptions (everyday photos, no country, 20,000 species)", "", head[0].format("Setup"), head[1]]
    for m in MODELS:
        for st in STYLES:
            L.append(line(f"{NAMES[m]}, {st}", tally(ranked_for(m, st, SIZES[0]), 0, "everyday")))
    L += ["", "### Confidence settings (everyday photos, no country, 20,000 species)", "", head[0].format("Setup"), head[1]]
    for m in MODELS:
        for conf in (0.3, 0.4, 0.5, 0.6):
            for lead in (1.2, 1.6, 2.5):
                L.append(line(f"{NAMES[m]}, confidence {conf}, lead {lead}", tally(ranked_for(m, "mixed", SIZES[0]), 0, "everyday", conf, lead)))
    L += ["", "### By group (everyday photos, no country, 20,000 species, exact)", "", "| Group | Photos | " + " | ".join(NAMES[m] for m in MODELS) + " |", "|---|---|---|---|"]
    det = {}
    for m in MODELS:
        det[m] = []
        tally(ranked_for(m, "mixed", SIZES[0]), 0, "everyday", detail=det[m])
    groups = defaultdict(list)
    for j, (k, _, _) in enumerate(det["v2"]):
        groups[photos[k]["class"] or "?"].append(j)
    for g, js in sorted(groups.items(), key=lambda x: -len(x[1]))[:12]:
        L.append(f"| {g} | {len(js)} | " + " | ".join(f"{100 * np.mean([det[m][j][1] == 'right' for j in js]):.0f}%" for m in MODELS) + " |")
    better = sum(a[1] != "right" and b[1] == "right" for a, b in zip(det["v2"], det["v2.5"]))
    worse = sum(a[1] == "right" and b[1] != "right" for a, b in zip(det["v2"], det["v2.5"]))
    L += ["", f"Photo by photo, BioCLIP 2.5 newly gets {better} right and loses {worse}.", "", "### Size and speed", ""]
    for m in MODELS:
        L.append(f"- {NAMES[m]}: image model {int(texts[m]['params']) / 1e6:.0f}M parameters (about as many MB on the phone), {secs[m]:.1f} s per photo on the test machine")
    md = "\n".join(L) + "\n"
    (ROOT / "compare.md").write_text(md)
    print(md)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(md)


if __name__ == "__main__":
    stage, *rest = sys.argv[1:]
    {"prepare": prepare, "report": report,
     "text": lambda m, a, b: text(m, int(a), int(b)),
     "images": lambda m, a, b: images(m, int(a), int(b))}[stage](*rest)
