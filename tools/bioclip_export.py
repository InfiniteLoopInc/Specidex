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
HUB = "hf-hub:imageomics/bioclip"
SPECIES_RANKS = {"SPECIES", "SUBSPECIES", "VARIETY", "FORM"}

# Non-organism descriptions. If one of these wins, the photo probably shows no
# living thing (a bare wall, a hand), and the app answers "not sure".
NONE_PROMPTS = [
    "a photo of a wall.", "a photo of a floor.", "a photo of the ground.", "a photo of the sky.",
    "a photo of a person.", "a photo of a hand.", "a photo of a building.", "a photo of a car.",
    "a photo of food on a plate.", "a photo of a phone screen.", "a photo of furniture.",
    "a blurry photo.",
]


def prompt(sid, s):
    """BioCLIP was trained on 'a photo of <full taxonomy> with common name <name>.'"""
    parts = [s.get("kingdom"), s.get("phylum"), s.get("class"), s.get("order"), s.get("family")]
    words = sid.split()
    taxo = " ".join([p for p in parts if p] + words)
    common = s.get("common") or ""
    if common and common.lower() != sid.lower() and not common.startswith("Unidentified"):
        return f"a photo of {taxo} with common name {common.lower()}."
    return f"a photo of {taxo}."


class Visual(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, pixels):
        f = self.model.encode_image(pixels)
        return f / f.norm(dim=-1, keepdim=True)


def export_visual(model):
    WORK.mkdir(parents=True, exist_ok=True)
    fp32 = WORK / "visual_fp32.onnx"
    int8 = WORK / "visual_int8.onnx"
    if not int8.exists():
        dummy = torch.randn(1, 3, 224, 224)
        kw = dict(input_names=["pixels"], output_names=["embedding"], opset_version=17, do_constant_folding=True)
        try:
            torch.onnx.export(Visual(model), dummy, str(fp32), dynamo=False, **kw)
        except TypeError:  # older torch without the dynamo flag
            torch.onnx.export(Visual(model), dummy, str(fp32), **kw)
        from onnxruntime.quantization import QuantType, quantize_dynamic
        quantize_dynamic(str(fp32), str(int8), weight_type=QuantType.QInt8, per_channel=True)
        print(f"Exported image encoder: fp32 {fp32.stat().st_size/1e6:.0f} MB, int8 {int8.stat().st_size/1e6:.0f} MB")
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "visual_int8.onnx").write_bytes(int8.read_bytes())
    if os.environ.get("BIOCLIP_FP32"):
        (OUT / "visual_fp32.onnx").write_bytes(fp32.read_bytes())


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
    model.eval()
    export_visual(model)

    texts = [prompt(sid, sp[sid]) for sid in ids] + NONE_PROMPTS
    rows = []
    with torch.no_grad():
        for i in range(0, len(texts), 256):
            t = model.encode_text(tokenizer(texts[i:i + 256]))
            rows.append((t / t.norm(dim=-1, keepdim=True)).numpy())
    emb = np.concatenate(rows).astype("<f2")
    emb.tofile(OUT / "text_f16.bin")
    meta = {
        "ids": ids + [f"_none:{p}" for p in NONE_PROMPTS],
        "dim": int(emb.shape[1]),
        "logit_scale": float(model.logit_scale.exp().item()),
        "mean": [0.48145466, 0.4578275, 0.40821073],
        "std": [0.26862954, 0.26130258, 0.27577711],
        "size": 224,
    }
    (OUT / "meta.json").write_text(json.dumps(meta))
    print(f"BioCLIP: {len(ids)} species + {len(NONE_PROMPTS)} non-organism prompts, "
          f"text {emb.nbytes/1e6:.1f} MB, logit scale {meta['logit_scale']:.1f}")
    print("Example prompt:", texts[0])


if __name__ == "__main__":
    main()
