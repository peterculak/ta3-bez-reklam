#!/usr/bin/env python3
"""How good the cuts found without the AI are. Reads the app's cut_log.jsonl (CutLog.kt).

  adb pull /sdcard/Android/data/<app>/files/cut_log.jsonl
  python3 docs/measure-cuts.py cut_log.jsonl [truth.json]

What is right comes from the user's own cuts, or from truth.json: {"<id>": [start, end]}, seconds in the whole recording,
read off its pictures by hand; null for an edge that can't be told. Off by 3 s or less counts as right, as in the app.
"""
import json, sys

RIGHT, NEAR = 3, 30
guesses, truth, late = {}, {}, {}
for line in open(sys.argv[1], encoding="utf-8"):
    e = json.loads(line)
    if e["what"] == "guess": guesses[e["id"]] = e
    elif e.get("start") is not None: truth[e["id"]] = [e["start"], e["end"]]
if len(sys.argv) > 2: truth.update(json.load(open(sys.argv[2], encoding="utf-8")))

tally = {"start": [], "end": []}
for id, g in guesses.items():
    cells = []
    for n, edge in enumerate(("start", "end")):
        found, right = g.get(edge), truth.get(id, [None, None])[n]
        # an edge left at the very start or end of the recording is one that wasn't found
        none = found is None or (edge == "start" and found <= 0) or (edge == "end" and found >= g["length"])
        guide = g["guideStart" if edge == "start" else "guideEnd"]
        if right is not None: tally[edge].append((None if none else found - right, guide - right))
        cells.append(f"{edge}: " + ("not found" if none else f"{found:.1f}") + ("" if right is None else f", right {right:.1f}" + ("" if none else f", off {found - right:+.1f}")))
    print(f'{g["channel"]:9} {g["title"][:32]:32} {str(g.get("by")):8}', " | ".join(cells))
print()
for edge, all in tally.items():
    if not all: print(f"{edge}: nothing to compare with yet"); continue
    off = [abs(a) for a, _ in all if a is not None]
    print(f"{edge}: {len(all)} known, right {sum(o <= RIGHT for o in off)}, within {NEAR} s {sum(o <= NEAR for o in off)}, "
          f"wrong {sum(o > NEAR for o in off)}, not found {len(all) - len(off)}; the guide's time alone right {sum(abs(b) <= RIGHT for _, b in all)}")
