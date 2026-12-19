#!/usr/bin/env python3
"""Can Specidex recognise secret catches (toys, statues, festival dragons) without
ever awarding one for a real animal?

Positives: Wikimedia Commons photos for each secret.
Negatives: expert-verified iNaturalist photos of look-alike real animals (horses,
ducks, bears, lizards, elephants…) plus a random mix of species.

Two approaches are compared:
  bioclip  secret descriptions added next to the ~10,600 species in BioCLIP
  clip     a general-purpose CLIP model (OpenAI ViT-B/32) choosing between secret
           descriptions and real-world look-alike descriptions (with backgrounds)

Run after bioclip_export.py. Writes secrets.md and a contact sheet (secrets_sheet.jpg).
"""
import io
import json
import os
import random
import time
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
import torch
import open_clip
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
UA = "Specidex-secrets-test/1.0 (https://github.com/InfiniteLoopInc/specidex)"
ZOOMS = [1.0, 0.7, 0.45]

SECRETS = {
    "trex": {
        "search": ["Tyrannosaurus toy", "Tyrannosaurus animatronic", "Tyrannosaurus statue",
                   "Tyrannosaurus model dinosaur park"],
        "prompts": ["a photo of a Tyrannosaurus rex toy.", "a photo of an animatronic Tyrannosaurus rex.",
                    "a photo of a life-size Tyrannosaurus rex model.", "a photo of a T. rex dinosaur statue."],
    },
    "pteranodon": {
        "search": ["Pteranodon model", "Pteranodon toy", "Pteranodon statue", "pterosaur model museum",
                   "pterosaur reconstruction", "Quetzalcoatlus model"],
        "prompts": ["a photo of a pterodactyl toy.", "a photo of a Pteranodon model.",
                    "a photo of a pterosaur sculpture hanging in a museum.", "a photo of a flying reptile model."],
    },
    "triceratops": {
        "search": ["Triceratops toy", "Triceratops statue", "Triceratops sculpture", "Triceratops dinosaur park"],
        "prompts": ["a photo of a Triceratops toy.", "a photo of a Triceratops dinosaur model.",
                    "a photo of a Triceratops statue in a dinosaur park."],
    },
    "mammoth": {
        "search": ["woolly mammoth model", "mammoth statue", "mammoth sculpture", "mammoth reconstruction museum"],
        "prompts": ["a photo of a woolly mammoth model.", "a photo of a woolly mammoth toy.",
                    "a photo of a life-size woolly mammoth replica in a museum.", "a photo of a mammoth statue."],
    },
    "eastern_dragon": {
        "search": ["dragon dance", "dragon dance festival", "Chinese dragon statue", "Chinese New Year dragon",
                   "dragon lantern", "dragon temple roof China"],
        "prompts": ["a photo of a Chinese dragon dance at a festival.", "a photo of a Chinese dragon decoration.",
                    "a photo of an East Asian dragon sculpture.", "a photo of a Lunar New Year dragon."],
    },
    "western_dragon": {
        "search": ["dragon statue", "dragon sculpture", "flag of Wales", "dragon fountain", "Saint George dragon statue",
                   "dragon toy"],
        "prompts": ["a photo of a statue of a European dragon with wings.", "a photo of a medieval dragon carving.",
                    "a photo of a winged dragon toy.", "a photo of the red dragon on the Welsh flag."],
    },
    "teddy": {
        "search": ["teddy bear", "teddy bear toy", "plush teddy bear"],
        "prompts": ["a photo of a teddy bear.", "a photo of a plush teddy bear toy.",
                    "a photo of a stuffed teddy bear on a bed.", "a photo of a teddy bear on a shelf."],
    },
    "rubber_duck": {
        "search": ["rubber duck", "rubber ducks", "rubber duck toy", "bath duck", "giant rubber duck"],
        "prompts": ["a photo of a yellow rubber duck.", "a photo of a rubber duck bath toy.",
                    "a photo of a rubber ducky in a bathtub.", "a photo of a plastic toy duck."],
    },
    "unicorn": {
        "search": ["unicorn plush toy", "unicorn stuffed toy", "unicorn statue Scotland", "unicorn sculpture",
                   "unicorn balloon", "unicorn figure toy"],
        "prompts": ["a photo of a unicorn toy.", "a photo of a plush unicorn with a horn.",
                    "a photo of a unicorn statue.", "a photo of a unicorn figurine with a rainbow mane."],
    },
}

