#!/usr/bin/env python3
"""Measure how well Specidex identifies real photos.

Downloads expert-verified ("research grade") photos from iNaturalist for a random
sample of species the app knows, runs them through the same steps the app uses
(Classifier.kt: three zoom levels, the general model's check, confidence rules)
and reports how often the answer is right.

Run after fetch_models.py and build_species_data.py:
    python tools/eval_accuracy.py --per-group 50 --photos 2
"""
import argparse
import io
import json
import os
import random
import sys
import time
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image
from ai_edge_litert.interpreter import Interpreter

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
UA = "Specidex-accuracy-test/1.0 (https://github.com/InfiniteLoopInc/specidex)"

# --- keep in sync with Classifier.kt -------------------------------------------
ZOOMS = [1.0, 0.7, 0.45]
MIN_CONFIDENCE = 0.5
MIN_LEAD = 1.6
CUTOFF = 0.15
GATES = {"birds": (["bird"], 0.02), "insects": (["insect"], 0.05), "plants": (["none"], 0.2)}
MODELS = ["birds", "insects", "plants", "general"]
# --------------------------------------------------------------------------------

DB = json.loads((ASSETS / "species.json").read_text())
SP = DB["species"]
_interp = {}


def ref(model, i):
    r = DB["models"][model][i] if i < len(DB["models"][model]) else None
    if r is None:
        return None
    return r if isinstance(r, str) else r[0]


def run(model, img, naive):
    it = _interp.get(model)
    if it is None:
        it = Interpreter(str(ASSETS / "models" / f"{model}.tflite"), num_threads=2)
        it.allocate_tensors()
        _interp[model] = it
    inp, out = it.get_input_details()[0], it.get_output_details()[0]
    h, w = inp["shape"][1], inp["shape"][2]
    if naive:  # plain bilinear without antialiasing, like one big Bitmap.createScaledBitmap
        a = np.asarray(img, dtype=np.float32)
        ys = np.clip((np.arange(h) + 0.5) * a.shape[0] / h - 0.5, 0, a.shape[0] - 1)
        xs = np.clip((np.arange(w) + 0.5) * a.shape[1] / w - 0.5, 0, a.shape[1] - 1)
        y0, x0 = np.floor(ys).astype(int), np.floor(xs).astype(int)
        y1, x1 = np.minimum(y0 + 1, a.shape[0] - 1), np.minimum(x0 + 1, a.shape[1] - 1)
        fy, fx = (ys - y0)[:, None, None], (xs - x0)[None, :, None]
        top = a[y0][:, x0] * (1 - fx) + a[y0][:, x1] * fx
        bot = a[y1][:, x0] * (1 - fx) + a[y1][:, x1] * fx
        x = (top * (1 - fy) + bot * fy).round().astype(np.uint8)
    else:
        x = np.asarray(img.resize((w, h), Image.BILINEAR), dtype=np.uint8)
    it.set_tensor(inp["index"], x[None].astype(inp["dtype"]))
    it.invoke()
    y = it.get_tensor(out["index"])[0].astype(np.float32)
    scale, zero = out["quantization"]
    p = (y - zero) * (scale or 1 / 255)
    if (p < 0).any() or p.sum() > 1.5:
        p = np.exp(p - p.max()); p /= p.sum()
    return p


def crops(img):
    w, h = img.size
    out = []
    for z in ZOOMS:
        s = max(1, int(min(w, h) * z))
        out.append(img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s)))
    return out


def rank(img, naive=False):
    cs = crops(img)
    avg = {m: np.mean([run(m, c, naive) for c in cs], axis=0) for m in MODELS}
    mass = defaultdict(float)
    for i, v in enumerate(avg["general"]):
        r = ref("general", i)
        mass[SP[r]["group"] if r and r in SP else "none"] += float(v)
    best = {}
    for m in MODELS:
        p = avg[m]
        if m == "general":
            wgt = 1.0
        else:
            groups, floor = GATES[m]
            wgt = min(1.0, (sum(mass[g] for g in groups) + floor) / 0.5)
        for i in np.argsort(-p)[:8]:
            s = float(p[i]) * wgt
            r = ref(m, i)
            if s < 0.02 or not r or r not in SP:
                continue
            if r not in best or best[r] < s:
                best[r] = s
    ranked = sorted(best.items(), key=lambda x: -x[1])
    if not ranked:
        return []
    top = ranked[0][1]
    return [(r, s) for r, s in ranked if s >= top * CUTOFF][:6]


# --- BioCLIP (keep in sync with BioClip.kt) ----------------------------------------
BIO = None


