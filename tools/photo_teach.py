#!/usr/bin/env python3
"""Teach the app with real photos of every species: the full version of photo_trial.py.

  pick     teaching photos for everything the insect trial didn't cover, and new test photos -> trial/plan.json
           (then: photo_trial.py embed <shard> <shards>)
  report   score today's app and the taught one on every kind of life  -> trial/full.md
           and write the taught fingerprints for the app              -> trial/pack/

Insect photos come from the trial (trial/old/). Test photos were taken after every teaching photo, and nobody's
photo of a species is used both to teach and to test it. Half of the test photos choose the settings, the other half give the
results. The taught fingerprints only go into the app through publish_taught.yml.
"""
import json
import multiprocessing as mp
import os
import random
import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_models as c  # noqa: E402
import photo_trial as pt  # noqa: E402

T, TEACH, SPARE, SEED = pt.T, pt.TEACH, pt.SPARE, 31
FROM = pt.TEST_FROM
# iNaturalist's number for each kind of life; the most specific one in a species' family tree counts
KINDS = {"47158": "insect", "47119": "arachnid", "3": "bird", "40151": "mammal", "26036": "reptile or amphibian", "20978": "reptile or amphibian",
         "47178": "fish", "47273": "fish", "47126": "plant", "47170": "fungus", "1": "other animal"}
TESTS = {"plant": (800, 600), "bird": (800, 400), "fungus": (500, 300), "mammal": (300, 250), "reptile or amphibian": (300, 250), "fish": (300, 250),
         "arachnid": (300, 250), "other animal": (300, 250)}  # (everyday, one each)
KINGDOM = {"Animalia": "1", "Plantae": "47126", "Fungi": "47170"}
SAME = {"Canis lupus familiaris": "Canis familiaris", "Sus scrofa domesticus": "Sus domesticus"}  # the app's name: iNaturalist's name
# Pets and farm animals never count as "wild", so iNaturalist never marks them as verified
PETS = ["Canis familiaris", "Felis catus", "Equus caballus", "Bos taurus", "Ovis aries", "Capra hircus", "Sus scrofa domesticus", "Equus asinus",
        "Gallus gallus domesticus", "Anas platyrhynchos domesticus", "Oryctolagus cuniculus", "Cavia porcellus", "Lama glama", "Carassius auratus",
        "Melopsittacus undulatus", "Mesocricetus auratus"]
EACH_PET = 25


