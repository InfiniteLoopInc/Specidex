#!/usr/bin/env python3
"""Prepare the secret-catch detector (MobileCLIP-S1, Apple, open weights) for the phone.

Writes app/src/main/assets/secrets/:
  visual_int8.onnx   image encoder, 8-bit (~22 MB), checked against the original
  text_f16.bin       one averaged description per secret, then per real look-alike
  meta.json          row keys, secret count, preprocessing and score scale

The descriptions are the same ones tools/secrets_test.py measured.
"""
import json
import sys
from pathlib import Path

import numpy as np
import torch
import open_clip

sys.path.insert(0, str(Path(__file__).resolve().parent))
from secrets_test import REAL, SECRETS, text_rows  # noqa: E402
from bioclip_export import check_images  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app" / "src" / "main" / "assets" / "secrets"
WORK = Path(__file__).resolve().parent / ".secrets_cache"
ARCH, PRETRAINED = "MobileCLIP-S1", "datacompdr"


class Visual(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, pixels):
        f = self.model.encode_image(pixels)
        return f / f.norm(dim=-1, keepdim=True)


def onnx_embed(path, x):
    import onnxruntime as ort
    return ort.InferenceSession(str(path)).run(None, {"pixels": x})[0][0]


def main():
    model, _, pre = open_clip.create_model_and_transforms(ARCH, pretrained=PRETRAINED)
    tok = open_clip.get_tokenizer(ARCH)
    model.eval()
    # MobileCLIP's image encoder has training-time branches that fold into single layers for inference.
    try:
        from timm.utils import reparameterize_model
        model.visual = reparameterize_model(model.visual)
        print("Reparameterized the image encoder for inference")
    except Exception as e:  # noqa: BLE001
        print("Reparameterization skipped:", e)

    cfg = {}
    try:
        cfg = open_clip.get_model_preprocess_cfg(model)
    except Exception:  # noqa: BLE001
        cfg = getattr(model.visual, "preprocess_cfg", {}) or {}
    size = cfg.get("size", 256)
    size = size[0] if isinstance(size, (list, tuple)) else int(size)
    mean = list(cfg.get("mean", (0.0, 0.0, 0.0)))
    std = list(cfg.get("std", (1.0, 1.0, 1.0)))
    print(f"Preprocessing: {size}px, mean {mean}, std {std}")

    imgs = check_images()
    xs = [pre(img)[None].numpy().astype(np.float32) for _, img in imgs]
    with torch.no_grad():
        ref = [Visual(model)(torch.from_numpy(x))[0].numpy() for x in xs]

    WORK.mkdir(parents=True, exist_ok=True)
    fp32, int8 = WORK / "visual_fp32.onnx", WORK / "visual_int8.onnx"
    if not int8.exists():
        dummy = torch.randn(1, 3, size, size)
        kw = dict(input_names=["pixels"], output_names=["embedding"], opset_version=17, do_constant_folding=True)
        try:
            torch.onnx.export(Visual(model), dummy, str(fp32), dynamo=False, **kw)
        except TypeError:
            torch.onnx.export(Visual(model), dummy, str(fp32), **kw)
        sims = [float(np.dot(r, onnx_embed(fp32, x))) for r, x in zip(ref, xs)]
        print("fp32 ONNX vs PyTorch:", [round(v, 4) for v in sims])
        if min(sims, default=1) < 0.99:
            sys.exit("ONNX export does not match PyTorch")
        from onnxruntime.quantization import QuantType, quantize_dynamic
        best = None
        # MobileCLIP is mostly convolutions, so shrink those too (MatMul-only left it at 72 MB).
        for opt in (dict(per_channel=True, op_types_to_quantize=["Conv", "MatMul", "Gemm"]),
                    dict(per_channel=False, op_types_to_quantize=["Conv", "MatMul", "Gemm"]),
                    dict(per_channel=True, op_types_to_quantize=["MatMul", "Gemm"])):
            tmp = WORK / "visual_try.onnx"
            quantize_dynamic(str(fp32), str(tmp), weight_type=QuantType.QInt8, **opt)
            sims = [float(np.dot(r, onnx_embed(tmp, x))) for r, x in zip(ref, xs)]
            worst = min(sims, default=0)
            print(f"int8 {opt}: {[round(v, 4) for v in sims]}, {tmp.stat().st_size/1e6:.0f} MB")
            if best is None or worst > best[0]:
                best = (worst, opt)
                tmp.replace(int8)
            if worst >= 0.98:
                break
        print(f"Chose {best[1]} (worst similarity {best[0]:.4f})")
        if best[0] < 0.95:
            # Small enough that full precision is an acceptable fallback.
            print("8-bit drifted too far; shipping the full-precision model instead")
            int8.write_bytes(fp32.read_bytes())

    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "visual_int8.onnx").write_bytes(int8.read_bytes())

    keys = list(SECRETS) + [f"_real:{k}" for k in REAL]
    rows = text_rows(model, tok, [SECRETS[k]["prompts"] for k in SECRETS] + list(REAL.values()))
    rows.astype("<f2").tofile(OUT / "text_f16.bin")
    meta = {"keys": keys, "secret_count": len(SECRETS), "dim": int(rows.shape[1]),
            "logit_scale": float(model.logit_scale.exp().item()), "mean": mean, "std": std, "size": size}
    (OUT / "meta.json").write_text(json.dumps(meta))
    print(f"Secrets: {len(SECRETS)} secrets, {len(REAL)} look-alike groups, model "
          f"{(OUT / 'visual_int8.onnx').stat().st_size/1e6:.0f} MB")


if __name__ == "__main__":
    main()
