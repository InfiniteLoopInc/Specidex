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
| Identification | [BioCLIP 2.5](https://huggingface.co/imageomics/bioclip-2.5-vith14) (Imageomics, MIT licence) runs on the phone with ONNX Runtime, shrunk to 8-bit (~640 MB). Species not recorded in the country you pick in the country menu count for less. With Worldwide picked there is no country hint, and the app never reads your location or phone region. Secret catches use MobileCLIP-S1 (Apple). It compares your photo with descriptions of about 100,000 species: the most-observed ones on iNaturalist. Dogs, chickens, farm ducks and pigs, which the descriptions alone got wrong, were learned from photos (`tools/dogs.py`): iNaturalist (Creative Commons), the [Oxford-IIIT Pet dataset](https://www.robots.ox.ac.uk/~vgg/data/pets/) (CC BY-SA 4.0) and [COCO](https://cocodataset.org); no photos are included in the app. Wild and domestic forms of a species count together, and the likelier one is named. For a hard photo you can mark the subject with a box or add a second photo; how much weight those get was measured by `tools/views_test.py`. When unsure of the species it can still name the genus, family or order. |
| Rarity | Worked out at build time from how many wild sightings each species has on [GBIF](https://www.gbif.org) (fewer = rarer), compared within its group. Species listed as Vulnerable or Endangered on the IUCN Red List are bumped up. Domestic animals and household species (house flies, cockroaches, house spiders…) are always Common, since few people bother recording them. |
| Danger | Every card says how careful to be: Dangerous, Take care, Not known to be dangerous, or No safety information. Never "safe". The ratings are in `app/src/main/assets/danger.tsv`, by species, genus, family or order. They come from Wikipedia (`tools/danger.py` looks up the article behind each warning) and lists by health bodies and poison centres (WHO, CDC, the US National Capital Poison Center, Divers Alert Network). If a more dangerous species could also fit the photo, the app names it. `tools/danger_test.py` measures this: 172 of 174 test photos of dangerous species got the red warning. General information, not medical advice. |
| Points | Common 10 · Uncommon 25 · Rare 60 · Epic 150 · Legendary 400, for the first catch of each species. |
| Facts | Short summaries from Wikipedia, plus taxonomy and conservation status, all bundled in the app. |

Everything the app needs ships inside the APK; photos and your collection stay on the phone.

## Building

GitHub Actions builds every push to `main` (`.github/workflows/build.yml`):

1. It downloads the identification model and species data from the `models` release.
2. Gradle builds the APK and publishes it as a release.

The `models` release is filled by two workflows you run by hand from the Actions tab:

- **Species data** (`tools/build_species_data.py`): names, facts, countries and rarity. Run it after changing `fun_facts.tsv` or the rarity rules.
- **Prepare model** (`tools/model_pack.py`): shrinks the model for the phone and tunes how sure it must be before naming a species.

**Compare models** (`tools/compare_models.py`) measures accuracy on recent expert-verified iNaturalist photos.

To build locally you need JDK 17, Python 3, Gradle 8.14 and the Android SDK:

```sh
gh release download models   # then place the files as build.yml does
gradle :app:assembleRelease
```

The APK is signed with `keystore/specidex-dev.jks`, a development key kept in the repo
so builds always install over each other. **Before publishing on Google Play, create a private
release key and keep it out of the repo.**

## Credits

Models: BioCLIP 2.5 by Imageomics (MIT); MobileCLIP-S1 by Apple; Google AIY / TensorFlow (Apache 2.0), used for labels. Species list: iNaturalist. Species data: GBIF, IUCN Red List.
Summaries: Wikipedia (CC BY-SA 4.0).
