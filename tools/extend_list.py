#!/usr/bin/env python3
"""Try an even longer species list with the model the app uses. Doesn't change the app.

  lookup <size>            the next most-observed species, with family and countries -> compare/longer.json
  text <shard> <shards> [v2]  describe the new ones with BioCLIP 2.5, or BioCLIP 2   -> compare/more-[v2-]<shard>.npz
  report                   score the current and longer lists on the test photos     -> compare/extend.md

Needs the photos and results of a "Compare models" run in compare/ (.github/workflows/extend.yml).
"""
import json
import os
import sys
import time
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_models as c  # noqa: E402

LONGER = c.WORK / "longer.json"
# iNaturalist files these under plain "animals"; the rest of those (jellyfish, starfish, worms…) are "other"
OTHER_GROUPS = {"Elasmobranchii": "fish", "Holocephali": "fish", "Malacostraca": "crustacean", "Thecostraca": "crustacean",
                "Branchiopoda": "crustacean", "Copepoda": "crustacean", "Ostracoda": "crustacean"}
MIN_SEEN = 100  # iNaturalist's own model also wants about this many photos of a species


def candidates(b, have):
    """Most-observed species, asked for order by order: each question stops at 10,000 answers."""
    api = "https://api.inaturalist.org/v1"
    out, capped = {}, []

    def ask(query, group, kingdom):
        for page in range(1, 21):
            d = b.get_json(f"{api}/observations/species_counts?quality_grade=research&{query}&per_page=500&page={page}&locale=en")
            time.sleep(1.0)
            rows = (d or {}).get("results", [])
            for r in rows:
                t = r.get("taxon") or {}
                name = t.get("name") or ""
                if t.get("rank") == "species" and "×" not in name and len(name.split()) == 2 and name not in have and (r.get("count") or 0) >= MIN_SEEN:
                    out[name] = (r["count"], t.get("preferred_common_name"), group, kingdom)
            if len(rows) < 500 or (rows[-1].get("count") or 0) < MIN_SEEN:
                return False
        return True

    for iconic, (group, kingdom) in b.ICONIC.items():
        if ask(f"iconic_taxa={iconic}", group, kingdom):
            capped.append((iconic, group, kingdom))
    for iconic, group, kingdom in capped:
        top = b.get_json(f"{api}/taxa?q={iconic}&is_active=true&per_page=30")
        root = next((t["id"] for t in (top or {}).get("results", []) if t.get("name") == iconic), None)
        assert root, f"no taxon number for {iconic}"
        orders = []
        for page in (1, 2, 3):
            d = b.get_json(f"{api}/taxa?taxon_id={root}&rank=order&is_active=true&per_page=200&page={page}")
            time.sleep(1.0)
            rows = (d or {}).get("results", [])
            orders += [t["id"] for t in rows if (t.get("observations_count") or 0) >= MIN_SEEN]
            if len(rows) < 200:
                break
        before = len(out)
        full = [o for o in orders if ask(f"taxon_id={o}", group, kingdom)]
        for o in full:  # more than 10,000 answers in one order: family by family
            for page in range(1, 6):
                d = b.get_json(f"{api}/taxa?taxon_id={o}&rank=family&is_active=true&per_page=200&page={page}")
                time.sleep(1.0)
                rows = (d or {}).get("results", [])
                for t in rows:
                    if (t.get("observations_count") or 0) >= MIN_SEEN:
                        ask(f"taxon_id={t['id']}", group, kingdom)
                if len(rows) < 200:
                    break
        print(f"  {iconic}: {len(orders)} orders, {len(out) - before} more species, {len(full)} orders hit the limit", flush=True)
    return out


def lookup(size):
    import build_species_data as b
    b.load_cache()
    plan = json.loads((c.WORK / "plan.json").read_text())
    more = candidates(b, set(plan["ids"]))
    b.save_cache()
    names = sorted(more, key=lambda n: (-more[n][0], n))[: int(size) - len(plan["ids"])]
    print(f"{len(more)} more species with {MIN_SEEN}+ observations; taking {len(names)}, the last with {more[names[-1]][0]}", flush=True)
    info = {}

    def one(name):
        n, common, group, kingdom = more[name]
        m = b.gbif_match(name, kingdom) or {}
        group = group or OTHER_GROUPS.get(m.get("class"), "other")
        return name, {k: m.get(k) for k in ("kingdom", "phylum", "class", "order", "family")} | {
            "common": common, "group": group, "key": m.get("key"), "seen": n, "countries": b.gbif_countries(m["key"]) if m.get("key") else None}

    with ThreadPoolExecutor(12) as ex:
        for k, (name, d) in enumerate(ex.map(one, names)):
            info[name] = d
            if k % 1000 == 0:
                print(f"  looked up {k}/{len(names)}", flush=True)
                b.save_cache()
    b.save_cache()
    print("By group:", Counter(i["group"] for i in info.values()).most_common())
    LONGER.write_text(json.dumps({"ids": names, "info": info}))


def text(shard, shards, model="v2.5"):
    from bioclip_export import prompts
    from model_pack import TUNED
    style = TUNED[model][0]
    more = json.loads(LONGER.read_text())
    rows = [prompts(i, more["info"][i])[style] for i in more["ids"][int(shard)::int(shards)]]
    torch, m, _, tok = c.load(model)
    out = []
    with torch.no_grad():
        for k in range(0, len(rows), 256):
            t = m.encode_text(tok(rows[k:k + 256]))
            out.append((t / t.norm(dim=-1, keepdim=True)).numpy().astype(np.float16))
    np.savez(c.WORK / f"more-{'v2-' if model == 'v2' else ''}{shard}.npz", shards=int(shards), **{style: np.concatenate(out)})


