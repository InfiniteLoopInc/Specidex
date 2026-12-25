#!/usr/bin/env python3
"""Turn a model tested by compare_models.py into files the app can ship.

  python tools/model_pack.py text <v2|v2.5>   species descriptions -> pack/<name>_text_f16.bin, _meta.json
                                                      (with the longer list if compare/longer.json is there)
  python tools/model_pack.py list                     the species list for build_species_data.py -> pack/species_list.json
  python tools/model_pack.py visual                   BioCLIP 2.5's image half -> pack/bioclip-2.5_int8.onnx, _int4.onnx
  python tools/model_pack.py check <file>             the shrunk model against the full one, on the test photos
  python tools/model_pack.py tune                     how sure the app must be before it names a species

Needs the results of a "Compare models" run in compare/. The files are published as the
"models" release, which build.yml puts into the app; changing model there is a one-word edit.
"""
import json
import os
import sys
import time
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare_models as c  # noqa: E402

PACK = c.ROOT / "pack"
TMP = c.ROOT / "pack_tmp"
FILE = {"v2": "bioclip-2", "v2.5": "bioclip-2.5"}
# From "tune" on 600 everyday photos, with and without a country, 30,000 species. BioCLIP 2.5 is
# overconfident as it comes; at half softness it's wrong 7% of the time instead of 14%, and exact 77%.
# (wording, softness, confidence needed, lead needed)
TUNED = {"v2": ("scientific", 1.0, 0.5, 1.6), "v2.5": ("taxonomic", 0.5, 0.5, 1.6)}
MEAN, STD = [0.48145466, 0.4578275, 0.40821073], [0.26862954, 0.26130258, 0.27577711]


def say(line=""):
    print(line, flush=True)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(line + "\n")


def plan():
    return json.loads((c.WORK / "plan.json").read_text())


def texts(model, style):
    slices = {int(f.stem.rsplit("-", 1)[1]): np.load(f) for f in c.WORK.glob(f"text-{model}-*.npz")}
    step = int(slices[0]["shards"])
    assert len(slices) == step
    full = np.zeros((len(plan()["ids"]), slices[0][style].shape[1]), np.float16)
    for k, part in slices.items():
        full[k::step] = part[style]
    return full, slices[0]["none"], float(slices[0]["scale"])


def photo_embeddings(model):
    parts = [np.load(f) for f in sorted(c.WORK.glob(f"img-{model}-*.npz"))]
    n = len(plan()["photos"])
    e = np.zeros((n,) + parts[0]["emb"].shape[1:], np.float32)
    for p in parts:
        e[p["index"]] = p["emb"]
    return e


def longer():
    f = c.WORK / "longer.json"
    return json.loads(f.read_text()) if f.exists() else {"ids": [], "info": {}}


def species_list():
    PACK.mkdir(exist_ok=True)
    p, more = plan(), longer()
    out = {"ids": p["ids"] + more["ids"], "info": p["info"] | more["info"]}
    assert len(set(out["ids"])) == len(out["ids"]) == len(out["info"])
    (PACK / "species_list.json").write_text(json.dumps(out, ensure_ascii=False))
    print(len(out["ids"]), "species in the list")


def text(model):
    style, soft, conf, lead = TUNED[model]
    from bioclip_export import NONE_PROMPTS
    PACK.mkdir(exist_ok=True)
    full, none, scale = texts(model, style)
    ids, more = plan()["ids"], longer()["ids"]
    if more:  # descriptions of the longer list, from extend_list.py text
        parts = {int(f.stem.rsplit("-", 1)[1]): np.load(f) for f in c.WORK.glob("more-v2-*.npz" if model == "v2" else "more-[0-9]*.npz")}
        step = int(parts[0]["shards"])
        assert len(parts) == step
        extra = np.zeros((len(more), full.shape[1]), np.float16)
        for k, part in parts.items():
            extra[k::step] = part[style]
        assert (np.abs(np.linalg.norm(extra.astype(np.float32), axis=1) - 1) < 0.05).all()
        full, ids = np.concatenate([full, extra]), ids + more
    np.concatenate([full, none]).astype("<f2").tofile(PACK / f"{FILE[model]}_text_f16.bin")
    (PACK / f"{FILE[model]}_meta.json").write_text(json.dumps({
        "ids": ids + [f"_none:{p}" for p in NONE_PROMPTS], "dim": int(full.shape[1]), "logit_scale": scale * soft, "min_confidence": conf, "min_lead": lead,
        "mean": MEAN, "std": STD, "size": 224, "model": c.MODELS[model], "text_style": style}))
    print(f"{model}: {full.shape[0]} species, {full.shape[1]} numbers each")


