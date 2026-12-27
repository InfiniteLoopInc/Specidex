#!/usr/bin/env python3
"""How should the app use a second photo, and a box drawn around the animal? A test; doesn't change the app.

  pick                    recent verified sightings with two or more photos              -> views/plan.json
  embed <shard> <shards>  find the animal or plant in the first photo (Grounding DINO stands in for a person
                          drawing the box), then the app's model on every crop           -> views/emb-<shard>.npz
  report                  compare ways of using them                                      -> views/views.md

Needs species_list.json and the bioclip-2.5 files of the "models" release in views/ (.github/workflows/views_test.yml).
"""
import io
import json
import os
import random
import sys
import time
import urllib.parse
from collections import Counter
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_models as c  # noqa: E402

W = Path(__file__).resolve().parent.parent / "views"
FRAMES = [0.8, 1.0, 1.25, 1.6, 2.2, 3.0]  # square crops around the box, as multiples of its longer side
N = int(os.environ.get("VIEWS", 1300))


def say(x):
    print(x, flush=True)


def pick():
    listed = json.loads((W / "species_list.json").read_text())["info"]
    rnd, found, people = random.Random(5), [], set()
    days = [f"2026-{m:02d}-{d:02d}" for m in (7, 8, 9, 10, 11) for d in range(1, 29)]
    for day in rnd.sample(days, 60):
        q = dict(quality_grade="research", photos="true", photo_license="cc0,cc-by,cc-by-nc,cc-by-sa,cc-by-nc-sa", d1=day, d2=day, per_page=200, page=rnd.randint(1, 15))
        raw = c.fetch("https://api.inaturalist.org/v1/observations?" + urllib.parse.urlencode(q))
        time.sleep(1.2)
        for r in json.loads(raw)["results"] if raw else []:
            name = " ".join(((r.get("taxon") or {}).get("name") or "").split()[:2])
            if len(r["photos"]) >= 2 and name in listed and r["user"]["id"] not in people:
                people.add(r["user"]["id"])
                found.append({"species": name, "group": listed[name].get("group"), "photos": [p["url"].replace("square", "large") for p in r["photos"][:2]],
                              "at": (r.get("location") or "").split(",")})
    rnd.shuffle(found)
    found = found[:N]
    import reverse_geocoder
    spots = [f for f in found if len(f["at"]) == 2]
    for f, g in zip(spots, reverse_geocoder.search([tuple(map(float, f["at"])) for f in spots])):
        f["country"] = g["cc"]
    say(f"{len(found)} sightings: {Counter(f['group'] for f in found).most_common()}")
    (W / "plan.json").write_text(json.dumps(found))


def square(img, cx, cy, side):
    """A square crop, moved to stay inside the photo and no larger than its shorter side."""
    from PIL import Image
    w, h = img.size
    side = max(8, min(side, w, h))
    x, y = min(max(cx - side / 2, 0), w - side), min(max(cy - side / 2, 0), h - side)
    return img.crop((int(x), int(y), int(x + side), int(y + side))).resize((224, 224), Image.BICUBIC)


def embed(shard, shards):
    import onnxruntime as ort
    import torch
    from PIL import Image
    from model_pack import MEAN, STD
    from transformers import AutoModelForZeroShotObjectDetection, AutoProcessor
    plan = json.loads((W / "plan.json").read_text())
    name = "IDEA-Research/grounding-dino-tiny"
    proc, finder = AutoProcessor.from_pretrained(name), AutoModelForZeroShotObjectDetection.from_pretrained(name).eval()
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = os.cpu_count()
    model = ort.InferenceSession(str(W / "bioclip-2.5_int8.onnx"), opts, providers=["CPUExecutionProvider"])
    mean, std = np.array(MEAN, np.float32), np.array(STD, np.float32)
    words = {"plant": "a flower. a plant.", "fungus": "a mushroom. a fungus."}

    def run(x):
        return model.run(None, {"pixels": ((np.asarray(x, np.float32) / 255 - mean) / std).transpose(2, 0, 1)[None]})[0][0]

    idx, emb, share = [], [], []
    for i in range(shard, len(plan), shards):
        p = plan[i]
        try:
            imgs = [Image.open(io.BytesIO(c.fetch(u))).convert("RGB") for u in p["photos"]]
        except Exception:  # noqa: BLE001
            continue
        w, h = imgs[0].size
        inp = proc(images=imgs[0], text=words.get(p["group"], "an animal. an insect. a bird."), return_tensors="pt")
        with torch.no_grad():
            out = finder(**inp)
        score = out.logits.sigmoid()[0].max(dim=1).values
        k = int(score.argmax())
        if float(score[k]) < 0.25:
            continue
        cx, cy, bw, bh = (out.pred_boxes[0][k] * torch.tensor([w, h, w, h])).tolist()
        crops = [square(m, m.size[0] / 2, m.size[1] / 2, min(m.size) * z) for m in imgs for z in c.ZOOMS]
        crops += [square(imgs[0], cx, cy, max(bw, bh) * f) for f in FRAMES]
        idx.append(i)
        emb.append(np.stack([run(x) for x in crops]))
        share.append(max(bw, bh) / min(w, h))
        if len(idx) % 20 == 0:
            say(f"  {len(idx)}")
    np.savez(W / f"emb-{shard}.npz", index=np.array(idx), emb=np.array(emb, np.float32), share=np.array(share), shards=shards)


