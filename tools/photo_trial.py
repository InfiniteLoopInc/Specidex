#!/usr/bin/env python3
"""Would teaching the app with real photos of each species help? A trial on insects. Doesn't change the app.

  pick                      choose teaching and test photos from iNaturalist's open data  -> trial/plan.json
  embed <shard> <shards>    turn one share of them into fingerprints with the app's model -> trial/emb-<shard>.npz
  report                    score today's app and several ways of teaching it             -> trial/trial.md

Test photos were taken after the model was trained, and after every teaching photo; nobody's photo of a
species is used both to teach and to test it. Settings are chosen on half of the test photos and the
results are given for the other half. Photos are only read here: none are kept or put in the app.
Needs species_list.json and the bioclip-2.5 files of the "models" release in trial/ (.github/workflows/photo_trial.yml).
"""
import io
import json
import os
import random
import subprocess
import sys
import time
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_models as c  # noqa: E402

T = c.ROOT / "trial"
OPEN_DATA = "https://inaturalist-open-data.s3.amazonaws.com"
INSECTA = "47158"
TEST_FROM = "2026-07-01"
TEACH = int(os.environ.get("TEACH", 10))  # photos per species
SPARE = 2 * TEACH                         # some have no usable photo in the open data
EVERYDAY, EACH = int(os.environ.get("EVERYDAY", 1500)), int(os.environ.get("EACH", 1500))
TEACH_ZOOMS = [1.0, 0.6]
MINUTES = float(os.environ.get("MINUTES", 300))
SEED = 23


def say(line=""):
    print(line, flush=True)


# ------------------------------------------------------------------ pick
def table(name):
    """Rows of one of the open data tables, read as it downloads (they're tens of GB)."""
    p = subprocess.Popen(f"set -o pipefail; curl -sSf --retry 5 {OPEN_DATA}/{name}.csv.gz | (pigz -dc || gzip -dc)", shell=True,
                         executable="/bin/bash", stdout=subprocess.PIPE, text=True, bufsize=1 << 22, encoding="utf-8", errors="replace")
    head = next(p.stdout).rstrip("\n").split("\t")
    say(f"{name}: {head}")
    yield {k: i for i, k in enumerate(head)}
    n = 0
    for row in p.stdout:
        n += 1
        if n % 50_000_000 == 0:
            say(f"  {name}: {n:,} rows")
        yield row.rstrip("\n").split("\t")
    if p.wait() != 0:
        sys.exit(f"{name} stopped early after {n:,} rows")
    say(f"  {name}: {n:,} rows in all")