def report():
    import model_pack as mp
    plan, more = mp.plan(), json.loads(LONGER.read_text())
    style, soft, conf0, lead0 = mp.TUNED["v2.5"]
    full, none, scale = mp.texts("v2.5", style)
    parts = {int(f.stem.split("-")[1]): np.load(f) for f in c.WORK.glob("more-[0-9]*.npz")}
    step = int(parts[0]["shards"])
    assert len(parts) == step
    extra = np.zeros((len(more["ids"]), full.shape[1]), np.float16)
    for k, p in parts.items():
        extra[k::step] = p[style]
    ids, info, photos = plan["ids"] + more["ids"], plan["info"] | more["info"], plan["photos"]
    mat = np.concatenate([full, extra]).astype(np.float32)
    none = none.astype(np.float32)
    emb = mp.photo_embeddings("v2.5")
    now, where, by_key = len(plan["ids"]), {i: k for k, i in enumerate(ids)}, defaultdict(set)
    for i in ids:
        if info[i].get("key"):
            by_key[str(info[i]["key"])].add(i)
    truth = [{x for x in q["names"] if x in where} | by_key.get(str(q["key"]), set()) for q in photos]
    masks, L = {}, []

    def mask(country):
        if country not in masks:
            masks[country] = np.array([c.OTHER_COUNTRY if info[i].get("countries") and country not in info[i]["countries"] else 1.0 for i in ids])
        return masks[country]

    sizes = [now] + [s for s in (40000,) if now < s < len(ids)] + [len(ids)]
    ranked = {}
    for k, q in enumerate(photos):
        sim, sn = scale * soft * (emb[k] @ mat.T), scale * soft * (emb[k] @ none.T)
        for n in sizes:
            lg = np.concatenate([sim[:, :n], sn], axis=1)
            e = np.exp(lg - lg.max(axis=1, keepdims=True))
            probs = (e / e.sum(axis=1, keepdims=True)).mean(axis=0)
            for hint in (0, 1):
                v = probs.copy()
                if hint:
                    v[:n] *= mask(q["country"])[:n]
                    v /= v.sum()
                best = [(ids[i], float(v[i])) for i in np.argsort(-v)[:30] if i < n]
                ranked[k, n, hint] = [(i, s) for i, s in best if s >= best[0][1] * c.CUTOFF][:6] if best else []

    def result(k, n, hint, conf, lead):
        what, ans = c.decide(ranked[k, n, hint], info, conf, lead)
        q = photos[k]
        if what == "exact":
            return "right" if ans in truth[k] else "wrong"
        if what == "group":
            return "group" if ans in {q["genus"], q["family"], q["order"], q["class"]} | {x.split()[0] for x in q["names"]} else "wrong"
        return "unsure"

    def line(label, ks, n, hints, conf=conf0, lead=lead0):
        t = Counter(result(k, n, h, conf, lead) for k in ks for h in hints)
        m = max(1, sum(t.values()))
        return f"| {label} | " + " | ".join(f"{100 * t[x] / m:.1f}%" for x in ("right", "group", "unsure", "wrong")) + " |"

    head = ["| Setup | Exact | Right group | Not sure | Wrong |", "|---|---|---|---|---|"]
    sets = {s: [k for k, q in enumerate(photos) if q["set"] == s] for s in ("everyday", "known", "new")}
    L += [f"## Longer species list: {now:,} to {len(ids):,}", ""]
    for n in sizes:
        L.append(f"- {n:,} species cover {100 * np.mean([any(where[t] < n for t in truth[k]) for k in sets['everyday']]):.1f}% of everyday photos")
    added = [k for k in sets["everyday"] if truth[k] and all(where[t] >= now for t in truth[k])]
    never = [k for k in sets["everyday"] if not truth[k]]
    groups = {"Everyday photos": sets["everyday"], "Everyday photos of newly added species": added, "Everyday photos of species still missing": never,
              "Random species from the first 10,600": sets["known"], "Random species from 10,600 to 20,000": sets["new"]}
    for title, ks in groups.items():
        for hints, how in (((0,), "no country"), ((1,), "country picked")):
            L += ["", f"### {title}, {how} ({len(ks)})", ""] + head + [line(f"{n:,}", ks, n, hints) for n in sizes]
    L += ["", "### Caution settings, everyday photos, with and without a country averaged", ""] + head
    for n in sizes:
        for conf in (0.4, 0.45, 0.5, 0.55, 0.6):
            for lead in (1.6, 2.5):
                L.append(line(f"{n:,}, confidence {conf}, lead {lead}", sets["everyday"], n, (0, 1), conf, lead))
    a = [[result(k, n, h, conf0, lead0) == "right" for k in sets["everyday"] for h in (0, 1)] for n in (sizes[0], sizes[-1])]
    L += ["", f"Answer by answer, the longest list gains {sum(y and not x for x, y in zip(*a))} right and loses {sum(x and not y for x, y in zip(*a))}, out of {len(a[0])}."]
    md = "\n".join(L) + "\n"
    (c.WORK / "extend.md").write_text(md)
    print(md)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(md)


if __name__ == "__main__":
    stage, *rest = sys.argv[1:]
    {"lookup": lookup, "text": text, "report": report}[stage](*rest)
