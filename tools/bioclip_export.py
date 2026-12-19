#!/usr/bin/env python3
"""Prepare BioCLIP (https://huggingface.co/imageomics/bioclip, MIT licence) for the phone.

Writes app/src/main/assets/bioclip/:
  visual_int8.onnx   image encoder, 8-bit weights (~90 MB) for ONNX Runtime on Android
  text_f16.bin       one 512-number "description" per species (float16, row-major)
  meta.json          species id for each row, embedding size and score scale

BioCLIP compares a photo's embedding with an embedding of each species' text
description, so the species list can be anything; it is taken from species.json.
Run after build_species_data.py.  Set BIOCLIP_FP32=1 to also keep the full-size model.
"""
import json
import os
import sys
from pathlib import Path

import numpy as np
import torch
import open_clip

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
OUT = ASSETS / "bioclip"
WORK = Path(__file__).resolve().parent / ".bioclip_cache"
# BioCLIP 2 (ViT-L/14, MIT): 79% exact vs 44% for BioCLIP in the 2026-photo accuracy test.
HUB = os.environ.get("BIOCLIP_HUB", "hf-hub:imageomics/bioclip-2")
# Input size and normalisation, read from the model's own preprocessing config in main().
PRE = {"size": 224, "mean": [0.48145466, 0.4578275, 0.40821073], "std": [0.26862954, 0.26130258, 0.27577711]}
SPECIES_RANKS = {"SPECIES", "SUBSPECIES", "VARIETY", "FORM"}

# Non-organism descriptions. If one of these wins, the photo probably shows no
# living thing (a bare wall, a hand), and the app answers "not sure".
NONE_PROMPTS = [
    "a photo of a wall.", "a photo of a floor.", "a photo of the ground.", "a photo of the sky.",
    "a photo of a person.", "a photo of a hand.", "a photo of a building.", "a photo of a car.",
    "a photo of food on a plate.", "a photo of a phone screen.", "a photo of furniture.",
    "a blurry photo.",
]


def prompts(sid, s):
    """Descriptions in the styles BioCLIP was trained on ("mixed text types")."""
    parts = [s.get("kingdom"), s.get("phylum"), s.get("class"), s.get("order"), s.get("family")]
    taxo = " ".join([p for p in parts if p] + sid.split())
    common = s.get("common") or ""
    if not common or common.lower() == sid.lower() or common.startswith("Unidentified"):
        common = ""
    return {
        "mixed": f"a photo of {taxo} with common name {common.lower()}." if common else f"a photo of {taxo}.",
        "taxonomic": f"a photo of {taxo}.",
        "scientific": f"a photo of {sid}.",
        "common": f"a photo of {common.lower()}." if common else f"a photo of {sid}.",
    }


# Which description style the app uses; the accuracy test compares all of them.
TEXT_STYLE = os.environ.get("BIOCLIP_TEXT", "mixed")


class Visual(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, pixels):
        f = self.model.encode_image(pixels)
        return f / f.norm(dim=-1, keepdim=True)


def check_images():
    """A few real, expert-verified photos to compare the exported model with the original."""
    import io
    import urllib.request
    from PIL import Image
    imgs = []
    for taxon in ("Pica pica", "Danaus plexippus", "Taraxacum officinale", "Vulpes vulpes"):
        try:
            req = urllib.request.Request(
                "https://api.inaturalist.org/v1/observations?quality_grade=research&photos=true&per_page=1"
                f"&order_by=votes&taxon_name={taxon.replace(' ', '%20')}", headers={"User-Agent": "Specidex-build"})
            url = json.loads(urllib.request.urlopen(req, timeout=30).read())["results"][0]["photos"][0]["url"]
            data = urllib.request.urlopen(url.replace("/square.", "/medium."), timeout=30).read()
            imgs.append((taxon, Image.open(io.BytesIO(data)).convert("RGB")))
        except Exception as e:  # noqa: BLE001
            print("check image failed:", taxon, e)
    return imgs