def bioclip(path="visual_int8.onnx"):
    global BIO
    if BIO is None:
        import onnxruntime as ort
        d = ASSETS / "bioclip"
        meta = json.loads((d / "meta.json").read_text())
        text = np.fromfile(d / "text_f16.bin", dtype="<f2").astype(np.float32).reshape(len(meta["ids"]), meta["dim"])
        so = ort.SessionOptions()
        so.intra_op_num_threads = 2
        BIO = {"meta": meta, "text": text, "sess": ort.InferenceSession(str(d / path), so)}
    return BIO


def bioclip_embed(img):
    """Image embeddings for the app's three zoom levels."""
    b = bioclip()
    meta = b["meta"]
    mean = np.array(meta["mean"], np.float32)
    std = np.array(meta["std"], np.float32)
    out = []
    for c in crops(img):
        x = np.asarray(c.resize((meta["size"],) * 2, Image.BICUBIC), np.float32) / 255.0
        x = ((x - mean) / std).transpose(2, 0, 1)[None]
        out.append(b["sess"].run(None, {"pixels": x})[0][0])
    return out


_COUNTRY_MASKS = {}


def country_mask(country):
    """1 for species recorded in the country (or with no country data), 0 otherwise."""
    if country not in _COUNTRY_MASKS:
        ids = bioclip()["meta"]["ids"]
        _COUNTRY_MASKS[country] = np.array(
            [0.0 if (i in SP and SP[i].get("countries") and country not in SP[i]["countries"]) else 1.0 for i in ids],
            np.float32)
    return _COUNTRY_MASKS[country]


def bioclip_rank(embs, text=None, country=None, other=0.1):
    """other: weight for species not recorded in the country (1 = ignore the country)."""
    b = bioclip()
    meta = b["meta"]
    text = b["text"] if text is None else text
    probs = 0
    for e in embs:
        logits = meta["logit_scale"] * (text @ e)
        p = np.exp(logits - logits.max())
        probs = probs + p / p.sum() / len(embs)
    if country and other < 1:
        m = country_mask(country)
        probs = probs * (m + (1 - m) * other)
        probs = probs / probs.sum()
    ranked = []
    for i in np.argsort(-probs)[:30]:
        sid = meta["ids"][i]
        if sid.startswith("_none:") or sid not in SP:
            continue
        ranked.append((sid, float(probs[i])))
    if not ranked:
        return []
    top = ranked[0][1]
    return [(r, s) for r, s in ranked if s >= top * CUTOFF][:6]


def text_variants():
    d = ROOT / "tools" / ".bioclip_cache" / "text_variants"
    if not d.exists():
        return {}
    dim = bioclip()["meta"]["dim"]
    return {p.stem: np.fromfile(p, dtype="<f2").astype(np.float32).reshape(-1, dim) for p in sorted(d.glob("*.bin"))}


# --- BioCLIP 2 (candidate upgrade, full precision, PyTorch) -------------------------------
BIO2 = None


def bioclip2():
    global BIO2
    if BIO2 is None:
        import torch
        import open_clip
        sys.path.insert(0, str(ROOT / "tools"))
        from bioclip_export import prompts
        torch.set_num_threads(os.cpu_count() or 2)
        model, _, pre = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip-2")
        tok = open_clip.get_tokenizer("hf-hub:imageomics/bioclip-2")
        model.eval()
        ids = [i for i in bioclip()["meta"]["ids"] if not i.startswith("_none:")]
        rows = []
        with torch.no_grad():
            texts = [prompts(i, SP[i])["mixed"] for i in ids]
            for k in range(0, len(texts), 256):
                t = model.encode_text(tok(texts[k:k + 256]))
                rows.append((t / t.norm(dim=-1, keepdim=True)).numpy())
        n = sum(p.numel() for p in model.visual.parameters())
        BIO2 = {"model": model, "pre": pre, "ids": ids, "text": np.concatenate(rows),
                "scale": float(model.logit_scale.exp()), "params": n}
        print(f"BioCLIP 2: image encoder {n/1e6:.0f}M parameters, {len(ids)} species")
    return BIO2


def bioclip2_rank(img, country=None, other=0.1):
    import torch
    b = bioclip2()
    probs = 0
    with torch.no_grad():
        for c in crops(img):
            e = b["model"].encode_image(b["pre"](c)[None])
            e = (e / e.norm(dim=-1, keepdim=True))[0].numpy()
            lg = b["scale"] * (b["text"] @ e)
            q = np.exp(lg - lg.max())
            probs = probs + q / q.sum() / len(ZOOMS)
    if country and other < 1:
        m = np.array([0.0 if (SP[i].get("countries") and country not in SP[i]["countries"]) else 1.0 for i in b["ids"]],
                     np.float32)
        probs = probs * (m + (1 - m) * other)
        probs = probs / probs.sum()
    ranked = [(b["ids"][i], float(probs[i])) for i in np.argsort(-probs)[:30]]
    top = ranked[0][1]
    return [(r, s) for r, s in ranked if s >= top * CUTOFF][:6]


