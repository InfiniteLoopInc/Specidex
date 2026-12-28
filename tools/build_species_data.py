#!/usr/bin/env python3
"""Build app/src/main/assets/species.json from the downloaded models' labels.

For every species a model can recognise this looks up (online, at build time):
  * GBIF: taxonomy, how many records exist (used for rarity), IUCN Red List status,
    English common name
  * Wikipedia: a short summary for the card

Everything is baked into species.json so the app works fully offline.
Responses are cached in tools/.cache/http.json so later builds are fast.
"""
import json
import math
import re
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODELS_DIR = ROOT / "app" / "src" / "main" / "assets" / "models"
OUT = ROOT / "app" / "src" / "main" / "assets" / "species.json"
CACHE = Path(__file__).resolve().parent / ".cache" / "http.json"
TSV = Path(__file__).resolve().parent / "imagenet_animals.tsv"
FACTS = Path(__file__).resolve().parent / "fun_facts.tsv"
UA = "Specidex-build/1.0 (https://github.com/InfiniteLoopInc/specidex)"

MODEL_GROUP = {"birds": "bird", "insects": "insect", "plants": "plant"}
DOMESTIC = {
    "Canis lupus familiaris", "Felis catus", "Gallus gallus domesticus", "Bos taurus",
    "Ovis aries", "Equus caballus", "Sus scrofa domesticus", "Oryctolagus cuniculus",
    "Cavia porcellus", "Mesocricetus auratus", "Carassius auratus", "Apis mellifera",
    "Columba livia", "Capra hircus",
    # farm and pet forms that GBIF hardly counts apart from their wild species
    "Anas platyrhynchos domesticus", "Anser anser domesticus", "Anser cygnoides domesticus",
    "Cairina moschata domestica", "Columba livia domestica",
}
# Subspecies that are rated on their own sightings; other regional races are as rare as their species.
OWN_RARITY = {"Canis lupus dingo", "Anas platyrhynchos diazi"}
# GBIF counts farm and pet forms as their wild species: wild name -> (farm or pet name, countries where wild ones live).
WILD = {
    "Canis lupus": ("Canis lupus familiaris", "AE AF AL AM AT AZ BA BE BG BT BY CA CH CN CZ DE DK EE ES FI FR GE GL GR HR HU IL IN IQ IR IT JO KG KP KZ LB LT LU LV MD ME MK MN MX "
                    "NL NO NP OM PK PL PT RO RS RU SA SE SI SK SY TJ TM TR UA US UZ XK YE"),
    "Gallus gallus": ("Gallus gallus domesticus", "BD BN BT CN ID IN KH LA MM MY NP PH PK SG TH TL VN"),
    "Cairina moschata": ("Cairina moschata domestica", "AR BO BR BZ CO CR EC GF GT GY HN MX NI PA PE PY SR SV TT UY VE"),
    "Anser cygnoides": ("Anser cygnoides domesticus", "CN JP KP KR KZ MN RU TW"),
    "Anas platyrhynchos": ("Anas platyrhynchos domesticus", ""), "Anser anser": ("Anser anser domesticus", ""),
    "Columba livia": ("Columba livia domestica", ""), "Sus scrofa": ("Sus scrofa domesticus", ""),
}
# GBIF has only 49 dingoes, as most are filed under dogs; this is iNaturalist's verified count (December 2026).
DINGO = ("Canis lupus dingo", 3846)
# Species that live with people and are everywhere, but that almost nobody bothers
# to record, so their record counts would wrongly make them look rare.
HOUSEHOLD = {
    "Musca domestica", "Fannia canicularis", "Drosophila melanogaster", "Clogmia albipunctata",
    "Culex pipiens", "Aedes aegypti", "Aedes albopictus", "Blattella germanica",
    "Periplaneta americana", "Blatta orientalis", "Cimex lectularius", "Ctenocephalides felis",
    "Lepisma saccharinum", "Tineola bisselliella", "Plodia interpunctella", "Lasius niger",
    "Monomorium pharaonis", "Tapinoma sessile", "Pholcus phalangioides", "Parasteatoda tepidariorum",
    "Tegenaria domestica", "Armadillidium vulgare", "Porcellio scaber", "Rattus norvegicus",
    "Rattus rattus", "Mus musculus",
}
COMMON_OVERRIDE = {"Canis lupus familiaris": "Dog", "Felis catus": "Cat"}
CATS = {"tabby": "Tabby", "tiger cat": "Tiger cat", "persian": "Persian",
        "siamese": "Siamese", "egyptian cat": "Egyptian Mau"}