def to_input(img):
    mean = np.array(PRE["mean"], np.float32)
    std = np.array(PRE["std"], np.float32)
    w, h = img.size
    side = min(w, h)
    img = img.crop(((w - side) // 2, (h - side) // 2, (w - side) // 2 + side, (h - side) // 2 + side))
    from PIL import Image
    x = np.asarray(img.resize((PRE["size"], PRE["size"]), Image.BICUBIC), np.float32) / 255.0
    return ((x - mean) / std).transpose(2, 0, 1)[None].astype(np.float32)


def onnx_embed(path, x):
    import onnxruntime as ort
    return ort.InferenceSession(str(path)).run(None, {"pixels": x})[0][0]


def export_visual(model):
    """Export to ONNX and shrink to 8-bit, checking the result still matches the original."""
    from onnxruntime.quantization import QuantType, quantize_dynamic
    WORK.mkdir(parents=True, exist_ok=True)
    fp32 = WORK / "visual_fp32.onnx"
    int8 = WORK / "visual_int8.onnx"
    if not int8.exists():
        dummy = torch.randn(1, 3, PRE["size"], PRE["size"])
        kw = dict(input_names=["pixels"], output_names=["embedding"], opset_version=17, do_constant_folding=True)
        try:
            torch.onnx.export(Visual(model), dummy, str(fp32), dynamo=False, **kw)
        except TypeError:  # older torch without the dynamo flag
            torch.onnx.export(Visual(model), dummy, str(fp32), **kw)

        imgs = check_images()
        xs = [to_input(img) for _, img in imgs]
        with torch.no_grad():
            ref = [Visual(model)(torch.from_numpy(x))[0].numpy() for x in xs]
        sims = [float(np.dot(r, onnx_embed(fp32, x))) for r, x in zip(ref, xs)]
        print("fp32 ONNX vs PyTorch similarity:", [round(v, 4) for v in sims])
        if min(sims, default=1) < 0.99:
            sys.exit("ONNX export does not match PyTorch")

        options = [
            dict(per_channel=True, op_types_to_quantize=["MatMul"]),
            dict(per_channel=False, op_types_to_quantize=["MatMul"]),
            dict(per_channel=True, reduce_range=True, op_types_to_quantize=["MatMul"]),
            dict(per_channel=True),
        ]
        best = None
        for opt in options:
            tmp = WORK / "visual_try.onnx"
            quantize_dynamic(str(fp32), str(tmp), weight_type=QuantType.QInt8, **opt)
            sims = [float(np.dot(r, onnx_embed(tmp, x))) for r, x in zip(ref, xs)]
            worst = min(sims, default=0)
            print(f"int8 {opt}: similarity {[round(v, 4) for v in sims]}, {tmp.stat().st_size/1e6:.0f} MB")
            if best is None or worst > best[0]:
                best = (worst, opt)
                tmp.replace(int8)
            if worst >= 0.97:
                break
        print(f"Chose {best[1]} (worst similarity {best[0]:.4f})")
        if best[0] < 0.9:
            sys.exit("8-bit model differs too much from the original")
        print(f"Exported image encoder: fp32 {fp32.stat().st_size/1e6:.0f} MB, int8 {int8.stat().st_size/1e6:.0f} MB")
        if not os.environ.get("BIOCLIP_FP32"):
            fp32.unlink()  # 1.2 GB for BioCLIP 2: keep the build cache small
            for extra in WORK.glob("*.onnx.data"):
                extra.unlink()
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "visual_int8.onnx").write_bytes(int8.read_bytes())
    if os.environ.get("BIOCLIP_FP32") and fp32.exists():
        (OUT / "visual_fp32.onnx").write_bytes(fp32.read_bytes())
    return model


def zero_shot_check(model, tokenizer, ids, emb, logit_scale):
    """Print what the original (PyTorch) BioCLIP says about the check photos."""
    for taxon, img in check_images():
        with torch.no_grad():
            e = Visual(model)(torch.from_numpy(to_input(img)))[0].numpy()
        p = emb[:len(ids)].astype(np.float32) @ e * logit_scale
        top = np.argsort(-p)[:3]
        print(f"  check {taxon}: " + ", ".join(ids[i] for i in top))


def main():
    db = json.loads((ASSETS / "species.json").read_text())
    sp = db["species"]
    ids = sorted(sid for sid, s in sp.items()
                 if (s.get("rank") in SPECIES_RANKS or (s.get("rank") is None and len(sid.split()) >= 2))
                 and "×" not in sid)
    if len(ids) < 100:
        sys.exit("Too few species in species.json")

    torch.set_num_threads(os.cpu_count() or 2)
    model, _, _ = open_clip.create_model_and_transforms(HUB)
    tokenizer = open_clip.get_tokenizer(HUB)
    try:
        cfg = open_clip.get_model_preprocess_cfg(model)
        size = cfg.get("size", PRE["size"])
        PRE.update(size=size[0] if isinstance(size, (list, tuple)) else int(size),
                   mean=list(cfg.get("mean", PRE["mean"])), std=list(cfg.get("std", PRE["std"])))
    except Exception as e:  # noqa: BLE001
        print("Using default CLIP preprocessing:", e)
    print(f"{HUB}: {PRE['size']}px, mean {PRE['mean']}, std {PRE['std']}")
    model.eval()
    export_visual(model)

    def encode(texts):
        rows = []
        with torch.no_grad():
            for i in range(0, len(texts), 256):
                t = model.encode_text(tokenizer(texts[i:i + 256]))
                rows.append((t / t.norm(dim=-1, keepdim=True)).numpy())
        return np.concatenate(rows)

    per_style = [prompts(sid, sp[sid]) for sid in ids]
    none = encode(NONE_PROMPTS)
    # App builds only need one style; the accuracy test sets BIOCLIP_VARIANTS=1 to compare them all.
    all_styles = bool(os.environ.get("BIOCLIP_VARIANTS")) or TEXT_STYLE == "ensemble"
    styles = {}
    for style in ("mixed", "taxonomic", "scientific", "common"):
        if all_styles or style == TEXT_STYLE:
            styles[style] = encode([p[style] for p in per_style])
    if all_styles:
        ens = sum(styles.values())
        styles["ensemble"] = ens / np.linalg.norm(ens, axis=1, keepdims=True)
    variants = WORK / "text_variants"
    variants.mkdir(parents=True, exist_ok=True)
    for style, m in styles.items():
        np.concatenate([m, none]).astype("<f2").tofile(variants / f"{style}.bin")
    emb = np.concatenate([styles[TEXT_STYLE], none]).astype("<f2")
    emb.tofile(OUT / "text_f16.bin")
    texts = [per_style[0][TEXT_STYLE if TEXT_STYLE != "ensemble" else "mixed"]]
    meta = {
        "ids": ids + [f"_none:{p}" for p in NONE_PROMPTS],
        "dim": int(emb.shape[1]),
        "logit_scale": float(model.logit_scale.exp().item()),
        "mean": PRE["mean"],
        "std": PRE["std"],
        "size": PRE["size"],
        "model": HUB,
        "text_style": TEXT_STYLE,
    }
    (OUT / "meta.json").write_text(json.dumps(meta))
    zero_shot_check(model, tokenizer, ids, emb, meta["logit_scale"])
    print(f"BioCLIP ({TEXT_STYLE} descriptions): {len(ids)} species + {len(NONE_PROMPTS)} non-organism prompts, "
          f"text {emb.nbytes/1e6:.1f} MB, logit scale {meta['logit_scale']:.1f}")
    print("Example prompt:", texts[0])


if __name__ == "__main__":
    main()