def crops(k):
    """The app's three zoom levels, as model input."""
    from PIL import Image
    img = Image.open(c.WORK / "photos" / f"{k:04d}.jpg").convert("RGB")
    w, h = img.size
    out = []
    for z in c.ZOOMS:
        s = max(1, int(min(w, h) * z))
        x = img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s)).resize((224, 224), Image.BICUBIC)
        out.append(((np.asarray(x, np.float32) / 255 - np.array(MEAN, np.float32)) / np.array(STD, np.float32)).transpose(2, 0, 1)[None])
    return out


def visual():
    import gc
    import onnx
    import torch
    from onnxruntime.quantization import QuantType, quantize_dynamic
    from onnxruntime.quantization.matmul_4bits_quantizer import MatMul4BitsQuantizer
    from bioclip_export import Visual
    PACK.mkdir(exist_ok=True)
    TMP.mkdir(exist_ok=True)
    fp32 = TMP / "fp32.onnx"
    _, m, pre, _ = c.load("v2.5")
    print("Preprocessing:", pre)
    for part in ("transformer", "token_embedding", "ln_final"):  # the text half isn't needed on the phone
        if hasattr(m, part):
            setattr(m, part, None)
    m.positional_embedding = m.text_projection = None
    gc.collect()
    with torch.no_grad():
        torch.onnx.export(Visual(m), torch.randn(1, 3, 224, 224), str(fp32), dynamo=False, input_names=["pixels"],
                          output_names=["embedding"], opset_version=17, do_constant_folding=True)
    del m
    gc.collect()
    # one tidy file of weights (over 2 GB, so they can't sit inside the .onnx)
    big = onnx.load(str(fp32))
    one = TMP / "one" / "model.onnx"
    one.parent.mkdir(exist_ok=True)
    onnx.save(big, str(one), save_as_external_data=True, all_tensors_to_one_file=True, location="weights.bin")
    for f in TMP.iterdir():
        if f.is_file():
            f.unlink()
    print("exported,", sum(f.stat().st_size for f in one.parent.iterdir()) / 1e6, "MB", flush=True)

    big = onnx.load(str(one))  # saving moved the weights out of it
    q = MatMul4BitsQuantizer(big, block_size=32, is_symmetric=True, accuracy_level=4)
    q.process()
    out4 = PACK / "bioclip-2.5_int4.onnx"
    q.model.save_model_to_file(str(out4), False)
    del q, big
    gc.collect()
    print("4-bit,", out4.stat().st_size / 1e6, "MB", flush=True)
    out8 = PACK / "bioclip-2.5_int8.onnx"
    quantize_dynamic(str(one), str(out8), weight_type=QuantType.QInt8, per_channel=True, op_types_to_quantize=["MatMul"])
    print("8-bit,", out8.stat().st_size / 1e6, "MB", flush=True)


def check(path):
    import onnxruntime as ort
    p = plan()
    want = photo_embeddings("v2.5")
    full, none, scale = texts("v2.5", TUNED["v2.5"][0])
    scale *= TUNED["v2.5"][1]
    mat = np.concatenate([full, none]).astype(np.float32)
    so = ort.SessionOptions()
    so.intra_op_num_threads = os.cpu_count() or 2
    s = ort.InferenceSession(str(path), so)
    ks = [k for k, x in enumerate(p["photos"]) if x["set"] == "everyday"][: int(os.environ.get("CHECK", 240))]
    sims, same, times, ok_full, ok_small = [], 0, [], 0, 0
    for k in ks:
        t0 = time.time()
        e = np.stack([s.run(None, {"pixels": x})[0][0] for x in crops(k)])
        times.append(time.time() - t0)
        sims.append((e * want[k]).sum(1).min())

        def best(v):
            lg = scale * (v @ mat.T)
            q = np.exp(lg - lg.max(axis=1, keepdims=True))
            i = int(np.argmax((q / q.sum(axis=1, keepdims=True)).mean(axis=0)))
            return p["ids"][i] if i < len(p["ids"]) else None

        a, b = best(want[k]), best(e)
        same += a == b
        ok_full += a in p["photos"][k]["names"]
        ok_small += b in p["photos"][k]["names"]
    n = len(ks)
    say(f"**{Path(path).name}**: {Path(path).stat().st_size / 1e6:.0f} MB, {np.median(times):.1f} s per photo here. "
        f"Similarity to the full model: median {np.median(sims):.3f}, worst {min(sims):.3f}. Same best guess on {100 * same / n:.0f}% of {n} photos. "
        f"Best guess right: full {100 * ok_full / n:.1f}%, shrunk {100 * ok_small / n:.1f}%.")


