#!/usr/bin/env python3
"""Share of the person's requirements that a test pins, as one JSON number 0-1.

- a requirement is a heading `### R-<area>-<nnn> · <status>` in
  docs/requirements/*.md; `superseded` and `dropped` ones are left out, since
  nobody wants them any more. `requested` ones count: unpinned is the truth;
- a test pins one by citing its ID in a `// pins R-undo-001` comment (several
  IDs may follow, comma-separated) anywhere under app/src/test, by convention
  directly above the @Test;
- a cited ID that no current requirement has (a typo, a superseded item) pins
  nothing.

Run from the repo root (waterplane does). `--explain` lists each requirement
and the test files citing it on stderr. On any error: nothing on stdout, the
reason on stderr, exit 1.
"""
import json
import os
import re
import sys

REQS = "docs/requirements"
TEST = "app/src/test"

ID = re.compile(r"R-[a-z]+-[0-9]+")
HEADING = re.compile(r"^#{1,6}\s+(R-[a-z]+-[0-9]+)\b(.*)$", re.M)
PINS = re.compile(r"^\s*//\s*pins\b(.*)$", re.M)
GONE = {"superseded", "dropped"}


def requirements():
    if not os.path.isdir(REQS):
        raise SystemExit(f"requirements-pinned: no {REQS}/ (run from the repo root)")
    live = set()
    for name in sorted(os.listdir(REQS)):
        if not name.endswith(".md"):
            continue
        with open(os.path.join(REQS, name), encoding="utf-8") as f:
            for m in HEADING.finditer(f.read()):
                status = set(re.findall(r"[a-z]+", m.group(2).lower()))
                if not status & GONE:
                    live.add(m.group(1))
    return live


def citations():
    if not os.path.isdir(TEST):
        raise SystemExit(f"requirements-pinned: no {TEST}/ (run from the repo root)")
    cited = {}
    for dirpath, _, names in os.walk(TEST):
        for name in sorted(names):
            if not name.endswith((".kt", ".java")):
                continue
            path = os.path.join(dirpath, name)
            with open(path, encoding="utf-8", errors="replace") as f:
                for m in PINS.finditer(f.read()):
                    for rid in ID.findall(m.group(1)):
                        cited.setdefault(rid, set()).add(os.path.relpath(path, TEST))
    return cited


def main():
    live = requirements()
    if not live:
        raise SystemExit(f"requirements-pinned: no R-<area>-<nnn> headings in {REQS}/*.md")
    cited = citations()
    pinned = live & cited.keys()

    if "--explain" in sys.argv:
        for rid in sorted(live):
            print(f"{rid:22} {', '.join(sorted(cited.get(rid, ()))) or '-'}", file=sys.stderr)
        for rid in sorted(cited.keys() - live):
            print(f"{rid:22} cited but no such requirement: ignored", file=sys.stderr)
    print(json.dumps(round(len(pinned) / len(live), 4)))


if __name__ == "__main__":
    try:
        main()
    except SystemExit:
        raise
    except Exception as e:  # never print a number we did not count
        sys.exit(f"requirements-pinned: {type(e).__name__}: {e}")
