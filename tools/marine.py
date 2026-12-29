"""Which animals live in the sea, from the World Register of Marine Species (WoRMS).

  python tools/marine.py species.json marine.json

Saves, for each name WoRMS knows: [marine, brackish, freshwater, land], each 1, 0 or null (unknown)."""
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

GROUPS = {"fish", "mollusc", "crustacean", "other", "mammal", "reptile"}
AGENT = "Specidex/1.0 (https://github.com/InfiniteLoopInc/Specidex; free offline species app)"


def ask(names):
    q = "&".join("scientificnames%5B%5D=" + urllib.parse.quote(n) for n in names)
    req = urllib.request.Request(f"https://www.marinespecies.org/rest/AphiaRecordsByNames?{q}&like=false&marine_only=false", headers={"User-Agent": AGENT})
    for _ in range(5):
        try:
            with urllib.request.urlopen(req, timeout=90) as r:
                body = r.read()
                return json.loads(body) if body.strip() else [[] for _ in names]
        except urllib.error.HTTPError as e:
            wait = e.headers.get("Retry-After") or ""
            print("  waiting:", e, wait)
            time.sleep(int(wait) + 5 if wait.isdigit() else 60)
        except Exception as e:
            print("  waiting:", e)
            time.sleep(30)
    raise SystemExit("WoRMS doesn't answer")


def main():
    species = json.load(open(sys.argv[1]))["species"]
    names = sorted({" ".join(e["sci"].split()[:2]) for e in species.values() if e["group"] in GROUPS and len(e["sci"].split()) > 1})
    out = {}
    for k in range(0, len(names), 50):
        part = names[k:k + 50]
        for n, records in zip(part, ask(part)):
            records = sorted(records or [], key=lambda r: r.get("status") != "accepted")
            if records:
                r = records[0]
                out[n] = [r.get("isMarine"), r.get("isBrackish"), r.get("isFreshwater"), r.get("isTerrestrial")]
        time.sleep(1)
        if k % 1000 == 0:
            print(k, len(names), len(out), flush=True)
    json.dump(out, open(sys.argv[2], "w"))
    print(len(out), "of", len(names), "known")


if __name__ == "__main__":
    main()