def pick():
    listed = json.loads((T / "species_list.json").read_text())
    insects = [i for i in listed["ids"] if listed["info"][i].get("class") == "Insecta"]
    names = {c.two(i): i for i in insects if "×" not in i}
    say(f"{len(insects):,} insects in the app's list")

    rows = table("taxa")
    k = next(rows)
    name_of, parents, species_taxon, below = {}, {}, {}, {}
    for r in rows:
        chain = r[k["ancestry"]].split("/") if r[k["ancestry"]] else []
        if INSECTA not in chain:
            if len(chain) <= 6 or r[k["taxon_id"]] == INSECTA:
                name_of[r[k["taxon_id"]]] = r[k["name"]]
            continue
        t = r[k["taxon_id"]]
        name_of[t] = r[k["name"]]
        parents[t] = chain
        if r[k["rank"]] == "species":
            species_taxon[t] = r[k["name"]]
    for t, chain in parents.items():  # a subspecies counts for its species
        s = t if t in species_taxon else next((p for p in reversed(chain) if p in species_taxon), None)
        if s:
            below[t] = s
    app = {t: names[n] for t, n in species_taxon.items() if n in names}
    say(f"{len(set(app.values())):,} of them found by name on iNaturalist")

    rnd = random.Random(SEED)
    teach, seen = defaultdict(list), Counter()      # species -> [(random, observation, observer)]
    fresh, fresh_seen = defaultdict(list), Counter()
    everyday, n_everyday = [], 0
    pool = EVERYDAY * 3
    rows = table("observations")
    k = next(rows)
    iu, io_, ila, ilo, it, iq, idt = (k[x] for x in ("observation_uuid", "observer_id", "latitude", "longitude", "taxon_id", "quality_grade", "observed_on"))
    for r in rows:
        if len(r) <= idt or r[iq] != "research" or r[it] not in below:
            continue
        s = below[r[it]]
        if r[idt] >= TEST_FROM:
            o = (r[iu], r[io_], s, r[ila], r[ilo])
            n_everyday += 1
            if len(everyday) < pool:
                everyday.append(o)
            elif (j := rnd.randrange(n_everyday)) < pool:
                everyday[j] = o
            if s in app:
                fresh_seen[s] += 1
                if len(fresh[s]) < 3:
                    fresh[s].append(o)
                elif (j := rnd.randrange(fresh_seen[s])) < 3:
                    fresh[s][j] = o
        elif s in app and r[idt]:
            seen[s] += 1
            mine = teach[s]
            if len(mine) < SPARE:
                mine.append((r[iu], r[io_]))
            elif (j := rnd.randrange(seen[s])) < SPARE:
                mine[j] = (r[iu], r[io_])
    say(f"{n_everyday:,} insect observations since {TEST_FROM}; teaching observations for {len(teach):,} species")

    rnd.shuffle(everyday)
    chosen = sorted(fresh)
    rnd.shuffle(chosen)
    chosen = chosen[: EACH * 2]
    wanted = {o[0] for o in everyday} | {o[0] for s in chosen for o in fresh[s]} | {o[0] for v in teach.values() for o in v}
    photo = {}
    rows = table("photos")
    k = next(rows)
    pp, pu, pe, px = (k[x] for x in ("photo_id", "observation_uuid", "extension", "position"))
    for r in rows:
        if len(r) > px and r[pu] in wanted and r[px] == "0":
            photo[r[pu]] = (r[pp], r[pe])
    say(f"{len(photo):,} of {len(wanted):,} chosen observations have a photo in the open data")

    tests, used = [], set()

    def add(o, kind):
        if o[0] in photo and o[0] not in used:
            used.add(o[0])
            chain = parents[o[2]]
            tests.append({"set": kind, "photo": photo[o[0]], "observer": o[1], "taxon": o[2], "species": species_taxon[o[2]], "answer": app.get(o[2]),
                          "above": [name_of[p] for p in chain if p in name_of], "at": [o[3], o[4]], "seen": seen[o[2]]})
            return True
        return False

    people, got = Counter(), 0
    for o in everyday:
        if got < EVERYDAY and people[o[1]] < 2 and add(o, "everyday"):
            people[o[1]] += 1
            got += 1
    got = 0
    for s in chosen:
        if got < EACH and any(add(o, "each") for o in fresh[s]):
            got += 1
    import reverse_geocoder
    spots = [(float(t["at"][0]), float(t["at"][1])) if t["at"][0] and t["at"][1] else None for t in tests]
    where = iter(reverse_geocoder.search([s for s in spots if s]))
    for t, s in zip(tests, spots):
        t["country"] = next(where)["cc"] if s else None
        del t["at"]
    testers = defaultdict(set)
    for t in tests:
        testers[t["taxon"]].add(t["observer"])
    refs = []
    for t, obs in teach.items():
        rnd.shuffle(obs)
        people, n = set(testers[t]), 0
        for u, person in obs:
            if n < TEACH and u in photo and person not in people:
                people.add(person)
                refs.append((n, app[t], *photo[u]))
                n += 1
    refs.sort(key=lambda r: (r[0], r[1]))  # everyone's first photo, then second…: running out of time costs all species alike
    per = Counter(r[1] for r in refs)
    say(f"{len(refs):,} teaching photos for {len(per):,} species ({sum(v >= TEACH for v in per.values()):,} have all {TEACH})")
    say(f"Test photos: {Counter(t['set'] for t in tests)}; everyday ones of species in the list: "
        f"{100 * np.mean([t['answer'] is not None for t in tests if t['set'] == 'everyday']):.0f}%")
    (T / "plan.json").write_text(json.dumps({"insects": insects, "refs": refs, "tests": tests}))
    if len(per) < 5000 or len(tests) < 0.8 * (EVERYDAY + EACH):
        sys.exit("Too few photos to be useful")