# Real animals that could be mistaken for a secret, with the setting they're usually in.
REAL = {
    "real horse": ["a photo of a real horse in a field.", "a photo of a white horse.", "a photo of a pony."],
    "real duck": ["a photo of a wild duck on a lake.", "a photo of a duck on grass.", "a photo of a duckling."],
    "real bear": ["a photo of a real bear in a forest.", "a photo of a brown bear in the wild.", "a photo of a polar bear."],
    "lizard": ["a photo of a lizard.", "a photo of a bearded dragon lizard.", "a photo of a Komodo dragon."],
    "elephant": ["a photo of an elephant.", "a photo of an elephant in a zoo."],
    "rhino": ["a photo of a rhinoceros."],
    "crocodile": ["a photo of a crocodile.", "a photo of an alligator."],
    "flying bird": ["a photo of a bird flying.", "a photo of a pelican in flight.", "a photo of a gull flying.",
                    "a photo of a heron flying.", "a photo of a frigatebird in the sky."],
    "moth or bat": ["a photo of a moth.", "a photo of a bat.", "a photo of a butterfly."],
    "water bird": ["a photo of a duck swimming.", "a photo of a moorhen.", "a photo of a bird on the water."],
    "animal": ["a photo of a wild animal.", "a photo of an animal in nature.", "a photo of a pet."],
    "plant": ["a photo of a plant.", "a photo of a flower.", "a photo of a tree."],
    "insect": ["a photo of an insect.", "a photo of a spider."],
}

LOOKALIKES = {
    "horse": ["Equus caballus", "Equus asinus"],
    "duck": ["Anas platyrhynchos", "Aix sponsa", "Cairina moschata", "Anas crecca"],
    "bear": ["Ursus americanus", "Ursus arctos", "Ursus maritimus"],
    "lizard": ["Pogona vitticeps", "Varanus komodoensis", "Iguana iguana", "Anolis carolinensis"],
    "elephant/rhino": ["Elephas maximus", "Loxodonta africana", "Ceratotherium simum"],
    "crocodile": ["Crocodylus niloticus", "Alligator mississippiensis"],
    "flying bird": ["Pelecanus occidentalis", "Fregata magnificens", "Larus argentatus", "Ardea herodias"],
}


# ------------------------------------------------------------------ downloads
def get(url, as_json=True):
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=60) as r:
                data = r.read()
            return json.loads(data) if as_json else data
        except Exception:  # noqa: BLE001
            time.sleep(2 * (attempt + 1))
    return None


def commons(query, n):
    for attempt in range(4):  # Commons rate-limits bursts and then answers with nothing
        got = _commons(query, n)
        if got:
            return got
        time.sleep(10 * (attempt + 1))
    return []


def _commons(query, n):
    q = urllib.parse.urlencode({
        "action": "query", "format": "json", "generator": "search", "gsrnamespace": 6,
        "gsrsearch": f"{query} filetype:bitmap", "gsrlimit": n, "prop": "imageinfo",
        "iiprop": "url", "iiurlwidth": 640,
    })
    d = get(f"https://commons.wikimedia.org/w/api.php?{q}")
    time.sleep(4)  # be gentle: fast searches get rate-limited
    pages = ((d or {}).get("query") or {}).get("pages", {})
    return [p["imageinfo"][0]["thumburl"] for p in pages.values() if p.get("imageinfo") and p["imageinfo"][0].get("thumburl")]


