#!/usr/bin/env python3
"""Teach the app dogs: one fingerprint learned from photos of many dogs, and tests that nothing else becomes a dog.

  pick                    photos of dogs, their wild relatives and cats  -> trial/dogs/*.jpg, trial/dogs.json
  embed <shard> <shards>  their fingerprints, by the app's model         -> trial/dogs-<shard>.npz
  report                  learn, test, and write the files for the app   -> trial/dogs.md, trial/pack/

Photos: iNaturalist (Creative Commons), and the Oxford-IIIT Pet dataset (CC BY-SA 4.0), whose breeds are split:
those used for testing are never used for teaching. COCO val2017 (Flickr photos, Creative Commons) gives everyday scenes. iNaturalist test photos are newer than all teaching photos,
from other people. Photos are only read here: none are kept or put in the app.
Also uses the fingerprints of the "Teach with photos" and "Insect photo trial" runs. See .github/workflows/dogs.yml.
"""
import io
import json
import os
import random
import sys
import time
import urllib.parse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from functools import lru_cache
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_models as c  # noqa: E402
import photo_teach as full  # noqa: E402
import photo_trial as pt  # noqa: E402

T = pt.T
DOG, SECOND = "Canis lupus familiaris", "Canis familiaris"
API = "https://api.inaturalist.org/v1"
# iNaturalist's names to try -> the app's name
RELATIVES = {("Canis lupus",): "Canis lupus", ("Canis familiaris dingo", "Canis lupus dingo", "Canis dingo"): "Canis lupus dingo",
             **{(n,): n for n in ("Canis latrans", "Canis aureus", "Canis lupaster", "Vulpes vulpes", "Vulpes lagopus", "Urocyon cinereoargenteus",
                                  "Nyctereutes procyonoides", "Cuon alpinus", "Lycaon pictus", "Cerdocyon thous", "Lycalopex culpaeus",
                                  "Crocuta crocuta", "Ursus americanus", "Meles meles", "Felis catus")}}
# Farm animals and other pets: photos of these aren't verified on iNaturalist, as they aren't wild
TAME = ["Felis catus", *(p for p in full.PETS if p not in ("Canis familiaris", "Felis catus", "Carassius auratus"))]
SAME_NAME = {"Sus scrofa domesticus": ("Sus scrofa domesticus", "Sus domesticus")}
RELATIVES |= {SAME_NAME.get(n, (n,)): n for n in TAME}
# Domestic forms that look different from their wild one, which the app would otherwise name
FORMS = {"Gallus gallus domesticus": "Gallus gallus", "Anas platyrhynchos domesticus": "Anas platyrhynchos", "Sus scrofa domesticus": "Sus scrofa"}
RELATIVES |= {(w,): w for w in FORMS.values()}
WHERE = {"Gallus gallus": 97395}  # wild junglefowl live in Asia; elsewhere they're nearly all chickens
TEST_FROM = pt.TEST_FROM
SEED = 41


def ask(path, **q):
    for wait in (5, 20, 60, 0):
        raw = c.fetch(f"{API}/{path}?{urllib.parse.urlencode(q)}")
        time.sleep(1.1)  # iNaturalist asks for about one request a second
        if raw:
            return json.loads(raw)
        time.sleep(wait)
    sys.exit(f"iNaturalist didn't answer: {path} {q}")