SPECIES_RANKS = {"SPECIES", "SUBSPECIES", "VARIETY", "FORM"}


def is_species(r):
    s = SP[r]
    return s.get("rank") in SPECIES_RANKS or (s.get("rank") is None and len(r.split()) >= 2)


def genus_of(r):
    s = SP[r]
    if s.get("rank") == "GENUS":
        return r
    return r.split()[0] if is_species(r) else None


def decide(ranked, min_conf=MIN_CONFIDENCE, min_lead=MIN_LEAD):
    """Mirror of Classifier.identify. Returns (kind, answer) with kind exact | group | none."""
    if not ranked:
        return "none", None
    top = next(((r, s) for r, s in ranked if is_species(r)), None)
    if top:
        rival = max([s for r, s in ranked if r != top[0]
                     and not (not is_species(r) and SP[r].get("order") == SP[top[0]].get("order"))], default=0)
        if top[1] >= min_conf and top[1] >= rival * min_lead:
            return "exact", top[0]
    keys = [("genus", genus_of), ("family", lambda r: SP[r].get("family")),
            ("order", lambda r: SP[r].get("order")), ("class", lambda r: SP[r].get("class"))]
    for _, key in keys:
        sums = defaultdict(float)
        for r, s in ranked:
            k = key(r)
            if k:
                sums[k] += s
        if sums:
            taxon, total = max(sums.items(), key=lambda x: x[1])
            if total >= min_conf:
                return "group", taxon
    return "none", None


def identify(img, naive=False):
    ranked = rank(img, naive)
    kind, ans = decide(ranked)
    return kind, ans, ranked


def outcome(kind, ans, sid):
    t = SP[sid]
    if kind == "exact":
        return "right" if ans == sid else "wrong"
    if kind == "group":
        return "group-right" if ans in (sid.split()[0], t.get("family"), t.get("order"), t.get("class")) else "group-wrong"
    return "not-sure"


# --- iNaturalist ------------------------------------------------------------------
def get(url, as_json=True):
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=40) as r:
                data = r.read()
            return json.loads(data) if as_json else data
        except Exception:  # noqa: BLE001
            time.sleep(2 * (attempt + 1))
    return None


INAT_DATASET = "50c9509d-22c7-4a22-a47d-8c48425ef4a7"  # iNaturalist research-grade observations on GBIF


PHOTO_YEAR = os.environ.get("PHOTO_YEAR")  # e.g. 2026: only photos newer than the models' training data


def gbif_photos(sci, n):
    """iNaturalist research-grade photos via GBIF, with the country each was taken in."""
    params = {"scientificName": sci, "datasetKey": INAT_DATASET, "mediaType": "StillImage", "limit": 40}
    if PHOTO_YEAR:
        params["year"] = PHOTO_YEAR
    q = urllib.parse.urlencode(params)
    d = get(f"https://api.gbif.org/v1/occurrence/search?{q}")
    out = []
    for o in (d or {}).get("results", []):
        media = [m for m in o.get("media", []) if m.get("identifier")]
        if not media or not o.get("countryCode"):
            continue
        if not (o.get("species") or o.get("scientificName", "")).lower().startswith(sci.lower()):
            continue
        url = media[0]["identifier"].replace("/original.", "/medium.")
        out.append((url, o["countryCode"]))
        if len(out) >= n:
            break
    return out


def inat_photos(sci, n):
    q = urllib.parse.urlencode({
        "taxon_name": sci, "quality_grade": "research", "photos": "true",
        "per_page": 30, "order_by": "votes",
    })
    d = get(f"https://api.inaturalist.org/v1/observations?{q}")
    time.sleep(1.0)  # iNaturalist asks for <= 1 request/second
    urls = []
    for o in (d or {}).get("results", []):
        t = (o.get("taxon") or {}).get("name", "")
        if not t.lower().startswith(sci.lower()) or not o.get("photos"):
            continue
        urls.append(o["photos"][0]["url"].replace("/square.", "/medium."))
        if len(urls) >= n:
            break
    return urls