def inat(taxon, n):
    q = urllib.parse.urlencode({"taxon_name": taxon, "quality_grade": "research", "photos": "true",
                                "per_page": n, "order_by": "votes"})
    d = get(f"https://api.inaturalist.org/v1/observations?{q}")
    time.sleep(1.0)
    return [o["photos"][0]["url"].replace("/square.", "/medium.") for o in (d or {}).get("results", []) if o.get("photos")]


def load(url):
    data = get(url, as_json=False)
    try:
        return Image.open(io.BytesIO(data)).convert("RGB") if data else None
    except Exception:  # noqa: BLE001
        return None


def crops(img):
    w, h = img.size
    out = []
    for z in ZOOMS:
        s = max(1, int(min(w, h) * z))
        out.append(img.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s)))
    return out


# ------------------------------------------------------------------ models
def text_rows(model, tokenizer, groups):
    """One averaged, normalised text embedding per group of prompts."""
    rows = []
    with torch.no_grad():
        for prompts in groups:
            t = model.encode_text(tokenizer(prompts))
            t = t / t.norm(dim=-1, keepdim=True)
            m = t.mean(0)
            rows.append((m / m.norm()).numpy())
    return np.stack(rows)


class BioClipSecrets:
    def __init__(self):
        import onnxruntime as ort
        d = ASSETS / "bioclip"
        self.meta = json.loads((d / "meta.json").read_text())
        n = len(self.meta["ids"])
        self.species = np.fromfile(d / "text_f16.bin", dtype="<f2").astype(np.float32).reshape(n, self.meta["dim"])
        self.sess = ort.InferenceSession(str(d / "visual_int8.onnx"))
        model, _, _ = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip")
        tok = open_clip.get_tokenizer("hf-hub:imageomics/bioclip")
        model.eval()
        self.secret = text_rows(model, tok, [SECRETS[k]["prompts"] for k in SECRETS])
        self.text = np.concatenate([self.species, self.secret])
        self.mean = np.array(self.meta["mean"], np.float32)
        self.std = np.array(self.meta["std"], np.float32)

    def probs(self, img):
        p = 0
        for c in crops(img):
            x = np.asarray(c.resize((224, 224), Image.BICUBIC), np.float32) / 255.0
            x = ((x - self.mean) / self.std).transpose(2, 0, 1)[None]
            e = self.sess.run(None, {"pixels": x})[0][0]
            lg = self.meta["logit_scale"] * (self.text @ e)
            q = np.exp(lg - lg.max())
            p = p + q / q.sum() / len(ZOOMS)
        n = len(self.species)
        return p[n:], p[:n].max()  # per-secret probability, best real species


class ClipSecrets:
    def __init__(self, arch="ViT-B-32", pretrained="openai"):
        self.model, _, self.pre = open_clip.create_model_and_transforms(arch, pretrained=pretrained)
        tok = open_clip.get_tokenizer(arch)
        self.model.eval()
        n = sum(p.numel() for p in self.model.visual.parameters())
        print(f"{arch}/{pretrained}: image encoder {n/1e6:.1f}M parameters (~{n/1e6:.0f} MB at 8-bit)")
        self.text = text_rows(self.model, tok, [SECRETS[k]["prompts"] for k in SECRETS] + list(REAL.values()))
        self.scale = float(self.model.logit_scale.exp())

    def probs(self, img):
        p = 0
        with torch.no_grad():
            for c in crops(img):
                e = self.model.encode_image(self.pre(c)[None])
                e = (e / e.norm(dim=-1, keepdim=True))[0].numpy()
                lg = self.scale * (self.text @ e)
                q = np.exp(lg - lg.max())
                p = p + q / q.sum() / len(ZOOMS)
        n = len(SECRETS)
        return p[:n], p[n:].max()


def decide_combined(clip, bio, t, margin, veto):
    """CLIP picks the secret; BioCLIP vetoes it if it's confident the photo shows a real species."""
    got = decide(clip[0], clip[1], t, margin)
    if got and bio[1] >= veto:
        return None
    return got


def decide(sec, real, t, margin):
    i = int(np.argmax(sec))
    if sec[i] >= t and sec[i] >= margin * real:
        return list(SECRETS)[i]
    return None