def pick():
    listed = json.loads((T / "species_list.json").read_text())
    info = listed["info"]
    old = json.loads((T / "old/plan.json").read_text())
    taught = Counter(r[1] for r in old["refs"] if len(r[1].split()) == 2)  # the trial mixed up species and subspecies: do those again
    rows = pt.table("taxa")
    k = next(rows)
    name_of, chain_of, rank_of, by_name = {}, {}, {}, defaultdict(list)
    wanted_names = {SAME.get(i, i) for i in listed["ids"]}
    for r in rows:
        t, name = r[k["taxon_id"]], r[k["name"]]
        name_of[t], rank_of[t] = name, r[k["rank"]]
        chain_of[t] = r[k["ancestry"]].split("/") if r[k["ancestry"]] else []
        if name in wanted_names:
            by_name[name].append((r[k["active"]] in ("true", "t", "1"), t))
    ids_of = defaultdict(list)  # iNaturalist's number -> the app's names for it
    for i in listed["ids"]:
        root = KINGDOM.get(info[i].get("kingdom"))
        for active, t in sorted(by_name.get(SAME.get(i, i), []), reverse=True):
            if root is None or root in chain_of[t]:
                ids_of[t].append(i)
                break
    pt.say(f"{sum(map(len, ids_of.values())):,} of {len(listed['ids']):,} species found by name on iNaturalist")
    known = {}

    def resolve(t):
        """(species, kind of life, closest thing in the app's list, every right answer)"""
        if t not in known:
            line = chain_of.get(t, []) + [t]
            species = next((x for x in reversed(line) if rank_of.get(x) == "species"), None)
            kind = next((KINDS[x] for x in reversed(line) if x in KINDS), None)
            low = line[line.index(species):] if species else []
            app = [x for x in low if x in ids_of]
            known[t] = (species, kind, app[-1] if app else None, [i for x in app for i in ids_of[x]]) if species and kind else None
        return known[t]

    pets = {t for t, names in ids_of.items() if set(names) & set(PETS)}
    rnd = random.Random(SEED)

    def keep(pool, size, seen, item):
        if len(pool) < size:
            pool.append(item)
        elif (j := rnd.randrange(seen)) < size:
            pool[j] = item

    teach, n_teach, tame, n_tame = defaultdict(list), Counter(), defaultdict(list), Counter()
    fresh, n_fresh, everyday, share, pet_tests, n_pets = defaultdict(list), Counter(), defaultdict(list), Counter(), defaultdict(list), Counter()
    rows = pt.table("observations")
    k = next(rows)
    iu, io_, ila, ilo, it, iq, idt = (k[x] for x in ("observation_uuid", "observer_id", "latitude", "longitude", "taxon_id", "quality_grade", "observed_on"))
    for r in rows:
        if len(r) <= idt or r[iq] == "needs_id" or not r[idt]:
            continue
        what = resolve(r[it])
        if not what:
            continue
        species, kind, near, _ = what
        if r[iq] == "research":
            if r[idt] >= FROM:
                share[kind] += 1
                if kind != "insect":  # insects were picked by the trial
                    o = (r[iu], r[io_], r[it], r[ila], r[ilo])
                    keep(everyday[kind], TESTS[kind][0] * 3, share[kind], o)
                    if near:
                        n_fresh[near] += 1
                        keep(fresh[near], 3, n_fresh[near], o)
            elif near:
                n_teach[near] += 1
                keep(teach[near], SPARE, n_teach[near], (r[iu], r[io_]))
        elif near:  # not verified: pets, garden plants, zoo animals
            if r[idt] >= FROM:
                if near in pets:
                    n_pets[near] += 1
                    keep(pet_tests[near], EACH_PET * 2, n_pets[near], (r[iu], r[io_], r[it], r[ila], r[ilo]))
            else:
                n_tame[near] += 1
                keep(tame[near], SPARE, n_tame[near], (r[iu], r[io_]))
    pt.say(f"Verified observations since {FROM}: {dict(share)}")
    need = {t: ids for t, ids in ids_of.items() if not all(taught[i] >= 5 for i in ids)}
    source = {}
    for t in need:  # unverified photos only where there are hardly any verified ones
        source[t] = teach[t] if len(teach[t]) >= 5 and t not in pets else teach[t] + tame[t]
    pt.say(f"{len(need):,} species to teach, {sum(1 for t in need if len(teach[t]) < 5 and tame[t]):,} of them with unverified photos (pets, garden plants…)")

    chosen = defaultdict(list)
    for t in fresh:
        chosen[resolve(t)[1]].append(t)
    for kind, ts in chosen.items():
        ts.sort()
        rnd.shuffle(ts)
        del ts[TESTS[kind][1] * 2:]
    pools = [o for v in everyday.values() for o in v] + [o for ts in chosen.values() for t in ts for o in fresh[t]] + [o for v in pet_tests.values() for o in v]
    wanted = {o[0] for o in pools} | {o[0] for v in source.values() for o in v}
    photo = {}
    rows = pt.table("photos")
    k = next(rows)
    pp, pu, pe, px = (k[x] for x in ("photo_id", "observation_uuid", "extension", "position"))
    for r in rows:
        if len(r) > px and r[pu] in wanted and r[px] == "0":
            photo[r[pu]] = (r[pp], r[pe])
    pt.say(f"{len(photo):,} of {len(wanted):,} chosen observations have a photo in the open data")

    tests, used, testers = [], set(), defaultdict(set)

    def add(o, kind, group):
        if o[0] not in photo or o[0] in used:
            return False
        used.add(o[0])
        species, _, near, answers = resolve(o[2])
        testers[near].add(o[1])
        tests.append({"set": kind, "group": group, "photo": photo[o[0]], "species": name_of[species], "answers": answers,
                      "above": [name_of[x] for x in chain_of[species] if x in name_of], "seen": n_teach[near] if near else 0, "at": [o[3], o[4]]})
        return True

    for group, (n_every, n_each) in TESTS.items():
        rnd.shuffle(everyday[group])
        people, got = Counter(), 0
        for o in everyday[group]:
            if got < n_every and people[o[1]] < 2 and add(o, "everyday", group):
                people[o[1]] += 1
                got += 1
        got = 0
        for t in chosen[group]:
            if got < n_each and any(add(o, "each", group) for o in fresh[t]):
                got += 1
    for t, pool in pet_tests.items():
        rnd.shuffle(pool)
        got = 0
        for o in pool:
            if got < EACH_PET and add(o, "pets", "pets"):
                got += 1
    import reverse_geocoder
    spots = [(float(t["at"][0]), float(t["at"][1])) if t["at"][0] and t["at"][1] else None for t in tests]
    where = iter(reverse_geocoder.search([s for s in spots if s]))
    for t, s in zip(tests, spots):
        t["country"] = next(where)["cc"] if s else None
        del t["at"]
    refs = []
    for t, pool in source.items():
        verified = {o[0] for o in teach[t]}
        rnd.shuffle(pool)
        pool.sort(key=lambda o: o[0] not in verified)  # verified ones first
        people, n = set(testers[t]), 0
        for u, person in pool:
            if n < TEACH and u in photo and person not in people:
                people.add(person)
                refs.append((n, ids_of[t][0], *photo[u]))
                n += 1
    refs.sort(key=lambda r: (r[0], r[1]))
    per = Counter(r[1] for r in refs)
    pt.say(f"{len(refs):,} teaching photos for {len(per):,} species ({sum(v >= TEACH for v in per.values()):,} have all {TEACH})")
    pt.say(f"Test photos: {sorted(Counter((t['group'], t['set']) for t in tests).items())}")
    for p in PETS:
        t = next((t for t, names in ids_of.items() if p in names), None)
        pt.say(f"  {p}: {per[ids_of[t][0]] if t else 'not found'} teaching photos, {sum(p in x['answers'] for x in tests if x['set'] == 'pets')} test photos")
    same = {i: ids[0] for ids in ids_of.values() for i in ids[1:]}  # names that share one set of photos
    (T / "plan.json").write_text(json.dumps({"refs": refs, "tests": tests, "share": share, "same": same, "again": sorted({i for t in need for i in need[t]})}))
    if len(per) < 25000 or len(tests) < 5000:
        sys.exit("Too few photos to be useful")