def sample_species(per_group, seed):
    rnd = random.Random(seed)
    pools = {}
    for model, group in (("birds", "bird"), ("insects", "insect"), ("plants", "plant"), ("general", "other animal")):
        ids = {ref(model, i) for i in range(len(DB["models"][model]))}
        ids = sorted(r for r in ids if r and r in SP and len(r.split()) == 2 and "×" not in r)
        if model == "general":
            ids = [r for r in ids if SP[r]["group"] not in ("bird", "insect")]
        pools[group] = rnd.sample(ids, min(per_group, len(ids)))
    return pools


def table(title, rows, groups):
    order = ["right", "group-right", "not-sure", "group-wrong", "wrong"]
    lines = [f"### {title}", "",
             "| Group | Photos | " + " | ".join(order) + " | Top guess right | In top 3 |",
             "|---|---|" + "---|" * len(order) + "---|---|"]
    for g in groups + ["ALL"]:
        rs = [r for r in rows if g == "ALL" or r["group"] == g]
        if not rs:
            continue
        c = Counter(r["outcome"] for r in rs)
        pct = lambda n: f"{100 * n / len(rs):.0f}%"  # noqa: E731
        lines.append(f"| {g} | {len(rs)} | " + " | ".join(pct(c[o]) for o in order)
                     + f" | {pct(sum(r['top1_right'] for r in rs))} | {pct(sum(r['top3_right'] for r in rs))} |")
    return lines + [""]


