<img src="docs/logo.png" width="96" alt="Specidex logo">

# Specidex

A real-life collection game for Android. Take a photo of an animal, bug or plant (live from the camera only, no gallery uploads) and
Specidex identifies it **on your phone, with no internet**, then adds it to your collection as
a card with its rarity, points and facts.

## Install

1. On your Android phone, open this repo's **Releases** page and download `Specidex.apk`
   from the newest build.
2. Open the file. Android will ask you to allow installs from your browser or Files app the first time.
3. Newer builds install over older ones and keep your collection.

## How it works

| Part | What it does |
| --- | --- |
| Identification | [BioCLIP 2](https://huggingface.co/imageomics/bioclip-2) (Imageomics, MIT licence) runs on the phone with ONNX Runtime, shrunk to 8-bit (~300 MB). Species not recorded in the country you pick in the country menu count for less. With Worldwide picked there is no country hint, and the app never reads your location or phone region. Secret catches use MobileCLIP-S1 (Apple). It compares your photo with descriptions of ~10,600 species: the most-observed species on iNaturalist plus the original model lists. When unsure of the species it can still name the genus, family or order. |
| Rarity | Worked out at build time from how many records each species has on [GBIF](https://www.gbif.org) (fewer records = rarer), compared within its group. Species listed as Vulnerable or Endangered on the IUCN Red List are bumped up. Domestic animals and household species (house flies, cockroaches, house spiders…) are always Common, since few people bother recording them. |
| Points | Common 10 · Uncommon 25 · Rare 60 · Epic 150 · Legendary 400, for the first catch of each species. |
| Facts | Short summaries from Wikipedia, plus taxonomy and conservation status, all bundled in the app. |

Everything the app needs ships inside the APK; photos and your collection stay on the phone.

## Building

GitHub Actions builds every push to `main` (`.github/workflows/build.yml`):

1. `tools/fetch_models.py` downloads the models.
2. `tools/build_species_data.py` looks up every species and writes `app/src/main/assets/species.json`.
3. `tools/bioclip_export.py` converts BioCLIP for the phone and precomputes species descriptions.
4. Gradle builds the APK and publishes it as a release.

`tools/eval_accuracy.py` (Actions › Accuracy test) measures accuracy on expert-verified iNaturalist photos.

To build locally you need JDK 17, Python 3, Gradle 8.14 and the Android SDK:

```sh
python3 tools/fetch_models.py
python3 tools/build_species_data.py
gradle :app:assembleRelease
```

The APK is signed with `keystore/specidex-dev.jks`, a development key kept in the repo
so builds always install over each other. **Before publishing on Google Play, create a private
release key and keep it out of the repo.**

## Credits

Models: BioCLIP 2 by Imageomics (MIT); MobileCLIP-S1 by Apple; Google AIY / TensorFlow (Apache 2.0), used for labels. Species list: iNaturalist. Species data: GBIF, IUCN Red List.
Summaries: Wikipedia (CC BY-SA 4.0).