TIERS = ["Common", "Uncommon", "Rare", "Epic", "Legendary"]
INAT_TOP = int(__import__("os").environ.get("INAT_TOP", "10000"))

# Broad ImageNet labels that GBIF matches badly (homonyms such as the plant genus
# Anisoptera, or ranks its backbone lacks): (rank, class, order, family, group).
OVERRIDES = {
    "Anisoptera": ("SUBORDER", "Insecta", "Odonata", None, "insect"),
    "Zygoptera": ("SUBORDER", "Insecta", "Odonata", None, "insect"),
    "Colias": ("GENUS", "Insecta", "Lepidoptera", "Pieridae", "insect"),
    "Centropus": ("GENUS", "Aves", "Cuculiformes", "Cuculidae", "bird"),
    "Gazella": ("GENUS", "Mammalia", "Artiodactyla", "Bovidae", "mammal"),
    "Mustela": ("GENUS", "Mammalia", "Carnivora", "Mustelidae", "mammal"),
    "Isopoda": ("ORDER", "Malacostraca", "Isopoda", None, "crustacean"),
    "Astacidea": ("INFRAORDER", "Malacostraca", "Decapoda", None, "crustacean"),
    "Paguroidea": ("SUPERFAMILY", "Malacostraca", "Decapoda", None, "crustacean"),
    "Cicindelinae": ("SUBFAMILY", "Insecta", "Coleoptera", "Carabidae", "insect"),
    "Scarabaeinae": ("SUBFAMILY", "Insecta", "Coleoptera", "Scarabaeidae", "insect"),
    "Dynastinae": ("SUBFAMILY", "Insecta", "Coleoptera", "Scarabaeidae", "insect"),
    "Caelifera": ("SUBORDER", "Insecta", "Orthoptera", None, "insect"),
    "Phasmatodea": ("ORDER", "Insecta", "Phasmida", None, "insect"),
    "Lutrinae": ("SUBFAMILY", "Mammalia", "Carnivora", "Mustelidae", "mammal"),
}

# ---------------------------------------------------------------- http + cache
_cache = {}
_lock = threading.Lock()


def load_cache():
    global _cache
    if CACHE.exists():
        try:
            _cache = json.loads(CACHE.read_text())
        except json.JSONDecodeError:
            _cache = {}


def save_cache():
    CACHE.parent.mkdir(parents=True, exist_ok=True)
    with _lock:
        data = json.dumps(_cache)
    CACHE.write_text(data)


def get_json(url):
    with _lock:
        if url in _cache:
            return _cache[url]
    result = None
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=120) as r:
                result = json.loads(r.read().decode("utf-8"))
            break
        except urllib.error.HTTPError as e:
            if e.code in (404, 400):
                result = None
                break
            time.sleep(1.5 * (attempt + 1))
        except Exception:  # noqa: BLE001  network hiccup -> retry
            time.sleep(1.5 * (attempt + 1))
    else:
        return None  # don't cache transient failures
    with _lock:
        _cache[url] = result
    return result


def q(s):
    return urllib.parse.quote(s, safe="")


# ---------------------------------------------------------------- labels
def norm(label):
    s = re.sub(r"^n\d{8}\s+", "", label.strip())
    s = s.split(",")[0].strip().replace("_", " ").lower()
    return s


def read_labels(name):
    p = MODELS_DIR / f"{name}.labels.txt"
    if not p.exists():
        return None
    return [l.rstrip("\n") for l in p.read_text(encoding="utf-8").splitlines() if l.strip()]