def tune():
    """Try many settings on the everyday photos, averaged over with and without a country."""
    p = plan()
    ids, info, photos, n = p["ids"], p["info"], p["photos"], len(p["ids"])
    allowed, by_key = set(ids), defaultdict(set)
    for i in ids:
        if info[i].get("key"):
            by_key[str(info[i]["key"])].add(i)
    truth = [{x for x in q["names"] if x in allowed} | by_key.get(str(q["key"]), set()) for q in photos]
    masks = {}

    def mask(country):
        if country not in masks:
            masks[country] = np.array([c.OTHER_COUNTRY if info[i].get("countries") and country not in info[i]["countries"] else 1.0 for i in ids])
        return masks[country]

    ev = [k for k, q in enumerate(photos) if q["set"] == "everyday"]
    for model in ("v2", "v2.5"):
        emb = photo_embeddings(model)
        for size in ((20000, n) if model == "v2" else (n,)):
            say(f"\n### {c.NAMES[model]}, {size:,} species\n")
            say("| Wording | Softness | Confidence | Lead | Exact | Right group | Not sure | Wrong | Wrong on unlisted species |")
            say("|---|---|---|---|---|---|---|---|---|")
            for style in ("scientific", "taxonomic"):
                full, none, scale = texts(model, style)
                mat = np.concatenate([full[:size], none]).astype(np.float32)
                for soft in (1.0, 0.8, 0.65, 0.5):
                    rows = {}
                    for k in ev:
                        lg = scale * soft * (emb[k] @ mat.T)
                        q = np.exp(lg - lg.max(axis=1, keepdims=True))
                        probs = (q / q.sum(axis=1, keepdims=True)).mean(axis=0)
                        for hint in (0, 1):
                            v = probs.copy()
                            if hint:
                                v[:size] *= mask(photos[k]["country"])[:size]
                                v /= v.sum()
                            best = [(ids[i], float(v[i])) for i in np.argsort(-v)[:30] if i < size]
                            rows[k, hint] = [(i, s) for i, s in best if s >= best[0][1] * c.CUTOFF][:6] if best else []
                    for conf in (0.4, 0.5, 0.6, 0.7, 0.8):
                        for lead in (1.6, 2.5):
                            t, out = Counter(), 0
                            for k in ev:
                                for hint in (0, 1):
                                    what, ans = c.decide(rows[k, hint], info, conf, lead)
                                    q = photos[k]
                                    if what == "exact":
                                        r = "right" if ans in truth[k] else "wrong"
                                    elif what == "group":
                                        r = "group" if ans in {q["genus"], q["family"], q["order"], q["class"]} | {x.split()[0] for x in q["names"]} else "wrong"
                                    else:
                                        r = "unsure"
                                    t[r] += 1
                                    out += r == "wrong" and not truth[k]
                            m = 2 * len(ev)
                            say(f"| {style} | {soft} | {conf} | {lead} | {100 * t['right'] / m:.1f}% | {100 * t['group'] / m:.1f}% | "
                                f"{100 * t['unsure'] / m:.1f}% | {100 * t['wrong'] / m:.1f}% | {100 * out / m:.1f}% |")


if __name__ == "__main__":
    stage, *rest = sys.argv[1:]
    {"text": text, "list": species_list, "visual": visual, "check": check, "tune": tune}[stage](*rest)
