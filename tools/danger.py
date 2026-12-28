"""Checks app/src/main/assets/danger.tsv against Wikipedia and against the species list.

  python tools/danger.py coverage species.json          how many species each level covers, clashes, unused rules
  python tools/danger.py species species.json out.json names.txt   what the articles of the best-known members say
  python tools/danger.py evidence species.json out.json  the sentence in the Wikipedia article behind each warning,
                                                         plus what the articles of the unrated snakes say
"""
import collections, json, re, sys, time, urllib.parse, urllib.request
from pathlib import Path

TABLE = Path(__file__).resolve().parent.parent / "app/src/main/assets/danger.tsv"
AGENT = "Specidex/1.0 (https://github.com/InfiniteLoopInc/Specidex; free offline species app)"
WORDS = re.compile(
    r"venom|poison|toxi|deadly|lethal|fatal|danger|irritat|\bsting|\bstung|urticat|harmless|bite|bitten|biting|attack|"
    r"blister|dermatitis|rash\b|burn|kill|death|rabies|disease|allerg|painful|injur|electric|constrict|spine|parasite|spray|aggressive", re.I)


def rules():
    out = {}
    for line in TABLE.read_text().splitlines():
        if line and not line.startswith("#"):
            group, name, level, kind = (line.split("\t") + [""])[:4]
            out[group, name] = (level, kind)
    return out


def rate(e, table):
    w = e["sci"].split()
    for n in (e["sci"], " ".join(w[:2]), w[0], e.get("family"), e.get("order"), e.get("class"), "group:" + e["group"]):
        if n and (e["group"], n) in table:
            return table[e["group"], n], n
    return ("U", ""), None


def article(title):
    q = urllib.parse.urlencode(dict(action="query", prop="extracts", explaintext=1, redirects=1, format="json", titles=title))
    req = urllib.request.Request("https://en.wikipedia.org/w/api.php?" + q, headers={"User-Agent": AGENT})
    for wait in (5, 30, 90):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                page = next(iter(json.load(r)["query"]["pages"].values()))
            time.sleep(0.5)
            return page.get("title"), page.get("extract", "")
        except Exception as e:
            print("  waiting:", title, e, file=sys.stderr)
            time.sleep(wait)
    return None, ""


def sentences(text):
    return [s.strip() for s in re.split(r"(?<=[.!?])\s+|\n+", text) if WORDS.search(s)]


def main():
    mode, species = sys.argv[1], json.load(open(sys.argv[2]))["species"]
    table = rules()
    levels, used = collections.defaultdict(collections.Counter), collections.Counter()
    unrated, members = [], collections.defaultdict(list)
    for i, e in species.items():
        (level, _), by = rate(e, table)
        levels[e["group"]][level] += 1
        used[e["group"], by] += 1
        members[e["group"], by].append((e.get("occ") or 0, e["sci"]))
        if level == "U" and e["group"] == "reptile":
            unrated.append(e["sci"])
    for g, c in sorted(levels.items()):
        print(g, dict(c))
    if mode == "coverage":
        print("unused:", [n for k, n in table if not used[k, n]])
        return
    if mode == "species":  # the articles of the best-known species in each group named in the last file
        found = {}
        for key in Path(sys.argv[4]).read_text().split("\n"):
            if key:
                group, name = key.split("|")
                best = [n for _, n in sorted(members[group, name], reverse=True)[:4]]
                found[key] = {n: sentences(article(n)[1])[:14] for n in best}
        json.dump(found, open(sys.argv[3], "w"), indent=1, ensure_ascii=False)
        return
    found = {}
    for (group, name), (level, kind) in table.items():
        if level in "DC" and used[group, name]:
            title, text = article(name)
            found[f"{group}|{name}"] = dict(level=level, kind=kind, title=title, say=sentences(text)[:14])
    snakes = {}
    for name in unrated:
        title, text = article(name)
        snakes[name] = dict(title=title, say=[s for s in sentences(text) if re.search("venom|harmless|poison|danger|fang", s, re.I)][:5])
    json.dump(dict(rules=found, snakes=snakes), open(sys.argv[3], "w"), indent=1, ensure_ascii=False)


if __name__ == "__main__":
    main()