def score(ranked, sid, group, url, label):
    kind, ans = decide(ranked)
    return {
        "pipeline": label, "group": group, "species": sid, "common": SP[sid]["common"], "url": url,
        "outcome": outcome(kind, ans, sid),
        "answer": SP[ans]["common"] if kind == "exact" else ans,
        "top1_right": bool(ranked) and ranked[0][0] == sid,
        "top3_right": sid in [r for r, _ in ranked[:3]],
        "ranked": [[r, round(v, 4)] for r, v in ranked],
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--per-group", type=int, default=50)
    ap.add_argument("--photos", type=int, default=2)
    ap.add_argument("--seed", type=int, default=7)
    ap.add_argument("--new", type=int, default=60, help="extra species only BioCLIP knows")
    args = ap.parse_args()
    has_bio = (ASSETS / "bioclip" / "meta.json").exists()

    pools = sample_species(args.per_group, args.seed)
    if has_bio and args.new:
        known = {ref(m, i) for m in MODELS for i in range(len(DB["models"][m]))}
        bio_ids = set(bioclip()["meta"]["ids"])
        extra = sorted(r for r in bio_ids if r in SP and r not in known and SP[r].get("inat"))
        pools["new to BioCLIP"] = random.Random(args.seed).sample(extra, min(args.new, len(extra)))
    jobs = []
    for group, ids in pools.items():
        for sid in ids:
            for url, country in gbif_photos(sid, args.photos):
                jobs.append((group, sid, url, country))
    print(f"{len(jobs)} photos for {sum(len(v) for v in pools.values())} species")

    def load(job):
        data = get(job[2], as_json=False)
        try:
            return job, Image.open(io.BytesIO(data)).convert("RGB") if data else None
        except Exception:  # noqa: BLE001
            return job, None

    with ThreadPoolExecutor(8) as ex:
        loaded = [x for x in ex.map(load, jobs) if x[1] is not None]

    old_rows, bio_rows, bio_time = [], [], []
    variants = text_variants() if has_bio else {}
    variant_rows = defaultdict(list)
    country_rows = defaultdict(list)
    bio2_time = []
    for (group, sid, url, country), img in loaded:
        if group != "new to BioCLIP":
            old_rows.append(score(rank(img), sid, group, url, "current"))
        if has_bio:
            t0 = time.time()
            embs = bioclip_embed(img)
            ranked = bioclip_rank(embs)
            bio_time.append(time.time() - t0)
            bio_rows.append(score(ranked, sid, group, url, "bioclip"))
            for style, text in variants.items():
                variant_rows[style].append(score(bioclip_rank(embs, text), sid, group, url, style))
            if os.environ.get("BIOCLIP2"):
                t0 = time.time()
                country_rows["bioclip2"].append(score(bioclip2_rank(img), sid, group, url, "bioclip2"))
                bio2_time.append(time.time() - t0)
                country_rows["bioclip2+country"].append(score(bioclip2_rank(img, country), sid, group, url, "bioclip2+c"))
            for other in (0.3, 0.1, 0.03, 0.0):
                country_rows[other].append(score(bioclip_rank(embs, country=country, other=other), sid, group, url,
                                                 f"country {other}"))

    groups = [g for g in pools if g != "new to BioCLIP"]
    lines = ["## Specidex accuracy test", "",
             f"{len(loaded)} research-grade iNaturalist photos, {args.photos} per species, seed {args.seed}"
             + (f", taken in {PHOTO_YEAR}" if PHOTO_YEAR else "") + ".", ""]
    lines += table("Current models (TFLite)", old_rows, groups)
    if has_bio:
        lines += table(f"BioCLIP ({len(bioclip()['meta']['ids'])} species)", bio_rows, list(pools))
        lines += [f"BioCLIP time per photo on the test machine (3 zoom levels): "
                  f"{1000 * np.median(bio_time):.0f} ms median", ""]
        if country_rows:
            lines += ["### BioCLIP with a country hint (country where each photo was taken)", "",
                      "Species not recorded in that country get their score multiplied by the weight.", "",
                      "| Weight for other species | right | group-right | not-sure | wrong (any) | Top guess right | In top 3 |",
                      "|---|---|---|---|---|---|---|"]
            nums = sorted(((k, v) for k, v in country_rows.items() if not isinstance(k, str)), reverse=True)
            named = [(k, v) for k, v in country_rows.items() if isinstance(k, str)]
            for other, rs in [(1.0, bio_rows)] + nums + named:
                c = Counter(r["outcome"] for r in rs)
                n = max(1, len(rs))
                label = {"bioclip2": "**BioCLIP 2**, no hint", "bioclip2+country": "**BioCLIP 2** + country 0.1"}.get(other, other)
                lines.append(f"| {'no hint' if other == 1.0 else label} | {100*c['right']/n:.0f}% | {100*c['group-right']/n:.0f}% | "
                             f"{100*c['not-sure']/n:.0f}% | {100*(c['wrong']+c['group-wrong'])/n:.0f}% | "
                             f"{100*sum(r['top1_right'] for r in rs)/n:.0f}% | {100*sum(r['top3_right'] for r in rs)/n:.0f}% |")
            if bio2_time:
                lines.append(f"\nBioCLIP 2: {bioclip2()['params']/1e6:.0f}M-parameter image encoder (~{bioclip2()['params']/1e6:.0f} MB at 8-bit); "
                             f"{1000*np.median(bio2_time):.0f} ms per photo on the test machine (full precision, 3 zoom levels)")
            lines.append("")
        if variant_rows:
            lines += ["### BioCLIP description styles (all photos)", "",
                      "| Style | right | group-right | not-sure | wrong (any) | Top guess right | In top 3 |",
                      "|---|---|---|---|---|---|---|"]
            for style, rs in variant_rows.items():
                c = Counter(r["outcome"] for r in rs)
                n = max(1, len(rs))
                lines.append(f"| {style} | {100*c['right']/n:.0f}% | {100*c['group-right']/n:.0f}% | "
                             f"{100*c['not-sure']/n:.0f}% | {100*(c['wrong']+c['group-wrong'])/n:.0f}% | "
                             f"{100*sum(r['top1_right'] for r in rs)/n:.0f}% | {100*sum(r['top3_right'] for r in rs)/n:.0f}% |")
            lines.append("")

    # Sweep on what the app does: BioCLIP with the country hint (weight 0.1) when available.
    rows = country_rows.get(0.1) or bio_rows or old_rows
    lines += ["### Confidence settings (" + ("BioCLIP + country hint" if country_rows.get(0.1) else "BioCLIP" if bio_rows else "current") + ")", "",
              "| min confidence | min lead | right | group-right | not-sure | wrong (any) |", "|---|---|---|---|---|---|"]
    for mc in (0.3, 0.35, 0.4, 0.45, 0.5, 0.6):
        for ml in (1.2, 1.6, 2.0, 3.0):
            c = Counter(outcome(*decide([tuple(x) for x in r["ranked"]], mc, ml), r["species"]) for r in rows)
            n = max(1, len(rows))
            mark = " ←" if (mc, ml) == (MIN_CONFIDENCE, MIN_LEAD) else ""
            lines.append(f"| {mc} | {ml} | {100*c['right']/n:.0f}% | {100*c['group-right']/n:.0f}% | "
                         f"{100*c['not-sure']/n:.0f}% | {100*(c['wrong']+c['group-wrong'])/n:.0f}%{mark} |")
    lines += ["", "### Confident but wrong (" + ("BioCLIP" if bio_rows else "current") + ")", ""]
    for r in [r for r in rows if r["outcome"] == "wrong"][:40]:
        lines.append(f"- {r['common']} ({r['species']}) → said **{r['answer']}** [photo]({r['url']})")
    report = "\n".join(lines)
    print(report)
    Path("accuracy.md").write_text(report)
    Path("accuracy.json").write_text(json.dumps(old_rows + bio_rows, indent=1))
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(report + "\n")


if __name__ == "__main__":
    main()