def build_label_refs():
    """Return {model: [None | (query_name, variant, common, group)]}."""
    refs = {}
    for model in ("birds", "insects", "plants"):
        labels = read_labels(model)
        if labels is None:
            continue
        out = []
        for lab in labels:
            name = lab.strip()
            if name.lower() in ("background", "none", "") or name.lower().startswith("background"):
                out.append(None)
            else:
                out.append((name, None, None, MODEL_GROUP[model]))
        refs[model] = out

    labels = read_labels("general")
    if labels is not None:
        tsv = {}
        for line in TSV.read_text(encoding="utf-8").splitlines():
            if not line.strip() or line.startswith("#"):
                continue
            parts = line.split("\t")
            tsv[parts[0].strip().lower()] = (parts[1].strip(), parts[2].strip() if len(parts) > 2 else None)
        n = [norm(l) for l in labels]
        start = 1 if n and n[0] in ("background", "dummy", "???") else 0
        animal_end = start + 398  # ImageNet classes 0..397 are animals
        try:
            dog_a, dog_b = n.index("chihuahua"), n.index("mexican hairless")
        except ValueError:
            dog_a, dog_b = -1, -2
        out = []
        for i, lab in enumerate(n):
            if i < start or i >= animal_end:
                out.append(None)
            elif dog_a <= i <= dog_b:
                out.append(("Canis lupus familiaris", labels[i].split(",")[0].replace("_", " ").strip().title(), "Dog", "mammal"))
            elif lab in CATS:
                out.append(("Felis catus", CATS[lab], "Cat", "mammal"))
            elif lab in tsv:
                sci, common = tsv[lab]
                out.append((sci, None, common, None))
            else:
                out.append(None)
        refs["general"] = out
    return refs


# ---------------------------------------------------------------- lookups
def gbif_match(name, kingdom=None):
    hint = f"&kingdom={kingdom}" if kingdom else ""
    d = get_json(f"https://api.gbif.org/v1/species/match?name={q(name)}&verbose=false{hint}")
    if d and kingdom and d.get("kingdom") not in (None, kingdom):
        d = None  # a homonym in another kingdom
    if d and d.get("matchType") not in (None, "NONE") and d.get("usageKey"):
        return {
            "key": d.get("acceptedUsageKey") or d.get("usageKey"),
            "rank": d.get("rank"), "kingdom": d.get("kingdom"), "phylum": d.get("phylum"),
            "class": d.get("class"), "order": d.get("order"), "family": d.get("family"),
            "canonical": d.get("canonicalName"),
        }
    d = get_json(f"https://api.gbif.org/v2/species/match?scientificName={q(name)}")
    if d and d.get("usage"):
        u = d.get("acceptedUsage") or d["usage"]
        cls = {c.get("rank", "").lower(): c.get("name") for c in d.get("classification", [])}
        return {"key": u.get("key"), "rank": u.get("rank"), "kingdom": cls.get("kingdom"),
                "phylum": cls.get("phylum"), "class": cls.get("class"), "order": cls.get("order"),
                "family": cls.get("family"), "canonical": u.get("canonicalName") or u.get("name")}
    return None


def gbif_count(key):
    d = get_json(f"https://api.gbif.org/v1/occurrence/search?taxonKey={key}&limit=0")
    return d.get("count") if d else None


MIN_COUNTRY_RECORDS = 3  # ignore countries with only a stray record or two (vagrants, mislabels)


def gbif_countries(key):
    """ISO country codes where the species has been observed in the wild."""
    d = get_json(f"https://api.gbif.org/v1/occurrence/search?taxonKey={key}&limit=0&facet=country"
                 "&facetLimit=300&basisOfRecord=HUMAN_OBSERVATION&occurrenceStatus=PRESENT")
    if not d:
        return None
    counts = (d.get("facets") or [{}])[0].get("counts", [])
    return sorted(c["name"] for c in counts if c.get("count", 0) >= MIN_COUNTRY_RECORDS and len(c.get("name", "")) == 2)


def gbif_iucn(key):
    d = get_json(f"https://api.gbif.org/v1/species/{key}/iucnRedListCategory")
    return d.get("code") if d else None


def gbif_vernacular(key):
    d = get_json(f"https://api.gbif.org/v1/species/{key}/vernacularNames?limit=300")
    if not d:
        return None
    names = {}
    for r in d.get("results", []):
        if r.get("language") in ("eng", "en") and r.get("vernacularName"):
            v = r["vernacularName"].strip()
            names[v.lower()] = (names.get(v.lower(), (0, v))[0] + 1, v)
    if not names:
        return None
    return max(names.values())[1]


def wiki_summary(name):
    d = get_json(f"https://en.wikipedia.org/api/rest_v1/page/summary/{q(name.replace(' ', '_'))}")
    if not d or d.get("type") != "standard":
        return None
    return {"title": d.get("title") or "", "extract": d.get("extract") or "",
            "description": d.get("description") or ""}