# ------------------------------------------------------------------ embed
def embed(shard, shards):
    import onnxruntime as ort
    from PIL import Image
    from model_pack import MEAN, STD
    plan = json.loads((T / "plan.json").read_text())
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = os.cpu_count()
    model = ort.InferenceSession(str(T / "bioclip-2.5_int8.onnx"), opts, providers=["CPUExecutionProvider"])
    mean, std = np.array(MEAN, np.float32), np.array(STD, np.float32)
    jobs = [("test", i, *t["photo"]) for i, t in enumerate(plan["tests"])][shard::shards]
    jobs += [("ref", i, r[2], r[3]) for i, r in enumerate(plan["refs"])][shard::shards]
    start = time.time()

    def get(job):
        kind, i, photo, ext = job
        raw = c.fetch(f"{OPEN_DATA}/photos/{photo}/medium.{ext}")
        try:
            img = Image.open(io.BytesIO(raw)).convert("RGB")
        except Exception:  # noqa: BLE001
            return kind, i, None
        w, h = img.size
        out = []
        for z in (c.ZOOMS if kind == "test" else TEACH_ZOOMS):
            s = max(1, int(min(w, h) * z))
            x = img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s)).resize((224, 224), Image.BICUBIC)
            out.append(((np.asarray(x, np.float32) / 255 - mean) / std).transpose(2, 0, 1)[None])
        return kind, i, out

    got = {"test": ([], []), "ref": ([], [])}
    missing = done = 0
    with ThreadPoolExecutor(8) as ex:
        for k in range(0, len(jobs), 64):
            if (time.time() - start) / 60 > MINUTES:
                say(f"Out of time after {k:,} of {len(jobs):,} photos")
                break
            for kind, i, crops in ex.map(get, jobs[k:k + 64]):
                if crops is None:
                    missing += 1
                    continue
                got[kind][0].append(i)
                got[kind][1].append(np.concatenate([model.run(None, {"pixels": x})[0] for x in crops]).astype(np.float16))
                done += 1
            if k % 640 == 0:
                say(f"  {done:,}/{len(jobs):,} photos, {(time.time() - start) / max(1, done):.2f} s each, {missing} missing")
    say(f"{done:,} photos done, {missing} missing")
    np.savez(T / f"emb-{shard}.npz", shards=shards, **{f"{k}_{w}": np.array(v[j]) for k, v in got.items() for j, w in enumerate(("index", "emb"))})