def pick():
    from PIL import Image
    rnd = random.Random(SEED)
    out = T / "dogs"
    out.mkdir(parents=True, exist_ok=True)
    listed = json.loads((T / "species_list.json").read_text())["info"]

    @lru_cache(None)
    def taxon(names):
        for n in names:
            for r in ask("taxa", q=n, per_page=30)["results"]:
                if r["name"] == n and r.get("is_active", True):
                    return r["id"]
        return None

    months = [f"{y}-{m:02d}" for y in range(2017, 2027) for m in range(1, 13) if f"{y}-{m:02d}" < TEST_FROM[:7]]

    def photos(tid, n, test, avoid, tame, without=None, place=None):
        """One photo each from n different people."""
        spans = [(TEST_FROM, "2030-01-01")] * 1 if test else [(f"{m}-01", f"{m}-28") for m in rnd.sample(months, min(len(months), max(8, n // 25)))]
        found, people = [], set(avoid)
        for a, b in spans:
            for page in range(1, 4 if test else 2):
                q = dict(taxon_id=tid, photos="true", photo_license="cc0,cc-by,cc-by-nc,cc-by-sa,cc-by-nc-sa,cc-by-nd,cc-by-nc-nd", d1=a, d2=b, per_page=200, page=page)
                q |= {"captive": "true"} if tame else {"quality_grade": "research"}
                if place:
                    q["place_id"] = place
                if without:
                    q["without_taxon_id"] = without
                rs = ask("observations", **q)["results"]
                rnd.shuffle(rs)
                for r in rs:
                    if r["photos"] and r["user"]["id"] not in people:
                        people.add(r["user"]["id"])
                        where = (r.get("location") or "").split(",")
                        found.append({"url": r["photos"][0]["url"].replace("square", "medium"), "who": r["user"]["id"], "at": where if len(where) == 2 else None})
                if len(rs) < 200:
                    break
        rnd.shuffle(found)
        return found[:n]

    jobs = []
    dingo = taxon(next(k for k in RELATIVES if "dingo" in k[0]))
    dog = taxon((SECOND, DOG))
    pt.say(f"dog is {dog}, dingo {dingo}")
    for names, app in [((SECOND,), DOG), *RELATIVES.items()]:
        if app not in listed:
            pt.say(f"  {app} isn't in the app")
            continue
        tid, tame = dog if app == DOG else taxon(names), app == DOG or app in TAME
        if not tid:
            pt.say(f"  {names} not found")
            continue
        form = app in FORMS or app in FORMS.values()
        tame_taxon = {w: taxon(SAME_NAME.get(d, (d,))) for d, w in FORMS.items()}.get(app)
        skip, place = dingo if app == DOG else tame_taxon, WHERE.get(app)
        test = photos(tid, 200 if app == DOG else 100 if form else 50, True, (), tame, skip, place)
        teach = photos(tid, 1000 if app == DOG else 400 if form else 150, False, {p["who"] for p in test}, tame, skip, place)
        jobs += [{"answer": app, "use": u, "from": "iNaturalist", "kind": app, **p} for u, ps in (("test", test), ("teach", teach)) for p in ps]
        pt.say(f"  {app}: {len(teach)} teaching, {len(test)} test")

    def save(i):
        raw = c.fetch(jobs[i]["url"])
        try:
            Image.open(io.BytesIO(raw)).convert("RGB").save(out / f"i{i}.jpg", quality=92)
            jobs[i]["file"] = f"i{i}.jpg"
        except Exception:  # noqa: BLE001
            jobs[i]["file"] = None
    with ThreadPoolExecutor(8) as ex:
        list(ex.map(save, range(len(jobs))))

    import subprocess
    subprocess.run("curl -sSfL --retry 5 -o /tmp/pets.tar.gz https://thor.robots.ox.ac.uk/pets/images.tar.gz || "
                   "curl -sSfL --retry 5 -o /tmp/pets.tar.gz https://www.robots.ox.ac.uk/~vgg/data/pets/data/images.tar.gz", shell=True, check=True)
    subprocess.run("mkdir -p /tmp/pets && tar xzf /tmp/pets.tar.gz -C /tmp/pets", shell=True, check=True)
    breeds = {}
    for f in sorted(Path("/tmp/pets").rglob("*.jpg")):
        breeds.setdefault(f.stem.rsplit("_", 1)[0], []).append(f)
    for cat in (False, True):  # cats' files start with a capital letter
        kinds = sorted(b for b in breeds if b[0].isupper() == cat)
        rnd.shuffle(kinds)
        for k, b in enumerate(kinds):
            use = "teach" if k % 2 else "test"
            for f in rnd.sample(breeds[b], 60 if use == "teach" and not cat else 20):
                try:
                    img = Image.open(f).convert("RGB")
                except Exception:  # noqa: BLE001
                    continue
                img.thumbnail((640, 640))
                img.save(out / f"o{len(jobs)}.jpg", quality=92)
                jobs.append({"answer": "Felis catus" if cat else DOG, "use": use, "from": "Oxford", "kind": b, "at": None, "file": f"o{len(jobs)}.jpg"})
        pt.say(f"  {'cat' if cat else 'dog'} breeds for testing: {kinds[::2]}")
    # Everyday scenes: people, rooms, streets, toys, food. Those without a dog must not become one.
    subprocess.run("cd /tmp && curl -sSfL --retry 5 -O http://images.cocodataset.org/zips/val2017.zip && "
                   "curl -sSfL --retry 5 -O http://images.cocodataset.org/annotations/annotations_trainval2017.zip && "
                   "unzip -q val2017.zip && unzip -q annotations_trainval2017.zip", shell=True, check=True)
    coco = json.loads(Path("/tmp/annotations/instances_val2017.json").read_text())
    what = {x["id"]: x["name"] for x in coco["categories"]}
    size, seen, big = {i["id"]: i["width"] * i["height"] for i in coco["images"]}, {}, {}
    for a in coco["annotations"]:
        seen.setdefault(a["image_id"], set()).add(what[a["category_id"]])
        if what[a["category_id"]] == "dog":
            big[a["image_id"]] = max(big.get(a["image_id"], 0), a["area"] / size[a["image_id"]])
    scenes = [i for i in sorted(size) if i not in big]
    rnd.shuffle(scenes)
    for use, kind, chosen in (("teach", "scene", scenes[:1500]), ("test", "scene", scenes[1500:2500]), ("test", "dog in a scene", [i for i in sorted(big) if big[i] >= 0.15])):
        for i in chosen:
            Image.open(f"/tmp/val2017/{i:012d}.jpg").convert("RGB").save(out / f"o{len(jobs)}.jpg", quality=92)
            jobs.append({"answer": DOG if kind != "scene" else None, "use": use, "from": "COCO", "kind": kind, "at": None, "file": f"o{len(jobs)}.jpg"})
        pt.say(f"  {kind}, {use}: {len(chosen)}")
    jobs = [j for j in jobs if j["file"]]
    import reverse_geocoder
    spots = [j for j in jobs if j["at"]]
    for j, r in zip(spots, reverse_geocoder.search([tuple(map(float, j["at"])) for j in spots])):
        j["country"] = r["cc"]
    rnd.shuffle(jobs)
    (T / "dogs.json").write_text(json.dumps([{k: j.get(k) for k in ("answer", "use", "from", "kind", "country", "file")} for j in jobs]))
    pt.say(f"{len(jobs):,} photos: {Counter((j['use'], j['from'], j['answer'] == DOG) for j in jobs)}")


def embed(shard, shards):
    import onnxruntime as ort
    from PIL import Image
    from model_pack import MEAN, STD
    jobs = json.loads((T / "dogs.json").read_text())
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = os.cpu_count()
    model = ort.InferenceSession(str(T / "bioclip-2.5_int8.onnx"), opts, providers=["CPUExecutionProvider"])
    mean, std = np.array(MEAN, np.float32), np.array(STD, np.float32)
    idx, emb = list(range(shard, len(jobs), shards)), []
    for n, i in enumerate(idx):
        img = Image.open(T / "dogs" / jobs[i]["file"]).convert("RGB")
        w, h = img.size
        crops = []
        for z in c.ZOOMS:
            s = max(1, int(min(w, h) * z))
            x = img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s)).resize((224, 224), Image.BICUBIC)
            crops.append(model.run(None, {"pixels": ((np.asarray(x, np.float32) / 255 - mean) / std).transpose(2, 0, 1)[None]})[0])
        emb.append(np.concatenate(crops))
        if n % 100 == 0:
            pt.say(f"  {n}/{len(idx)}")
    np.savez(T / f"dogs-{shard}.npz", index=np.array(idx), emb=np.array(emb, np.float32), shards=shards)


def report():
    from scipy.optimize import minimize
    jobs = json.loads((T / "dogs.json").read_text())
    data = [np.load(f) for f in sorted(T.glob("dogs-*.npz"))]
    assert len(data) == int(data[0]["shards"])
    order = np.argsort(np.concatenate([d["index"] for d in data]))
    emb = np.concatenate([d["emb"] for d in data])[order]
    emb /= np.linalg.norm(emb, axis=2, keepdims=True)
    info = json.loads((T / "species_list.json").read_text())["info"]
    meta = json.loads((T / "bioclip-2.5_meta.json").read_text())
    ids, dim, scale = meta["ids"], meta["dim"], meta["logit_scale"]
    text = np.fromfile(T / "bioclip-2.5_text_f16.bin", "<f2").reshape(-1, dim).astype(np.float32)
    row, second = ids.index(DOG), ids.index(SECOND)

    old, new = json.loads((T / "old/plan.json").read_text()), json.loads((T / "teach/plan.json").read_text())
    _, p1, t1, e1 = full.load(T / "old", old)
    names2, p2, t2, e2 = full.load(T / "teach", new)
    for t in t1:
        t["group"], t["answers"] = "insect", [] if not t["answer"] else [t["answer"]]
    rnd = np.random.default_rng(SEED)
    animal = np.array([info[n].get("group") == "mammal" and "familiaris" not in n for n in names2])
    background = np.concatenate([p1[rnd.choice(len(p1), 5000, replace=False)], p2[~animal][rnd.choice((~animal).sum(), 15000, replace=False)], p2[animal]])
    # photos of dogs that are already among those teaching photos aren't background
    pt.say(f"{len(background):,} other photos ({animal.sum():,} of mammals)")
    del p1, p2

    for t in t2:  # the closest name only: a farm duck isn't a mallard
        if t["set"] == "pets" and len(t["answers"]) > 1 and SECOND not in t["answers"]:
            t["answers"] = [max(t["answers"], key=len)]
    use = lambda f: np.array([k for k, j in enumerate(jobs) if f(j)])  # noqa: E731
    pos = use(lambda j: j["use"] == "teach" and j["answer"] == DOG)
    near = use(lambda j: j["use"] == "teach" and j["answer"] != DOG)
    rnd.shuffle(pos)
    rnd.shuffle(near)
    flat = lambda k: emb[k].reshape(-1, dim)  # noqa: E731
    state = {"text": text, "row": row}

    def rest(x):  # how strongly everything else answers
        out = []
        for k in range(0, len(x), 1000):
            lg = scale * (x[k:k + 1000] @ state["text"].T)
            lg[:, [state["row"], second]] = -1e4
            m = lg.max(axis=1)
            out.append(m + np.log(np.exp(lg - m[:, None]).sum(axis=1)))
        return np.concatenate(out)

    def learn(p, q, keep, lift, wild=(), much=0.0):
        start = text[state["row"]]
        x = np.concatenate([flat(p), flat(q), background, *([flat(wild)] if len(wild) else [])])
        y = np.r_[np.ones(3 * len(p)), np.zeros(3 * len(q) + len(background) + 3 * len(wild))]
        weight = np.r_[np.full(3 * len(p), lift / (3 * len(p))), np.full(3 * len(q), 1.5 / (3 * len(q))), np.full(len(background), 0.5 / len(background)), np.full(3 * len(wild), much / max(1, 3 * len(wild)))]
        base = rest(x)

        def loss(v):
            z = scale * (x @ v.astype(np.float32)) - base
            s = np.where(y > 0, -z, z)
            grad = weight * np.where(y > 0, -1, 1) / (1 + np.exp(-np.clip(s, -50, 50)))
            d = v - start
            return float((weight * np.logaddexp(0, s)).sum() + keep * d @ d), (scale * (grad.astype(np.float32) @ x) + 2 * keep * d).astype(np.float64)
        return minimize(loss, start.astype(np.float64), jac=True, method="L-BFGS-B", options={"maxiter": 300}).x.astype(np.float32)

    # Settings are chosen on teaching photos held back from learning.
    cut_p, cut_n = len(pos) // 4, len(near) // 4
    best = None
    held = lambda v, k: 1 / (1 + np.exp(np.clip(rest(flat(k)) - scale * (flat(k) @ v), -50, 50)))  # noqa: E731
    for keep in (0.001, 0.003, 0.01):
        for lift in (0.07, 0.15, 0.3, 0.6):
            v = learn(pos[cut_p:], near[cut_n:], keep, lift)
            a, b = held(v, pos[:cut_p]).reshape(-1, 3).mean(axis=1), held(v, near[:cut_n]).reshape(-1, 3).mean(axis=1)
            found, false = np.mean(a >= 0.5), np.mean(b >= 0.5)
            pt.say(f"  keep {keep}, lift {lift}: {100 * found:.1f}% of dogs found, {100 * false:.1f}% of relatives and cats called dogs")
            if best is None or found - 10 * false > best[0]:
                best = (found - 10 * false, keep, lift)
    v = learn(pos, near, *best[1:]).astype("<f2").astype(np.float32)
    calls = held(v, near).reshape(-1, 3).mean(axis=1) >= 0.5
    pt.say(f"still called dogs while learning: {Counter(jobs[k]['kind'] for k, x in zip(near, calls) if x).most_common(8)}")
    pt.say(f"chose keep {best[1]}, lift {best[2]}; {np.linalg.norm(v):.2f} long, was {np.linalg.norm(text[row]):.2f}")

    taught = text.copy()
    taught[row] = v
    for tame_form, wild_form in FORMS.items():
        state = {"text": taught.copy(), "row": ids.index(tame_form)}
        p = use(lambda j: j["use"] == "teach" and j["answer"] == tame_form)
        w = use(lambda j: j["use"] == "teach" and j["answer"] == wild_form)
        q = use(lambda j: j["use"] == "teach" and j["answer"] not in (tame_form, wild_form))
        for a in (p, w, q):
            rnd.shuffle(a)
        cp, cw, cq = len(p) // 4, len(w) // 4, len(q) // 4
        score = lambda v, k: held(v, k).reshape(-1, 3).mean(axis=1) >= 0.5  # noqa: E731
        best = None
        for lift in (0.05, 0.1, 0.2, 0.5):
            for much in (0.1, 0.3):
                x = learn(p[cp:], q[cq:], 0.003, lift, w[cw:], much)
                a, b, o = (np.mean(score(x, k)) for k in (p[:cp], w[:cw], q[:cq]))
                pt.say(f"  {tame_form}, lift {lift}, against wild {much}: {100 * a:.0f}% found, {100 * b:.0f}% of wild ones and {100 * o:.1f}% of others called it")
                if best is None or a - b - 25 * o > best[0]:
                    best = (a - b - 25 * o, lift, much)
        taught[state["row"]] = learn(p, q, 0.003, best[1], w, best[2]).astype("<f2")
        pt.say(f"  chose {best[1:]}, from {len(p)} tame and {len(w)} wild")
    stay = np.arange(len(ids)) != second
    dogs = [k for k, j in enumerate(jobs) if j["use"] == "test"]
    tests = t1 + t2 + [{"set": "dogs", "group": f"{jobs[k]['from']}: {jobs[k]['answer']}", "kind": jobs[k]["kind"], "answers": ([jobs[k]["answer"]] if jobs[k]["answer"] else []) + ([SECOND] if jobs[k]["answer"] == DOG else []),
                        "species": jobs[k]["answer"] or "scene", "above": [x for r in ("genus", "family", "order", "class") if (x := info[jobs[k]["answer"]].get(r))] if jobs[k]["answer"] else [],
                        "country": jobs[k]["country"]} for k in dogs]
    img = np.concatenate([e1, e2, emb[dogs]])
    meta_conf = meta["min_confidence"]

    def kin(i):  # dogs and wolves stay apart: they look too much alike to be added up
        return i if i.startswith("Canis lupus") else " ".join(i.split()[:2])

    results = {}
    for name, matrix, rows, how in (("Today", text, np.ones(len(ids), bool), None), ("Forms together", text, np.ones(len(ids), bool), kin),
                                    ("Taught", taught, stay, None), ("Both", taught, stay, kin)):
        names = [i for i, s in zip(ids, rows) if s]
        full.G.clear()
        full.G.update(img=img, tests=tests, names=names, info=info, real=np.array([not i.startswith("_none:") for i in names]), scale=scale, text=matrix[rows],
                      ways={}, lead=meta["min_lead"], masks={}, merge=how is not None)
        if how:
            full.kin = how
        results[name] = full.run([(None, 0, 1.0, [meta_conf])])[0]

    def rate(a, ks):
        x = [r for k in ks for r in a[k]]
        return f"{100 * np.mean([r[0] == 'right' for r in x]):.1f}% / {100 * np.mean([r[0] == 'wrong' for r in x]):.1f}%"

    L = ["## Dogs, and wild and domestic forms counted together: exact / wrong", "",
         f"Learned from {len(pos)} dogs, {len(near)} relatives and cats, and {len(background):,} other photos.", "",
         "| Test photos | | " + " | ".join(results) + " |", "|---|---|" + "---|" * len(results)]
    rows = [("dogs", g) for g in sorted({t["group"] for t in tests if t["set"] == "dogs"})]
    rows += [(s, g) for s in ("everyday", "each") for g in ("insect", *full.TESTS)] + [("pets", "pets")]
    for s, g in rows:
        ks = [k for k, t in enumerate(tests) if t["set"] == s and t["group"] == g]
        if ks:
            L.append(f"| {s}: {g} | {len(ks)} | " + " | ".join(rate(a, ks) for a in results.values()) + " |")
    share = new["share"]
    for s in ("everyday",):
        cells = []
        for a in results.values():
            got = np.zeros(2)
            for g in ("insect", *full.TESTS):
                x = [r[0] for k, t in enumerate(tests) if t["set"] == s and t["group"] == g for r in a[k]]
                got += share[g] / sum(share.values()) * 100 * np.array([np.mean([r == "right" for r in x]), np.mean([r == "wrong" for r in x])])
            cells.append(f"**{got[0]:.1f}% / {got[1]:.1f}%**")
        L.append(f"| **everyday, mixed as in real life** | | " + " | ".join(cells) + " |")
    L += ["", "Pets and farm animals one by one:", ""]
    for p in full.PETS:
        ks = [k for k, t in enumerate(tests) if t["set"] == "pets" and p in t["answers"]]
        if ks:
            L.append(f"- {p} ({len(ks)}): " + " | ".join(rate(a, ks) for a in results.values()))
    L += ["", "Photos of something else called a dog:", ""]
    for name, a in results.items():
        x = [(t["species"], r[2]) for k, t in enumerate(tests) if not {DOG, SECOND} & set(t["answers"]) for r in a[k] if r[3] in (DOG, SECOND)]
        L.append(f"- {name}: {len(x)} of {2 * sum(not {DOG, SECOND} & set(t['answers']) for t in tests):,}: {Counter(x).most_common(12)}")
    L += ["", "New wrong answers (right, a group or unsure today; wrong now), most common:", ""]
    x = Counter((t["species"], q[3]) for k, t in enumerate(tests) for p, q in zip(results["Today"][k], results["Both"][k]) if q[0] == "wrong" != p[0])
    L += [f"- {a} called {b}: {m}" for (a, b), m in x.most_common(25)]
    x = Counter(t["species"] for k, t in enumerate(tests) for p, q in zip(results["Today"][k], results["Both"][k]) if p[0] == "right" != q[0])
    L.append(f"- no longer exact: {x.most_common(12)}")
    L += ["", "Dog breeds never used for teaching (exact, today -> both), and what the others are called:", ""]
    for b in sorted({t["kind"] for t in tests if t["set"] == "dogs" and t["group"] == f"Oxford: {DOG}"}):
        ks = [k for k, t in enumerate(tests) if t.get("kind") == b]
        L.append(f"- {b}: {rate(results['Today'], ks)} -> {rate(results['Both'], ks)}; " + str(Counter(r[3] or 'not sure' for k in ks for r in results["Both"][k] if r[0] != "right").most_common(3)))
    ks = [k for k, t in enumerate(tests) if t["set"] == "dogs" and t["group"] == f"iNaturalist: {DOG}"]
    for name in ("Today", "Both"):
        L.append(f"- iNaturalist dogs, {name}: {Counter(r[3] or 'not sure' for k in ks for r in results[name][k]).most_common(6)}")
    md = "\n".join(L) + "\n"
    (T / "dogs.md").write_text(md)
    print(md)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(md)
    pack = T / "pack"
    pack.mkdir(exist_ok=True)
    taught[stay].astype("<f2").tofile(pack / "bioclip-2.5_text_f16.bin")
    (pack / "bioclip-2.5_meta.json").write_text(json.dumps(meta | {"ids": [i for i, s in zip(ids, stay) if s]}))


if __name__ == "__main__":
    stage, *rest_ = sys.argv[1:]
    {"pick": pick, "embed": lambda a, b: embed(int(a), int(b)), "report": report}[stage](*rest_)