# ------------------------------------------------------------------ report
def load(folder, plan, skip=frozenset()):
    """Average fingerprint of each teaching photo, its species, and the test photos' fingerprints."""
    files = sorted(folder.glob("emb-*.npz"))
    first = np.load(files[0])
    assert len(files) == int(first["shards"]), f"{folder}: some shares are missing"
    names, photos, ti, te = [], [], [], []
    for f in files:
        d = np.load(f)
        if len(d["ref_index"]):
            good = np.array([plan["refs"][i][1] not in skip for i in d["ref_index"]])
            e = d["ref_emb"][good].astype(np.float32).mean(axis=1)
            photos.append(e / np.linalg.norm(e, axis=1, keepdims=True))
            names += [plan["refs"][i][1] for i in d["ref_index"][good]]
        if len(d["test_index"]):
            ti.append(d["test_index"])
            te.append(d["test_emb"].astype(np.float32))
    ti, te = np.concatenate(ti), np.concatenate(te)
    return names, np.concatenate(photos), [plan["tests"][i] for i in ti], te / np.linalg.norm(te, axis=2, keepdims=True)


G = {}  # shared with the worker processes


def kin(i):
    """Wild and domestic forms of one species, e.g. mallard and farm duck, wolf and dog."""
    return "Canis lupus" if i.startswith("Canis familiaris") else " ".join(i.split()[:2])