def report():
    import photo_teach as full
    plan, info = json.loads((W / "plan.json").read_text()), json.loads((W / "species_list.json").read_text())["info"]
    meta = json.loads((W / "bioclip-2.5_meta.json").read_text())
    text = np.fromfile(W / "bioclip-2.5_text_f16.bin", "<f2").reshape(-1, meta["dim"]).astype(np.float32)
    data = [np.load(f) for f in W.glob("emb-*.npz")]
    assert len(data) == int(data[0]["shards"])
    idx, emb, size = (np.concatenate([d[k] for d in data]) for k in ("index", "emb", "share"))
    names = meta["ids"]
    full.kin = lambda i: i if i.startswith("Canis lupus") else " ".join(i.split()[:2])
    a, b, box = [0, 1, 2], [3, 4, 5], {f: 6 + k for k, f in enumerate(FRAMES)}
    ways = {"one photo (today)": ("mean", [a]), "second photo alone": ("mean", [b]), "two photos, averaged": ("mean", [a, b]), "two photos, multiplied": ("times", [a, b]),
            "two photos, half multiplied": ("half", [a, b])}
    for fs in ([1.0], [1.25], [1.6], [0.8, 1.0, 1.25], [1.0, 1.25, 1.6], [1.0, 1.6, 2.2], [1.25, 1.6, 2.2], [1.0, 1.6, 3.0], [1.6, 2.2, 3.0]):
        ways[f"box {fs}"] = ("mean", [[box[f] for f in fs]])
    fs = [box[f] for f in (1.0, 1.25, 1.6)]
    ways |= {"box and second photo, averaged": ("mean", [fs, b]), "box and second photo, multiplied": ("times", [fs, b]), "box and second photo, half multiplied": ("half", [fs, b])}
    masks, res = {}, {w: [] for w in ways}
    for i, e in zip(idx, emb):
        p = plan[i]
        country = p.get("country")
        if country not in masks:
            masks[country] = np.array([c.OTHER_COUNTRY if country and n in info and info[n].get("countries") and country not in info[n]["countries"] else 1.0 for n in names], np.float32)
        lg = meta["logit_scale"] * (e / np.linalg.norm(e, axis=1, keepdims=True)) @ text.T
        pr = np.exp(lg - lg.max(axis=1, keepdims=True))
        pr /= pr.sum(axis=1, keepdims=True)
        t = info[p["species"]]
        for w, (how, sets) in ways.items():
            parts = [pr[s].mean(axis=0) for s in sets]
            v0 = np.mean(parts, axis=0) if how == "mean" else np.prod([(x + 1e-6) ** (1.0 if how == "times" else 0.75) for x in parts], axis=0)
            for hint in (0, 1):
                v = v0 * masks[country] if hint else v0
                v = v / v.sum()
                top = np.argsort(-v)[:30]
                best = [(names[k], float(v[k])) for k in top if not names[k].startswith("_none:")]
                best = full.merged([(n, s) for n, s in best if s >= best[0][1] * c.CUTOFF][:6])
                what, ans = c.decide(best, info, meta["min_confidence"], meta["min_lead"])
                if what == "exact":
                    r = "right" if full.kin(ans) == full.kin(p["species"]) else "wrong"
                elif what == "group":
                    r = "group" if ans in (p["species"].split()[0], t.get("family"), t.get("order"), t.get("class")) else "wrong"
                else:
                    r = "unsure"
                res[w].append(r)
    sure = np.array([x == "right" for x in res["one photo (today)"]])
    unsure = np.array([x in ("unsure", "group") for x in res["one photo (today)"]])
    big = np.repeat(size, 2)
    animal = np.repeat([plan[i]["group"] not in ("plant", "fungus") for i in idx], 2)
    sets = {"all": np.ones(len(big), bool), "today unsure or only a group": unsure, "today wrong": ~sure & ~unsure, "small subject (box under 40% of the photo)": big < 0.4,
            "small subject, animals": (big < 0.4) & animal, "very small (under 20%)": big < 0.2}
    L = [f"## Second photo and box: exact / right group / not sure / wrong, in % ({len(idx)} sightings, with and without a country)", "", "| | " + " | ".join(f"{k} ({m.sum() // 2})" for k, m in sets.items()) + " |", "|---|" + "---|" * len(sets)]
    for w, r in res.items():
        r = np.array(r)
        L.append(f"| {w} | " + " | ".join(" / ".join(f"{100 * np.mean(r[m] == x):.0f}" for x in ("right", "group", "unsure", "wrong")) for m in sets.values()) + " |")
    md = "\n".join(L) + "\n"
    (W / "views.md").write_text(md)
    say(md)


if __name__ == "__main__":
    W.mkdir(exist_ok=True)
    stage, *rest = sys.argv[1:]
    {"pick": pick, "embed": lambda a, b: embed(int(a), int(b)), "report": report}[stage](*rest)
