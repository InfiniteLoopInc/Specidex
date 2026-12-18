#!/usr/bin/env python3
"""Download the offline identification models into app/src/main/assets/models.

For each model this writes:
  <name>.tflite       the model itself
  <name>.labels.txt   one label per output index

Several mirrors are tried for each model because Google has moved these files
around over the years (TF Hub -> Kaggle).
"""
import gzip
import io
import sys
import tarfile
import time
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app" / "src" / "main" / "assets" / "models"
UA = "Specidex-build/1.0 (https://github.com/InfiniteLoopInc/specidex)"


def aiy_urls(kind):
    urls = []
    for v in ("3", "2", "1"):
        urls += [
            f"https://storage.googleapis.com/tfhub-lite-models/google/lite-model/aiy/vision/classifier/{kind}_V1/{v}.tflite",
            f"https://tfhub.dev/google/lite-model/aiy/vision/classifier/{kind}_V1/{v}?lite-format=tflite",
            f"https://www.kaggle.com/api/v1/models/google/aiy/tfLite/vision-classifier-{kind}-v1/{v}/download",
        ]
    return urls


MODELS = {
    "birds": aiy_urls("birds"),
    "insects": aiy_urls("insects"),
    "plants": aiy_urls("plants"),
    "general": [
        "https://storage.googleapis.com/tfhub-lite-models/tensorflow/lite-model/efficientnet/lite0/int8/2.tflite",
        "https://tfhub.dev/tensorflow/lite-model/efficientnet/lite0/int8/2?lite-format=tflite",
        "https://www.kaggle.com/api/v1/models/tensorflow/efficientnet/tfLite/lite0-int8/2/download",
        "https://storage.googleapis.com/download.tensorflow.org/models/tflite/mobilenet_v1_1.0_224_quant_and_labels.zip",
    ],
}


def is_tflite(b):
    return len(b) > 8 and b[4:8] == b"TFL3"


def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read()


def labels_from_zip(zf):
    """Pick the label file inside a zip (model metadata or a model bundle)."""
    best = None
    for name in zf.namelist():
        if not name.lower().endswith((".txt", ".csv")):
            continue
        lines = [l.strip() for l in zf.read(name).decode("utf-8", "replace").splitlines()]
        lines = [l for l in lines if l]
        # AIY models ship Knowledge Graph ids (/m/0406s38) plus an English file
        # (probability-labels-en.txt) with the scientific names. Skip the ids.
        if sum(l.startswith(("/m/", "/g/")) for l in lines) > len(lines) // 2:
            continue
        english = name.lower().endswith("-en.txt")
        if best is None or (english, len(lines)) > (best[2], len(best[1])):
            best = (name, lines, english)
    if not best:
        return None
    name, lines, _ = best
    if name.lower().endswith(".csv") and lines and "," in lines[0]:
        # AIY label maps are "id,name" CSVs.
        if lines[0].lower().startswith("id,"):
            lines = lines[1:]
        lines = [l.split(",", 1)[1] if "," in l else l for l in lines]
    return lines


def unpack(blob):
    """Return (tflite_bytes, labels or None) from whatever the URL returned."""
    if is_tflite(blob):
        labels = None
        try:  # metadata files are a zip appended to the flatbuffer
            labels = labels_from_zip(zipfile.ZipFile(io.BytesIO(blob)))
        except zipfile.BadZipFile:
            pass
        return blob, labels
    if blob[:2] == b"\x1f\x8b":
        data = gzip.decompress(blob)
        try:
            tf = tarfile.open(fileobj=io.BytesIO(data))
            for m in tf.getmembers():
                if m.name.endswith(".tflite"):
                    return unpack(tf.extractfile(m).read())
        except tarfile.ReadError:
            return unpack(data)
    if blob[:2] == b"PK":
        zf = zipfile.ZipFile(io.BytesIO(blob))
        model = next((n for n in zf.namelist() if n.endswith(".tflite")), None)
        if model:
            tfl, labels = unpack(zf.read(model))
            return tfl, labels or labels_from_zip(zf)
    raise ValueError("not a TFLite model or known archive")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    failed = []
    for name, urls in MODELS.items():
        dest = OUT / f"{name}.tflite"
        lab = OUT / f"{name}.labels.txt"
        if dest.exists() and lab.exists() and is_tflite(dest.read_bytes()):
            print(f"[{name}] cached")
            continue
        ok = False
        for url in urls:
            for attempt in range(2):
                try:
                    tfl, labels = unpack(fetch(url))
                    if not labels:
                        raise ValueError("model has no label file")
                    dest.write_bytes(tfl)
                    lab.write_text("\n".join(labels) + "\n", encoding="utf-8")
                    print(f"[{name}] {len(tfl)/1e6:.1f} MB, {len(labels)} labels from {url}")
                    ok = True
                    break
                except Exception as e:  # noqa: BLE001
                    print(f"[{name}] {url} -> {e}")
                    time.sleep(2)
            if ok:
                break
        if not ok:
            failed.append(name)
    if failed:
        print("FAILED to download:", ", ".join(failed))
        sys.exit(1)


if __name__ == "__main__":
    main()