def merged(best):
    """Forms of one species count together towards certainty; the likeliest form is the answer."""
    out, seen = [], {}
    for i, s in best:
        if kin(i) in seen:
            out[seen[kin(i)]][1] += s
        else:
            seen[kin(i)] = len(out)
            out.append([i, s])
    return sorted(map(tuple, out), key=lambda x: -x[1])


def ask(job):
    """What the app would say about some test photos, for every setting: [config][photo][no country, country] -> (result, best guess right)."""
    lo, hi = job
    img, tests, configs, names, info, real = G["img"][lo:hi], G["tests"][lo:hi], G["configs"], G["names"], G["info"], G["real"]
    flat = img.reshape(-1, img.shape[2])
    text = G["scale"] * (flat @ G["text"].T)
    scores = {w: flat @ W.T + b for w, (W, b) in G["ways"].items()}
    hints = np.stack([mask(t["country"]) for t in tests])
    out = []
    for way, weight, soft, confs in configs:
        lg = (text + weight * scores[way] if way else text) * soft
        lg = lg - lg.max(axis=1, keepdims=True)
        np.exp(lg, out=lg)
        lg /= lg.sum(axis=1, keepdims=True)
        plain = lg.reshape(len(tests), 3, -1).mean(axis=1)
        answers = {conf: [] for conf in confs}
        for k, t in enumerate(tests):
            pair = {conf: [] for conf in confs}
            for v in (plain[k], plain[k] * hints[k]):
                v = v / v.sum()
                top = np.argpartition(-v, 30)[:30]
                best = [(names[i], float(v[i])) for i in top[np.argsort(-v[top])] if real[i]]
                best = [(i, s) for i, s in best if s >= best[0][1] * c.CUTOFF][:6] if best else []
                if G.get("merge"):
                    best = merged(best)
                for conf in confs:
                    what, ans = c.decide(best, info, conf, G["lead"])
                    if what == "exact":
                        res = "right" if ans in t["answers"] else "wrong"
                    elif what == "group":
                        res = "group" if ans in t["above"] or ans == t["species"].split()[0] else "wrong"
                    else:
                        res = "unsure"
                    pair[conf].append((res, bool(best) and best[0][0] in t["answers"], what, ans, best[0][0] if best else None))
            for conf in confs:
                answers[conf].append(pair[conf])
        out += [answers[conf] for conf in confs]
    return out


def mask(country):
    if country not in G["masks"]:
        info = G["info"]
        G["masks"][country] = np.array([c.OTHER_COUNTRY if country and i in info and info[i].get("countries") and country not in info[i]["countries"] else 1.0
                                        for i in G["names"]], np.float32)
    return G["masks"][country]


def run(configs):
    G["configs"] = configs
    n = len(G["tests"])
    jobs = [(k, min(n, k + 60)) for k in range(0, n, 60)]
    out = None
    with mp.get_context("fork").Pool(os.cpu_count()) as pool:
        for k, part in enumerate(pool.imap(ask, jobs)):
            out = part if out is None else [a + b for a, b in zip(out, part)]
            if k % 20 == 0:
                pt.say(f"  scored {jobs[k][1]:,}/{n:,} test photos")
    return out