def wiki_is_about(name, w):
    """True if the Wikipedia page we were redirected to is about this taxon,
    not its genus/family or a different species. (Summaries drop the
    scientific name in parentheses, so we judge by the page title.)"""
    title = re.sub(r"\s*\(.*\)$", "", w["title"]).strip()
    if title.lower() == name.lower():
        return True
    words = name.split()
    if len(words) >= 2:
        if title.lower() == words[0].lower():          # genus page
            return False
        if "×" in name:                                 # hybrids: only exact pages
            return False
        if re.search(r"\b(genus|family|subfamily|order|tribe)\b", w["description"].lower()):
            return False
    return True


def group_of(m, fallback):
    if fallback:
        return fallback
    if not m:
        return "other"
    k, c, p = (m.get("kingdom") or ""), (m.get("class") or ""), (m.get("phylum") or "")
    if k == "Plantae":
        return "plant"
    if k == "Fungi":
        return "fungus"
    return {
        "Aves": "bird", "Insecta": "insect", "Mammalia": "mammal", "Amphibia": "amphibian",
        "Reptilia": "reptile", "Squamata": "reptile", "Testudines": "reptile", "Crocodylia": "reptile",
        "Arachnida": "arachnid", "Actinopterygii": "fish", "Elasmobranchii": "fish",
        "Chondrichthyes": "fish", "Malacostraca": "crustacean", "Gastropoda": "mollusc",
        "Cephalopoda": "mollusc", "Polyplacophora": "mollusc", "Chilopoda": "other",
    }.get(c, "mollusc" if p == "Mollusca" else "other")


ICONIC = {
    "Aves": ("bird", "Animalia"), "Insecta": ("insect", "Animalia"), "Plantae": ("plant", "Plantae"),
    "Arachnida": ("arachnid", "Animalia"), "Mammalia": ("mammal", "Animalia"),
    "Reptilia": ("reptile", "Animalia"), "Amphibia": ("amphibian", "Animalia"),
    "Actinopterygii": ("fish", "Animalia"), "Mollusca": ("mollusc", "Animalia"),
    "Fungi": ("fungus", "Fungi"), "Animalia": (None, "Animalia"),
}