# ------------------------------------------------------------------ main
def main():
    random.seed(1)
    jobs = []  # (kind, label, url)
    for key, s in SECRETS.items():
        urls = []
        for q in s["search"]:
            got = commons(q, 15)
            print(f"  {key}: '{q}' -> {len(got)} photos")
            urls += got
        for u in list(dict.fromkeys(urls))[:40]:
            jobs.append(("secret", key, u))
    for group, taxa in LOOKALIKES.items():
        for t in taxa:
            for u in inat(t, 30):
                jobs.append(("lookalike", f"{group}: {t}", u))
    db = json.loads((ASSETS / "species.json").read_text())["species"]
    pool = [k for k, v in db.items() if v.get("inat")]
    for t in random.sample(pool, 250):
        for u in inat(t, 2):
            jobs.append(("random", t, u))
    print(f"{len(jobs)} photos to download")
    with ThreadPoolExecutor(8) as ex:
        imgs = list(ex.map(lambda j: load(j[2]), jobs))
    data = [(j, im) for j, im in zip(jobs, imgs) if im is not None]
    print(f"{len(data)} downloaded")

    methods = {"bioclip": BioClipSecrets(), "clip": ClipSecrets()}
    # Smaller CLIP models made for phones.
    for arch, pre in (("MobileCLIP-S1", "datacompdr"), ("MobileCLIP-S2", "datacompdr"), ("MobileCLIP2-S0", "dfndr2b")):
        try:
            methods[arch] = ClipSecrets(arch, pre)
        except Exception as e:  # noqa: BLE001
            print(f"{arch} unavailable: {e}")
    scores = {m: [obj.probs(im) for _, im in data] for m, obj in methods.items()}

    lines = ["## Secret catches test", "",
             f"{sum(1 for (k, _, _), _ in data if k == 'secret')} secret photos (Wikimedia Commons, noisy search results), "
             f"{sum(1 for (k, _, _), _ in data if k != 'secret')} real-animal photos (iNaturalist).", ""]
    settings = [(t, m) for t in (0.3, 0.5, 0.7) for m in (1.0, 2.0, 4.0)]
    for name in [m for m in methods if m in ("bioclip", "clip")]:
        lines += [f"### {name}", "", "| min prob | margin | secrets found | wrong secret | real animals awarded a secret |",
                  "|---|---|---|---|---|"]
        for t, m in settings:
            hit = wrong = fp = npos = nneg = 0
            for ((kind, label, _), _), (sec, real) in zip(data, scores[name]):
                got = decide(sec, real, t, m)
                if kind == "secret":
                    npos += 1
                    hit += got == label
                    wrong += got is not None and got != label
                else:
                    nneg += 1
                    fp += got is not None
            lines.append(f"| {t} | {m} | {100*hit/max(1,npos):.0f}% | {100*wrong/max(1,npos):.0f}% | "
                         f"{fp} of {nneg} ({100*fp/max(1,nneg):.1f}%) |")
        lines.append("")
        # Per secret at a middle setting, and every false positive at the loosest setting.
        t, m = 0.5, 2.0
        per = defaultdict(Counter)
        for ((kind, label, _), _), (sec, real) in zip(data, scores[name]):
            if kind == "secret":
                per[label][decide(sec, real, t, m) == label] += 1
        lines.append(f"Per secret (min prob {t}, margin {m}): " + ", ".join(
            f"{k} {per[k][True]}/{sum(per[k].values())}" for k in SECRETS))
        fps = [(label, decide(sec, real, 0.3, 1.0), url) for ((kind, label, url), _), (sec, real)
               in zip(data, scores[name]) if kind != "secret" and decide(sec, real, 0.3, 1.0)]
        lines += ["", "Real animals given a secret at the loosest setting:"] + \
                 [f"- {lab} → **{got}** [photo]({u})" for lab, got, u in fps[:30]] + [""]

    # Compare general models at the settings chosen for the app.
    lines += ["### General models at the chosen setting (min prob 0.5, margin 4; pterodactyl margin 8)", "",
              "| Model | secrets found | wrong secret | real animals awarded a secret |", "|---|---|---|---|"]
    for name in methods:
        if name == "bioclip":
            continue
        hit = wrong = fp = npos = nneg = 0
        for ((kind, label, _), _), (sec, real) in zip(data, scores[name]):
            got = decide(sec, real, 0.5, 4.0)
            if got == "pteranodon" and decide(sec, real, 0.5, 8.0) != "pteranodon":
                got = None
            if kind == "secret":
                npos += 1
                hit += got == label
                wrong += got is not None and got != label
            else:
                nneg += 1
                fp += got is not None
        lines.append(f"| {name} | {hit}/{npos} ({100*hit/max(1,npos):.0f}%) | {wrong} | {fp} of {nneg} |")
    lines.append("")

    # CLIP + BioCLIP veto
    lines += ["### clip + BioCLIP veto", "",
              "| min prob | margin | veto if BioCLIP ≥ | secrets found | wrong secret | real animals awarded a secret |",
              "|---|---|---|---|---|---|"]
    best = None
    for t in (0.3, 0.5, 0.7):
        for m in (1.0, 2.0):
            for v in (1.01, 0.6, 0.4, 0.25, 0.15):
                hit = wrong = fp = npos = nneg = 0
                for ((kind, label, _), _), b, c in zip(data, scores["bioclip"], scores["clip"]):
                    got = decide_combined(c, b, t, m, v)
                    if kind == "secret":
                        npos += 1
                        hit += got == label
                        wrong += got is not None and got != label
                    else:
                        nneg += 1
                        fp += got is not None
                lines.append(f"| {t} | {m} | {'off' if v > 1 else v} | {100*hit/max(1,npos):.0f}% | "
                             f"{100*wrong/max(1,npos):.0f}% | {fp} of {nneg} ({100*fp/max(1,nneg):.1f}%) |")
                if fp == 0 and (best is None or hit > best[0]):
                    best = (hit, t, m, v)
    lines.append("")
    if best:
        _, t, m, v = best
        per = defaultdict(Counter)
        for ((kind, label, _), _), b, c in zip(data, scores["bioclip"], scores["clip"]):
            if kind == "secret":
                per[label][decide_combined(c, b, t, m, v) == label] += 1
        lines += [f"Best setting with no false awards: min prob {t}, margin {m}, veto {v}. Per secret: " +
                  ", ".join(f"{k} {per[k][True]}/{sum(per[k].values())}" for k in SECRETS), ""]

    # Contact sheet: every photo with both models' answers at (0.5, 2.0).
    cols, size = 10, 150
    rows = (len(data) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * size, rows * (size + 34)), "white")
    draw = ImageDraw.Draw(sheet)
    for i, (((kind, label, _), im), b, c) in enumerate(zip(data, scores["bioclip"], scores["clip"])):
        x, y = (i % cols) * size, (i // cols) * (size + 34)
        th = im.copy()
        th.thumbnail((size, size))
        sheet.paste(th, (x, y))
        gb, gc = decide(*b, 0.5, 2.0), decide(*c, 0.5, 2.0)
        ok = (gb == label, gc == label) if kind == "secret" else (gb is None, gc is None)
        draw.text((x + 2, y + size), f"{i}:{label[:22]}", fill="black")
        draw.text((x + 2, y + size + 11), f"B:{gb or '-'}", fill="green" if ok[0] else "red")
        draw.text((x + 2, y + size + 22), f"C:{gc or '-'}", fill="green" if ok[1] else "red")
    sheet.save("secrets_sheet.jpg", quality=80)

    report = "\n".join(lines)
    print(report)
    Path("secrets.md").write_text(report)
    Path("secrets.json").write_text(json.dumps([
        dict({"kind": k, "label": l, "url": u},
             **{m: [float(v) for v in sc[i][0]] + [float(sc[i][1])] for m, sc in scores.items()})
        for i, ((k, l, u), _) in enumerate(data)]))
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(report + "\n")


if __name__ == "__main__":
    main()
