"""How well the danger warnings work on the stored test photos (their fingerprints, no photos needed).
Follows the app: Classifier.identify, then Dangers.of and Dangers.lookalike. Needs grow/old, grow/teach and the published data in grow/."""
import json
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

import danger
import photo_teach as full

W = Path("grow")
ORDER = "UGCD"  # like the app: unknown counts as "above" green only for wording, both are "no warning"
WARN = {"G": 0, "U": 0, "C": 1, "D": 2}


def main():
    meta = json.loads((W / "bioclip-2.5_meta.json").read_text())
    ids, dim, scale = meta["ids"], meta["dim"], meta["logit_scale"]
    raw = np.fromfile(W / "bioclip-2.5_text_i8.bin", np.int8, len(ids) * dim).reshape(-1, dim).astype(np.float32)
    text = (raw * np.fromfile(W / "bioclip-2.5_text_i8.bin", "<f4", offset=len(ids) * dim)[:, None]).T
    late = np.zeros(len(ids), np.float32)
    late[meta["late_from"]:meta["late_to"]] = meta["late_handicap"]
    species, table = json.loads((W / "species.json").read_text())["species"], danger.rules()
    level = {i: danger.rate(e, table)[0][0] for i, e in species.items()}
    of = defaultdict(list)
    for i, e in species.items():
        for name in {e.get("class"), e.get("order"), e.get("family"), e["sci"].split()[0]} - {None}:
            of[e["group"], name].append(level[i])

    def members(group, name):
        x = of[group, name]
        c = {k: x.count(k) / max(1, len(x)) for k in "DCG"}
        return "D" if c["D"] >= .5 else "C" if c["D"] >= .005 or c["C"] >= .05 else "G" if c["G"] >= .9 else "U"

    def grouped(e, rank, name):
        own = members(e["group"], name)
        if rank == "genus" and WARN[own] == 0 and e.get("family"):
            wide = members(e["group"], e["family"])
            return wide if WARN[wide] else own
        return own

    hint = {}
    def weights(country):
        if country not in hint:
            hint[country] = np.array([1 if i not in species or not species[i].get("countries") or country in species[i]["countries"] else .1 for i in ids], np.float32)
        return hint[country]

    tests, img = [], []
    for folder in ("old", "teach"):
        plan = json.loads((W / folder / "plan.json").read_text())
        _, _, t, e = full.load(W / folder, plan)
        tests += t
        img.append(e)
    img = np.concatenate(img)
    kin = lambda i: i if i.startswith("Canis lupus") else " ".join(i.split()[:2])  # noqa: E731
    seen, misses, alarms = defaultdict(Counter), defaultdict(list), Counter()
    cuts = (0.02, 0.05, 0.10)
    two = {" ".join(i.split()[:2]): i for i in reversed(list(species))}
    for lo in range(0, len(tests), 60):
        part = tests[lo:lo + 60]
        n, crops = img[lo:lo + 60].shape[:2]
        lg = scale * (img[lo:lo + 60].reshape(-1, dim) @ text) - late
        lg = np.exp(lg - lg.max(axis=1, keepdims=True))
        probs = (lg / lg.sum(axis=1, keepdims=True)).reshape(n, crops, -1).mean(axis=1)
        for t, p in zip(part, probs):
            true = next((a for a in [*(t.get("answers") or []), t.get("answer"), t.get("species")] if a in species), None) or two.get(" ".join((t.get("species") or "").split()[:2]))
            if not true:
                continue
            if t.get("country"):
                p = p * weights(t["country"])
                p = p / p.sum()
            top = np.argpartition(-p, 30)[:30]
            ranked = [(ids[k], float(p[k])) for k in top[np.argsort(-p[top])] if ids[k] in species]
            if not ranked:
                continue
            forms = {}
            for i, s in [r for r in ranked if r[1] >= ranked[0][1] * .15][:6]:
                forms.setdefault(kin(i), [i, 0])[1] += s
            best = sorted(map(tuple, forms.values()), key=lambda x: -x[1])
            sure, lead = meta["min_confidence"], meta["min_lead"]
            answer, shown = None, "U"
            if best[0][1] >= sure and best[0][1] >= lead * (best[1][1] if len(best) > 1 else 0):
                answer, shown, group = best[0][0], level[best[0][0]], species[best[0][0]]["group"]
            else:
                group = None
                for rank, key in (("genus", lambda e: e["sci"].split()[0]), ("family", lambda e: e.get("family")), ("order", lambda e: e.get("order")), ("class", lambda e: e.get("class"))):
                    sums = Counter()
                    for i, s in best:
                        if key(species[i]):
                            sums[key(species[i])] += s
                    if sums and sums.most_common(1)[0][1] >= sure:
                        name = sums.most_common(1)[0][0]
                        e = next(species[i] for i, _ in best if key(species[i]) == name)
                        shown, group, answer = grouped(e, rank, name), e["group"], f"({name})"
                        break
            kind = {"Elapidae": "snakes", "Viperidae": "snakes", "Colubridae": "snakes"}.get(species[true].get("family"), species[true]["group"])
            for cut in cuts:
                extra = max([WARN[level[i]] for i, s in ranked if s >= cut and i != answer and WARN[level[i]] > WARN[shown]
                             and (level[i] == "D" or species[i]["group"] == group)], default=0)
                got = max(WARN[shown], extra)
                for k in (kind, "all"):
                    seen[cut, level[true], k][("warned: red" if got == 2 else "warned: orange" if got else "not sure, no warning" if not answer else f"no warning ({'green' if shown == 'G' else 'grey'})")] += 1
                    if extra:
                        seen[cut, level[true], k]["because of a lookalike"] += 1
                    seen[cut, level[true], k]["photos"] += 1
                if cut == .05 and level[true] == "D" and got == 0:
                    misses[kind].append(f"{true} -> {answer or 'not sure'} ({best[0][0]} {best[0][1]:.2f})")
                if cut == .05 and level[true] == "G" and extra:
                    alarms[next(i for i, s in ranked if s >= cut and WARN[level[i]] == extra)] += 1
        if lo % 3000 == 0:
            print(f"  {lo:,}/{len(tests):,}", flush=True)
    for (cut, lv, k), c in sorted(seen.items(), key=lambda x: (x[0][1], x[0][2], x[0][0])):
        if c["photos"] >= 15:
            print(f"RESULT {lv} {k} at {cut}: {c['photos']} photos | " + ", ".join(f"{w} {100 * v / c['photos']:.1f}%" for w, v in c.most_common() if w != "photos"))
    for k, x in misses.items():
        print(f"MISSED {k} ({len(x)}): " + "; ".join(x[:25]))
    print("ALARMS " + "; ".join(f"{i} {n}" for i, n in alarms.most_common(40)))


if __name__ == "__main__":
    main()