def inat_top_species(limit):
    """iNaturalist's most-observed species worldwide (research grade): the ones
    people actually come across, from every group including flies and spiders."""
    out = []
    for page in range(1, limit // 500 + 1):
        d = get_json("https://api.inaturalist.org/v1/observations/species_counts?"
                     f"quality_grade=research&per_page=500&page={page}&locale=en")
        time.sleep(1.0)  # iNaturalist asks for <= 1 request/second
        if not d:
            print(f"  iNaturalist page {page} failed")
            continue
        for r in d.get("results", []):
            t = r.get("taxon") or {}
            name = t.get("name") or ""
            if t.get("rank") != "species" or "×" in name or len(name.split()) != 2:
                continue
            group, kingdom = ICONIC.get(t.get("iconic_taxon_name"), (None, None))
            if not kingdom:
                continue
            common = t.get("preferred_common_name")
            out.append((name, common[0].upper() + common[1:] if common else None, group, kingdom, r.get("count")))
    return out


def lookup(item):
    name, common_hint, group_hint, kingdom = item
    m = gbif_match(name, kingdom)
    if name in OVERRIDES:
        rank, cls, order, family, grp = OVERRIDES[name]
        m = dict(m or {}, rank=rank, kingdom="Animalia", **{"class": cls}, order=order, family=family)
        group_hint = grp
    occ = iucn = vern = countries = None
    if m and m.get("key"):
        occ = gbif_count(m["key"])
        iucn = gbif_iucn(m["key"])
        vern = gbif_vernacular(m["key"])
        if m.get("rank") in ("SPECIES", "SUBSPECIES", "VARIETY", "FORM"):
            countries = gbif_countries(m["key"])
    # Homonyms: look these up on Wikipedia by their common name ("Dragonfly").
    w = wiki_summary(common_hint if name in OVERRIDES and common_hint else name)
    summary = None
    wiki_common = None
    if w and w["extract"] and wiki_is_about(name, w):
        summary = w["extract"]
        t = re.sub(r"\s*\(.*\)$", "", w["title"]).strip()
        if t.lower() != name.lower():
            wiki_common = t
    common = COMMON_OVERRIDE.get(name) or common_hint or wiki_common or vern or name
    common = common[0].upper() + common[1:]
    if summary and len(summary) > 700:
        cut = summary[:700]
        summary = cut[: cut.rfind(". ") + 1] if ". " in cut else cut + "…"
    if not summary:
        bits = []
        if m and m.get("family"):
            bits.append(f"a member of the family {m['family']}")
        if m and m.get("order"):
            bits.append(f"in the order {m['order']}")
        summary = f"{common} ({name}) is " + (" ".join(bits) if bits else "a living organism") + "."
    return name, {
        "sci": name,
        "common": common,
        "group": group_of(m, group_hint),
        "rank": (m or {}).get("rank"),
        "kingdom": (m or {}).get("kingdom"),
        "phylum": (m or {}).get("phylum"),
        "class": (m or {}).get("class"),
        "order": (m or {}).get("order"),
        "family": (m or {}).get("family"),
        "occ": occ,
        "iucn": iucn,
        "countries": countries,
        "summary": summary,
    }


# ---------------------------------------------------------------- rarity
def assign_rarity(species, cuts=(0.04, 0.12, 0.30, 0.60)):
    """cuts: fraction of species (fewest sightings first, within a group) up to each tier, rarest first."""
    by_group = {}
    for sid, s in species.items():
        if s["occ"] is not None and s["occ"] > 0:
            by_group.setdefault(s["group"], []).append(math.log10(s["occ"]))
    for g in by_group:
        by_group[g].sort()
    for sid, s in species.items():
        if sid in DOMESTIC:
            tier = 0
        elif not s["occ"]:
            tier = 2
        else:
            vals = by_group[s["group"]]
            v = math.log10(s["occ"])
            # fraction of species in this group with fewer records
            lo, hi = 0, len(vals)
            while lo < hi:
                mid = (lo + hi) // 2
                if vals[mid] < v:
                    lo = mid + 1
                else:
                    hi = mid
            frac = lo / max(1, len(vals))
            tier = 0
            for t, c in enumerate((*cuts[:3], GROUP_COMMON.get(s["group"], cuts[3]))):
                if frac < c:
                    tier = 4 - t
                    break
        # Threatened species are rarer finds regardless of record counts.
        if s["iucn"] in ("VU", "NT") and tier >= 3:
            tier = 4  # seldom seen as well as threatened, like the snow leopard
        if s["iucn"] in ("CR", "EW"):
            tier = 4
        elif s["iucn"] == "EN":
            tier = max(tier, 4)
        elif s["iucn"] == "VU":
            tier = max(tier, 3)
        elif s["iucn"] == "NT":
            tier = max(tier, 2)
        if sid in DOMESTIC or sid in HOUSEHOLD:
            tier = 0
        s["rarity"] = tier
    # Sightings are mostly recorded for the species, not the race, so races would all look rare.
    for sid, s in species.items():
        parent = species.get(" ".join(sid.split()[:2]))
        if len(sid.split()) == 3 and s.get("rank") != "SPECIES" and parent and sid not in DOMESTIC and sid not in OWN_RARITY:
            s["rarity"] = parent["rarity"]


def by_country(name):
    key = (gbif_match(name) or {}).get("key")
    d = get_json(f"https://api.gbif.org/v1/occurrence/search?taxonKey={key}&limit=0&facet=country"
                 "&facetLimit=300&basisOfRecord=HUMAN_OBSERVATION&occurrenceStatus=PRESENT") if key else None
    if not d:
        sys.exit(f"GBIF didn't answer for {name}")
    return {c["name"]: c["count"] for c in (d.get("facets") or [{}])[0].get("counts", [])}


def wild_only(species):
    """Leaves farm and pet forms out of their wild species' sightings and countries."""
    for wild, (tame, native) in WILD.items():
        if wild in species:
            all_, pets = by_country(wild), by_country(tame)
            left = {c: n - pets.get(c, 0) for c, n in all_.items() if not native or c in native.split()}
            species[wild]["occ"] = sum(n for n in left.values() if n > 0)
            species[wild]["countries"] = sorted(c for c, n in left.items() if n >= MIN_COUNTRY_RECORDS and len(c) == 2)
    if DINGO[0] in species:
        species[DINGO[0]]["occ"] = DINGO[1]


# ---------------------------------------------------------------- the longer list
# The longer list (50,000) reaches much further into seldom-seen species, so a smaller share of it is Common.
LONG_CUTS = (0.05, 0.30, 0.70, 0.90)
# Mammals are few and well recorded: with the shared cut even wolves and bears were Common.
GROUP_COMMON = {"mammal": 0.96}


def sightings(key):
    """How many wild sightings GBIF has (from the same cached answer as the countries)."""
    d = get_json(f"https://api.gbif.org/v1/occurrence/search?taxonKey={key}&limit=0&facet=country"
                 "&facetLimit=300&basisOfRecord=HUMAN_OBSERVATION&occurrenceStatus=PRESENT") if key else None
    return d.get("count") if d else None


def lookup_extra(item):
    """Card data for a species from the longer list; taxonomy and countries are already known."""
    name, i = item
    w = wiki_summary(name)
    summary = wiki_common = None
    if w and w["extract"] and wiki_is_about(name, w):
        summary = w["extract"]
        t = re.sub(r"\s*\(.*\)$", "", w["title"]).strip()
        if t.lower() != name.lower():
            wiki_common = t
    common = i.get("common") or wiki_common or name
    common = common[0].upper() + common[1:]
    if summary and len(summary) > 700:
        cut = summary[:700]
        summary = cut[: cut.rfind(". ") + 1] if ". " in cut else cut + "…"
    if not summary:
        bits = [f"a member of the family {i['family']}"] if i.get("family") else []
        bits += [f"in the order {i['order']}"] if i.get("order") else []
        summary = f"{common} ({name}) is " + (" ".join(bits) if bits else "a living organism") + "."
    return name, {
        "sci": name, "common": common, "group": i.get("group") or "other", "rank": "SPECIES",
        **{k: i.get(k) for k in ("kingdom", "phylum", "class", "order", "family")},
        "occ": sightings(i.get("key")), "iucn": gbif_iucn(i["key"]) if i.get("key") else None,
        "countries": i.get("countries"), "summary": summary,
    }


def add_longer_list(species, plan):
    """Adds the species from a "Compare models" plan, then ranks every species together by wild
    sightings, so a card's rarity means the same whichever list its species came from."""
    info = json.loads(Path(plan).read_text())
    info = {n: info["info"][n] for n in info["ids"]}
    extra = [(n, i) for n, i in info.items() if n not in species]
    print(f"Longer list: looking up {len(extra)} more species…", flush=True)
    new = {}
    with ThreadPoolExecutor(max_workers=12) as ex:
        for name, data in ex.map(lookup_extra, extra):
            new[name] = data
            if len(new) % 1000 == 0:
                print(f"  {len(new)}/{len(extra)}", flush=True)
                save_cache()
    save_cache()
    before = {sid: s["rarity"] for sid, s in species.items()}
    for sid, s in species.items():  # the original species: same measure as the new ones
        v = sightings(info[sid].get("key")) if sid in info else None
        s["occ"] = v or s["occ"]
    species.update(new)
    wild_only(species)
    assign_rarity(species, LONG_CUTS)
    moves = [species[sid]["rarity"] - r for sid, r in before.items()]
    print(f"  original species: {moves.count(0)} keep their rarity, {sum(m < 0 for m in moves)} become more common, {sum(m > 0 for m in moves)} rarer")
    for label, some in (("original", before), ("new", new)):
        c = [sum(species[sid]["rarity"] == t for sid in some) for t in range(5)]
        print(f"  {label}: " + ", ".join(f"{TIERS[t]} {c[t]}" for t in range(5)))
    for sid in ("Turdus migratorius", "Danaus plexippus", "Vulpes vulpes", "Amanita phalloides", "Panthera uncia", "Lucanus cervus", "Upupa epops", "Taraxacum officinale"):
        if sid in before:
            print(f"    {species[sid]['common']}: {TIERS[before[sid]]} -> {TIERS[species[sid]['rarity']]} ({species[sid]['occ']} sightings)")
    print(f"  {sum(1 for s in new.values() if s['summary'].endswith('.') and ' is a member of the family ' in s['summary'])} without a Wikipedia summary, "
          f"{sum(1 for s in new.values() if not s['occ'])} without sightings, {sum(1 for s in new.values() if s['common'] == s['sci'])} without a common name")


# ---------------------------------------------------------------- main
def main():
    load_cache()
    refs = build_label_refs()
    if not refs:
        print("No model label files found; run tools/fetch_models.py first.")
        sys.exit(1)
    items = {}
    for model, lst in refs.items():
        # Labels from the general (ImageNet) model are all animals; the AIY models'
        # lookups stay unhinted so earlier cached results are reused.
        kingdom = "Animalia" if model == "general" else None
        for r in lst:
            if r and r[0] not in items:
                items[r[0]] = (r[0], r[2], r[3], kingdom)
            elif r and r[2] and not items[r[0]][1]:
                items[r[0]] = (r[0], r[2], items[r[0]][2] or r[3], items[r[0]][3])
    inat_counts = {}
    top = inat_top_species(INAT_TOP)
    for name, common, group, kingdom, count in top:
        inat_counts[name] = count
        if name not in items:
            items[name] = (name, common, group, kingdom)
    for name in sorted(HOUSEHOLD):  # make sure household species can be caught
        if name not in items:
            items[name] = (name, None, None, "Animalia")
    print(f"iNaturalist top species: {len(top)} ({sum(1 for n in inat_counts if n in items)} total in list)")
    print(f"Looking up {len(items)} species…")
    species = {}
    done = 0
    with ThreadPoolExecutor(max_workers=12) as ex:
        for name, data in ex.map(lookup, items.values()):
            species[name] = data
            done += 1
            if done % 250 == 0:
                print(f"  {done}/{len(items)}")
                save_cache()
    save_cache()
    for name, count in inat_counts.items():
        if name in species:
            species[name]["inat"] = count
    assign_rarity(species)
    plan = __import__("os").environ.get("LONGER_LIST")
    if plan:
        add_longer_list(species, plan)

    # Hand-picked fun facts: per species, or for a whole family ("family:Tipulidae").
    family_facts = {}
    for line in FACTS.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        key, fact = line.split("\t", 1)
        if key.startswith("family:"):
            family_facts[key[7:]] = fact.strip()
        elif key in species:
            species[key]["fact"] = fact.strip()
        else:
            print(f"  fun fact for unknown species: {key}")

    models_out = {}
    for model, lst in refs.items():
        models_out[model] = [None if r is None else (r[0] if r[1] is None else [r[0], r[1]]) for r in lst]
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({"version": 1, "models": models_out, "species": species, "familyFacts": family_facts},
                              ensure_ascii=False, separators=(",", ":")), encoding="utf-8")

    counts = [0] * 5
    for s in species.values():
        counts[s["rarity"]] += 1
    print(f"Wrote {OUT} ({OUT.stat().st_size/1e6:.1f} MB): {len(species)} species")
    print("  " + ", ".join(f"{TIERS[i]} {counts[i]}" for i in range(5)))
    groups = {}
    for s in species.values():
        groups[s["group"]] = groups.get(s["group"], 0) + 1
    print("  " + ", ".join(f"{g} {n}" for g, n in sorted(groups.items(), key=lambda x: -x[1])))
    with_c = [s for s in species.values() if s.get("countries")]
    print(f"  {len(with_c)} species with country data, "
          f"{len({c for s in with_c for c in s['countries']})} countries")
    no_occ = sum(1 for s in species.values() if not s["occ"])
    print(f"  {no_occ} without GBIF record counts")
    if len(species) < 100:
        print("Too few species; something went wrong.")
        sys.exit(1)


def rerate(path, group=None):
    """Applies the rarity rules to finished card data, without looking every species up again."""
    db = json.loads(Path(path).read_text())
    species = db["species"]
    before = {i: (s["rarity"], s["occ"], len(s.get("countries") or [])) for i, s in species.items()}
    if not group:
        wild_only(species)
    assign_rarity(species, LONG_CUTS)
    if group:  # only this group's rule changed: species near a border in other groups, or lower down, stay as they were
        for i, s in species.items():
            if s["group"] != group or before[i][0] != 0 or " " not in i:
                s["rarity"] = before[i][0]
    changed = [i for i in species if species[i]["rarity"] != before[i][0]]
    print(f"{len(changed)} species change rarity")
    for i in dict.fromkeys([*WILD, *changed]):
        s, (r, occ, n) = species[i], before[i]
        print(f"  {i} ({s['common']}): {TIERS[r]} -> {TIERS[s['rarity']]}; {occ} -> {s['occ']} sightings; {n} -> {len(s.get('countries') or [])} countries")
    Path(path).write_text(json.dumps(db, ensure_ascii=False, separators=(",", ":")))


if __name__ == "__main__":
    main()