# ------------------------------------------------------------------ report
def report():
    plan, listed = json.loads((T / "plan.json").read_text()), json.loads((T / "species_list.json").read_text())
    info, tests = listed["info"], plan["tests"]
    meta = json.loads((T / "bioclip-2.5_meta.json").read_text())
    dim, scale = meta["dim"], meta["logit_scale"]
    every = np.fromfile(T / "bioclip-2.5_text_f16.bin", "<f2").reshape(-1, dim).astype(np.float32)
    row = {i: k for k, i in enumerate(meta["ids"])}
    ids = plan["insects"]
    n = len(ids)
    text = every[[row[i] for i in ids]]
    files = sorted(T.glob("emb-*.npz"))
    data = [np.load(f) for f in files]
    assert len(data) == int(data[0]["shards"]), "some shares are missing"

    def gather(kind):
        idx = np.concatenate([d[f"{kind}_index"] for d in data if len(d[f"{kind}_index"])])
        emb = np.concatenate([d[f"{kind}_emb"] for d in data if len(d[f"{kind}_index"])]).astype(np.float32)
        order = np.argsort(idx)
        return idx[order], emb[order]

    ti, te = gather("test")
    ri, re_ = gather("ref")
    tests = [tests[i] for i in ti]
    where = {i: k for k, i in enumerate(ids)}
    label = np.array([where[plan["refs"][i][1]] for i in ri])
    say(f"{len(tests)} test photos, {len(ri):,} teaching photos of {len(set(label)):,} species")
    photo = re_.mean(axis=1)
    photo /= np.linalg.norm(photo, axis=1, keepdims=True)

    # Average photo of each species. Few photos: lean on the genus, which leans on the family, then the order.
    count = np.bincount(label, minlength=n).astype(np.float32)
    total = np.zeros((n, dim), np.float32)
    np.add.at(total, label, photo)
    overall = photo.mean(axis=0)
    prior = np.tile(overall, (n, 1))
    for level in (lambda i: info[i].get("order"), lambda i: info[i].get("family"), lambda i: i.split()[0]):
        groups = defaultdict(list)
        for k, i in enumerate(ids):
            groups[level(i)].append(k)
        for g, ks in groups.items():
            have = [k for k in ks if count[k]]
            if g and have:
                means = total[have] / count[have][:, None]
                prior[ks] = (means.sum(axis=0) + 2 * prior[ks[0]]) / (len(have) + 2)
    lean = 1.0
    average = (total + lean * prior) / (count[:, None] + lean)

    # What varies between photos of one species (light, angle, background) matters less than what varies between species.
    many = count[label] >= 3
    spread = photo[many] - (total / np.maximum(count, 1)[:, None])[label[many]]
    cov = spread.T @ spread / max(1, many.sum() - len(set(label[many])))

    img = te / np.linalg.norm(te, axis=2, keepdims=True)
    flat = img.reshape(-1, dim)
    S_text = scale * (flat @ text.T)
    S_all = scale * (flat @ every.T)  # today's app exactly: every species in the list, plus "not a living thing"
    none = np.array([k for k, i in enumerate(meta["ids"]) if i.startswith("_none:")])
    centred = average - overall
    cos = (flat - overall) @ (centred / np.maximum(np.linalg.norm(centred, axis=1, keepdims=True), 1e-6)).T
    ways = {"average photo": cos * 20}
    typical = {"average photo": np.zeros((len(flat), 1), np.float32)}  # how well a photo fits "some insect": the bar for "not a living thing"
    for ridge in (0.3, 1.0):
        inv = np.linalg.inv(cov + ridge * np.trace(cov) / dim * np.eye(dim, dtype=np.float32)).astype(np.float32)
        w = average @ inv
        ways[f"weighted average ({ridge})"] = flat @ w.T - 0.5 * (w * average).sum(axis=1)
        typical[f"weighted average ({ridge})"] = (flat @ (inv @ overall) - 0.5 * overall @ inv @ overall)[:, None]
    near = np.full((len(flat), n), -1.0, np.float32)
    for k in range(0, len(label), 20000):
        sim = flat @ photo[k:k + 20000].T
        np.maximum.at(near.T, label[k:k + 20000], sim.T)
    near = np.where(count[None] > 0, near, (flat @ average.T) * 0.95)
    ways["closest single photo (100+ MB extra)"] = near * 40
    typical["closest single photo (100+ MB extra)"] = (flat @ overall)[:, None] * 40

    masks = {}

    def mask(country, names):
        key = (country, len(names))
        if key not in masks:
            masks[key] = np.array([c.OTHER_COUNTRY if country and i in info and info[i].get("countries") and country not in info[i]["countries"] else 1.0 for i in names], np.float32)
        return masks[key]

    def answers(logits, names, soft):
        """For each test photo, without and with a country: what the app would say, and its best guess."""
        out = []
        real = np.array([not i.startswith("_none:") for i in names])
        for k, t in enumerate(tests):
            lg = logits[3 * k:3 * k + 3] * soft
            e = np.exp(lg - lg.max(axis=1, keepdims=True))
            probs = (e / e.sum(axis=1, keepdims=True)).mean(axis=0)
            for hint in (0, 1):
                v = probs * mask(t["country"], names) if hint else probs
                v = v / v.sum()
                top = np.argpartition(-v, 30)[:30]
                best = [(names[i], float(v[i])) for i in top[np.argsort(-v[top])] if real[i]]
                best = [(i, s) for i, s in best if s >= best[0][1] * c.CUTOFF][:6] if best else []
                what, ans = c.decide(best, info, meta["min_confidence"], meta["min_lead"])
                if what == "exact":
                    res = "right" if ans == t["answer"] else "wrong"
                elif what == "group":
                    res = "group" if ans in t["above"] or ans == t["species"].split()[0] else "wrong"
                else:
                    res = "unsure"
                out.append((res, bool(best) and best[0][0] == t["answer"]))
        return out

    rnd = random.Random(SEED)
    half = [rnd.random() < 0.5 for _ in tests]
    sets = {(s, d): [2 * k + h for k, t in enumerate(tests) if t["set"] == s and half[k] == d for h in (0, 1)] for s in ("everyday", "each") for d in (True, False)}

    def rate(ans, ks):
        t = Counter(ans[k][0] for k in ks)
        return {x: 100 * t[x] / max(1, len(ks)) for x in ("right", "group", "unsure", "wrong")} | {"best": 100 * np.mean([ans[k][1] for k in ks])}

    head = ["| Setup | Exact | Right group | Not sure | Wrong | Best guess right |", "|---|---|---|---|---|---|"]

    def line(name, r):
        return f"| {name} | " + " | ".join(f"{r[x]:.1f}%" for x in ("right", "group", "unsure", "wrong", "best")) + " |"

    today = answers(S_all, meta["ids"], 1.0)
    names = ids + [meta["ids"][k] for k in none]
    S_none = S_all[:, none]
    base = answers(np.concatenate([S_text, S_none], axis=1), names, 1.0)
    limit = rate(base, sets["everyday", True])["wrong"]
    L = ["## Teaching the app with photos: insect trial", "",
         f"{len(ri):,} teaching photos of {len(set(label)):,} insects (of {n:,} in the list). {len(tests):,} test photos taken since {TEST_FROM}, not used for teaching.",
         "Half of the test photos chose the settings; every table below except the last uses the other half, with and without a country averaged.", ""]
    picked, trials = {}, []
    for way, S in ways.items():
        found = []
        bar = typical[way] + (S.max(axis=1, keepdims=True) - typical[way]).mean()
        for weight in ((0.03, 0.06, 0.12, 0.25, 0.5) if way.startswith("weighted") else (0.5, 1.0, 1.5, 2.0, 3.0, 5.0)):
            mixed = np.concatenate([S_text + weight * S, S_none + weight * bar], axis=1)
            for soft in (0.2, 0.35, 0.5, 0.7, 1.0):
                a = answers(mixed, names, soft)
                r = rate(a, sets["everyday", True])
                e = rate(a, sets["each", True])
                trials.append(line(f"{way}, weight {weight}, softness {soft}", r))
                ok = r["wrong"] <= limit  # never more wrong answers than today
                found.append((ok, (r["right"] + e["right"]) / 2 if ok else -r["wrong"], weight, soft, a))
                say(trials[-1])
        picked[way] = max(found, key=lambda x: x[:2])
    for s, title in (("everyday", "Everyday insect photos"), ("each", "One photo each of random insects, mostly uncommon")):
        ks = sets[s, False]
        L += [f"### {title} ({len(ks) // 2})", ""] + head + [line("Today's app", rate(today, ks)), line("Today's app, insects only", rate(base, ks))]
        L += [line(f"{w} (weight {p[2]}, softness {p[3]})", rate(p[4], ks)) for w, p in picked.items()] + [""]
        for w, p in picked.items():
            gain = sum(p[4][k][0] == "right" != base[k][0] for k in ks)
            lose = sum(base[k][0] == "right" != p[4][k][0] for k in ks)
            L.append(f"- {w}: {gain} answers newly exact, {lose} no longer exact, out of {len(ks)}")
        L.append("")
    best = max(list(picked)[:-1], key=lambda w: picked[w][:2])
    for title, key in (("order", lambda t: next((x for x in t["above"] if x in ("Lepidoptera", "Coleoptera", "Hymenoptera", "Diptera", "Hemiptera", "Odonata", "Orthoptera")), "other")),
                       ("how often the species is seen", lambda t: "not in the app" if not t["answer"] else "under 300" if t["seen"] < 300 else "300 to 3,000" if t["seen"] < 3000 else "over 3,000")):
        L += [f"### By {title}: exact / wrong, today's app (insects only) and {best}", "", "| | Photos | Today | Taught |", "|---|---|---|---|"]
        groups = defaultdict(list)
        for k, t in enumerate(tests):
            if not half[k]:
                groups[key(t)] += [2 * k, 2 * k + 1]
        for g, ks in sorted(groups.items(), key=lambda x: -len(x[1])):
            a, b = rate(base, ks), rate(picked[best][4], ks)
            L.append(f"| {g} | {len(ks) // 2} | {a['right']:.0f}% / {a['wrong']:.0f}% | {b['right']:.0f}% / {b['wrong']:.0f}% |")
        L.append("")
    L += ["### Every setting tried, on the half that chose them (everyday)", ""] + head + [line("Today's app, insects only", rate(base, sets["everyday", True]))] + trials
    md = "\n".join(L) + "\n"
    (T / "trial.md").write_text(md)
    print(md)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(md)


if __name__ == "__main__":
    stage, *rest = sys.argv[1:]
    {"pick": pick, "embed": lambda a, b: embed(int(a), int(b)), "report": report}[stage](*rest)