def report():
    os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")
    old, new = json.loads((T / "old/plan.json").read_text()), json.loads((T / "plan.json").read_text())
    info = json.loads((T / "species_list.json").read_text())["info"]
    meta = json.loads((T / "bioclip-2.5_meta.json").read_text())
    names, dim, scale = meta["ids"], meta["dim"], meta["logit_scale"]
    text = np.fromfile(T / "bioclip-2.5_text_f16.bin", "<f2").reshape(-1, dim).astype(np.float32)
    n = sum(not i.startswith("_none:") for i in names)
    assert all(i.startswith("_none:") for i in names[n:])
    where = {i: k for k, i in enumerate(names)}
    l1, p1, t1, e1 = load(T / "old", old, frozenset(new["again"]))
    l2, p2, t2, e2 = load(T, new)
    for t in t1:
        t["group"] = "insect"
        t["answers"] = [] if not t["answer"] else [i for i in {t["answer"], c.two(t["answer"])} if i in where]
    label, photo = np.array([where[i] for i in l1 + l2]), np.concatenate([p1, p2])
    tests, img = t1 + t2, np.concatenate([e1, e2])
    del p1, p2, e1, e2
    pt.say(f"{len(photo):,} teaching photos of {len(set(label)):,} species, {len(tests):,} test photos")

    count, total = np.bincount(label, minlength=n).astype(np.float32), np.zeros((n, dim), np.float32)
    for k in range(0, len(label), 50000):
        np.add.at(total, label[k:k + 50000], photo[k:k + 50000])
    for i, twin in new["same"].items():  # e.g. the two names for dogs
        count[where[i]], total[where[i]] = count[where[twin]], total[where[twin]]
    overall = photo.mean(axis=0)
    # Few photos: lean on the genus, which leans on the family, then the order, the class and the kingdom.
    prior = np.tile(overall, (n, 1))
    for level in (*(lambda i, r=r: info[i].get(r) for r in ("kingdom", "class", "order", "family")), lambda i: i.split()[0]):
        groups = defaultdict(list)
        for k in range(n):
            groups[level(names[k])].append(k)
        for g, ks in groups.items():
            have = [k for k in ks if count[k]]
            if g and have:
                prior[ks] = ((total[have] / count[have][:, None]).sum(axis=0) + 2 * prior[ks]) / (len(have) + 2)
    average = (total + prior) / (count[:, None] + 1)
    cov, used = np.zeros((dim, dim), np.float64), set()
    for k in range(0, len(label), 50000):
        lab = label[k:k + 50000]
        ok = count[lab] >= 3
        x = photo[k:k + 50000][ok] - (total / np.maximum(count, 1)[:, None])[lab[ok]]
        cov += x.T @ x
        used |= set(lab[ok])
    cov = (cov / max(1, (count[label] >= 3).sum() - len(used))).astype(np.float32)
    del photo

    # Each way of teaching gives every species a direction and a bar; "not a living thing" gets those of a typical species.
    centred = average - overall
    unit = 20 * centred / np.maximum(np.linalg.norm(centred, axis=1, keepdims=True), 1e-6)
    ways = {"average photo": (unit, -unit @ overall, np.zeros(dim, np.float32), 0.0)}
    for ridge in (0.3, 1.0):
        inv = np.linalg.inv(cov + ridge * np.trace(cov) / dim * np.eye(dim, dtype=np.float32)).astype(np.float32)
        w, wo = average @ inv, inv @ overall
        ways[f"weighted average ({ridge})"] = (w, -0.5 * (w * average).sum(axis=1), wo, float(-0.5 * overall @ wo))
    rnd = random.Random(SEED)
    half = [rnd.random() < 0.5 for _ in tests]  # True: chooses the settings
    dev = img[np.array(half)].reshape(-1, dim)
    full = {}
    for way, (W, b, w0, b0) in ways.items():
        gap = np.mean([np.mean((dev[k:k + 500] @ W.T + b).max(axis=1) - dev[k:k + 500] @ w0 - b0) for k in range(0, len(dev), 500)])
        m = len(names) - n
        full[way] = (np.concatenate([W, np.tile(w0, (m, 1))]).astype(np.float32), np.concatenate([b, np.full(m, b0 + gap)]).astype(np.float32))
    del ways

    # Two names for one animal would split the vote: only the one today's app favours stays an answer.
    twins = defaultdict(set)
    for i, first in new["same"].items():
        twins[first] |= {first, i}
    for pair in twins.values():
        best = max(sorted(pair), key=lambda i: float(text[where[i]] @ average[where[i]]))
        pt.say(f"  {sorted(pair)}: keeping {best}")
        for _, b in full.values():
            b[[where[i] for i in pair if i != best]] = -1e4

    lead, conf0 = meta["min_lead"], meta["min_confidence"]
    G.update(img=img, tests=tests, names=names, info=info, real=np.arange(len(names)) < n, scale=scale, text=text, ways=full, lead=lead, masks={})
    for country in {t["country"] for t in tests}:
        mask(country)
    confs = [conf0, 0.6]
    configs = [(None, 0, 1.0, [conf0])]
    for way in full:
        for weight in ((0.03, 0.06, 0.12) if way.startswith("weighted") else (1.0, 1.5, 2.0, 3.0)):
            configs += [(way, weight, soft, confs) for soft in (0.35, 0.5, 0.7, 1.0)]
    results = run(configs)
    flat = [(w, a, s, conf) for w, a, s, cs in configs for conf in cs]

    groups = ["insect", *TESTS]
    share = {g: new["share"].get(g, 0) for g in groups}
    kind_of = {"bird": "bird", "plant": "plant", "fungus": "fungus", "mammal": "mammal", "fish": "fish", "arachnid": "arachnid", "insect": "insect",
               "reptile": "reptile or amphibian", "amphibian": "reptile or amphibian"}
    size = Counter(kind_of.get(info[i].get("group"), "other animal") for i in names[:n])

    def rate(a, ks):
        x = [r for k in ks for r in a[k]]
        t = Counter(r[0] for r in x)
        return np.array([100 * t[w] / max(1, len(x)) for w in ("right", "group", "unsure", "wrong")] + [100 * sum(r[1] for r in x) / max(1, len(x))])

    pickk = lambda s, g, h: [k for k, t in enumerate(tests) if t["set"] == s and t["group"] == g and half[k] == h]  # noqa: E731
    sets = {(s, g, h): pickk(s, g, h) for s in ("everyday", "each", "pets") for g in [*groups, "pets"] for h in (True, False)}

    def overall_rate(a, s, h):
        weight = share if s == "everyday" else size
        return sum(weight[g] * rate(a, sets[s, g, h]) for g in groups) / sum(weight[g] for g in groups)

    limit = {s: overall_rate(results[0], s, True)[3] for s in ("everyday", "each")}
    table = []
    for k, setting in enumerate(flat):
        e, o = overall_rate(results[k], "everyday", True), overall_rate(results[k], "each", True)
        ok = e[3] <= limit["everyday"] and o[3] <= limit["each"]
        table.append((ok, (e[0] + o[0]) / 2 if ok else -e[3] - o[3], k, e, o))
    choice = max(table[1:], key=lambda x: x[:2])
    way, weight, soft, conf = flat[choice[2]]
    taught, today = results[choice[2]], results[0]

    # The files for the app, and a check that they answer the same as the test did
    W, b = full[way]
    pack = T / "pack"
    pack.mkdir(exist_ok=True)
    V, bias = (text + weight / scale * W).astype("<f2"), np.round(soft * weight * b, 4)
    V.tofile(pack / "bioclip-2.5_text_f16.bin")
    (pack / "bioclip-2.5_meta.json").write_text(json.dumps(meta | {"logit_scale": scale * soft, "min_confidence": conf, "bias": [float(x) for x in bias],
                                                                   "taught": f"{way}, weight {weight}, {int(count.sum())} photos"}))
    G.update(text=V.astype(np.float32), scale=scale * soft, ways={"bias": (np.zeros((len(names), dim), np.float32), bias.astype(np.float32))})
    again = run([("bias", 1.0, 1.0, [conf])])[0]
    agree = 100 * np.mean([x[0] == y[0] for p, q in zip(taught, again) for x, y in zip(p, q)])

    head = ["| | Photos | Today: exact | Taught: exact | Today: wrong | Taught: wrong | Best guess today | Taught |", "|---|---|---|---|---|---|---|---|"]

    def line(name, m, a, b):
        return f"| {name} | {m} | {a[0]:.1f}% | {b[0]:.1f}% | {a[3]:.1f}% | {b[3]:.1f}% | {a[4]:.1f}% | {b[4]:.1f}% |"

    L = ["## Teaching the app with photos: every species", "",
         f"{len(label):,} teaching photos of {int((count > 0).sum()):,} species out of {n:,}. {len(tests):,} test photos; the tables use the half that didn't choose the settings.",
         f"Chosen: {way}, weight {weight}, softness {soft}, confidence {conf} ({'within' if choice[0] else 'NOT within'} today's wrong answers).",
         f"The files for the app give the same kind of answer as the test {agree:.1f}% of the time.", ""]
    for s, title in (("everyday", "Everyday photos"), ("each", "One photo each of random species")):
        L += [f"### {title}", ""] + head + [line("**Everything, mixed as in real life**" if s == "everyday" else "**Everything, by number of species**",
                                                 sum(len(sets[s, g, False]) for g in groups), overall_rate(today, s, False), overall_rate(taught, s, False))]
        for g in groups:
            ks = sets[s, g, False]
            L.append(line(g, len(ks), rate(today, ks), rate(taught, ks)))
        L.append("")
    L += ["### Pets and farm animals (unverified photos)", ""] + head + [line("pets", len(sets["pets", "pets", False]), *(rate(a, sets["pets", "pets", False]) for a in (today, taught)))]
    for p in PETS:
        ks = [k for k, t in enumerate(tests) if t["set"] == "pets" and p in t["answers"]]
        L.append(line(p, len(ks), rate(today, ks), rate(taught, ks)))
    L += ["", "### By country hint, and species that aren't in the app (everyday, not mixed by share)", ""] + head
    ks = [k for g in groups for k in sets["everyday", g, False]]
    for h, title in ((0, "no country"), (1, "country picked")):
        L.append(line(title, len(ks), *(rate([[x[h]] for x in a], ks) for a in (today, taught))))
    away = [k for k in ks if not tests[k]["answers"]]
    L.append(line("not in the app's list", len(away), rate(today, away), rate(taught, away)))
    L += ["", "### Every setting, on the half that chose them: exact, wrong (everyday); exact, wrong (one each)", "",
          f"- today: {table[0][3][0]:.1f}, {table[0][3][3]:.1f}; {table[0][4][0]:.1f}, {table[0][4][3]:.1f}"]
    L += [f"- {flat[k]}: {e[0]:.1f}, {e[3]:.1f}; {o[0]:.1f}, {o[3]:.1f}{' within' if ok else ''}" for ok, _, k, e, o in table[1:]]
    G.update(merge=True, text=text, scale=scale, ways=full)
    joined = run([(None, 0, 1.0, [conf0]), (way, weight, soft, [conf])])
    L += ["", "### With wild and domestic forms of one species counted together: exact, wrong", "", "| | Today | Today, together | Taught | Taught, together |", "|---|---|---|---|---|"]
    four = (today, joined[0], taught, joined[1])
    cell = lambda x: f"{x[0]:.1f}%, {x[3]:.1f}%"  # noqa: E731
    for s in ("everyday", "each"):
        L.append(f"| **{s}, everything** | " + " | ".join(cell(overall_rate(a, s, False)) for a in four) + " |")
        L += [f"| {s}, {g} | " + " | ".join(cell(rate(a, sets[s, g, False])) for a in four) + " |" for g in groups]
    L += ["", "### What pets are called (all test photos, no country)", ""]
    for p in ["pets", *PETS]:
        ks = [k for k, t in enumerate(tests) if t["set"] == "pets" and (p == "pets" or p in t["answers"])]
        if ks:
            L.append(f"- **{p}** ({len(ks)}): exact, wrong: " + " | ".join(cell(rate(a, ks)) for a in four))
            if p != "pets":
                for name, a in (("today", today), ("taught", taught)):
                    L.append(f"  - {name}: best guess {Counter(a[k][0][4] for k in ks).most_common(4)}; says {Counter((a[k][0][2], a[k][0][3]) for k in ks).most_common(4)}")
    md = "\n".join(L) + "\n"
    (T / "full.md").write_text(md)
    print(md)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(md)


if __name__ == "__main__":
    {"pick": pick, "report": report}[sys.argv[1]]()
