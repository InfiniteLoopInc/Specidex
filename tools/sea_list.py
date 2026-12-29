"""Writes app/src/main/assets/sea.txt (the animals that count for the Deep diver achievement) from marine.json (tools/marine.py).

  python tools/sea_list.py species.json marine.json"""
import json
import sys
from collections import defaultdict
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/sea.txt"
GROUPS = {"fish", "mollusc", "crustacean", "other", "mammal", "reptile"}
# WoRMS lists these as marine, but people meet them on land
LAND = set("Chilopoda Diplopoda Collembola Crocodylia Coenobitidae Gecarcinidae Naja Vulpes".split())
# In both sea and fresh water: all count, except these, which people mostly meet in rivers and lakes
RIVER = set("""Cottus Richardsonius Sarotherodon Salariopsis Galaxiidae Eleotridae Synbranchidae Dorosoma Gasterosteidae Poeciliidae Anguillidae
Sicyopterus Stiphodon Rhinogobius Sicyopus Neogobius Gymnogobius Glossogobius Plecoglossus Hypomesus Dajaus Neoarius Notesthes Salvelinus Coregonus
Lutra Lontra Eriocheir Macrobrachium Caridina Leucochloridium Nerodia Thamnophis Podocnemis Podocnemididae""".split())
RIVER_SPECIES = {"Oncorhynchus mykiss", "Oncorhynchus clarkii", "Salmo trutta", "Alosa chrysochloris", "Kuhlia rupestris", "Palaemon paucidens",
                 "Neophocaena asiaeorientalis", "Lampetra ayresii"}


def main():
    species, known = (json.load(open(p)) for p in sys.argv[1:3])
    genus = defaultdict(list)
    for n, m in known.items():
        genus[n.split()[0]].append(bool(m[0] and not m[2]))
    out = []
    for e in species["species"].values():
        w = e["sci"].split()
        if e["group"] not in GROUPS or len(w) < 2:
            continue
        names = {w[0], e["family"], e["order"], e["class"]}
        m = known.get(" ".join(w[:2]))
        if m is None or all(x is None for x in m):  # not in WoRMS under this name: like the rest of its genus
            sea = sum(genus[w[0]]) > len(genus[w[0]]) / 2
        else:
            sea = bool(m[0]) and not (m[2] and (names & RIVER or " ".join(w[:2]) in RIVER_SPECIES))
        if sea and not names & LAND:
            out.append(e["sci"])
    OUT.write_text("\n".join(sorted(set(out))) + "\n")
    print(len(set(out)), "sea animals")


if __name__ == "__main__":
    main()
