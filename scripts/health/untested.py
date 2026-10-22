#!/usr/bin/env python3
"""Share of main Kotlin files that no unit test reaches, as one JSON number 0-1.

waterplane's own `untested` reading counts a module as tested only when a test
imports it. Kotlin tests in the same package (com.childpaint) import nothing,
so that count calls almost every file untested. This one counts by name:

- a main file declares the names of its top-level class / object / interface /
  enum class / fun lines (column 0, `private` ones left out: no test can see
  them);
- it is reached when any file under app/src/test names one of them as a whole
  word, or names the file itself (`History.kt`, or its path);
- then one hop through main: a file is also reached when a directly reached main
  file names one of its declarations (PictureStoreTest reaches PictureStore,
  which reaches AtomicWrite).

Comments are stripped before searching, so a KDoc that mentions a class does
not count as using it. Run from the repo root (waterplane does). On any error:
nothing on stdout, the reason on stderr, exit 1.
"""
import json
import os
import re
import sys

MAIN = "app/src/main/java"
TEST = "app/src/test"

DECL = re.compile(
    r"^(?:@\w+(?:\([^)]*\))?\s+)*"            # annotations on the same line
    r"((?:[a-z]+\s+)*)"                         # modifiers: data, sealed, private...
    r"(?:class|object|interface|fun)\s+"
    r"(?:<[^>]*>\s*)?"                          # fun <T> name
    r"(?:[\w.]+(?:<[^>]*>)?\??\.)?"             # extension receiver: fun File.name
    r"(\w+)",
    re.M,
)


def strip_comments(src):
    """Drop // and /* */ comments, leaving strings (and what they name) alone."""
    out = []
    i, n = 0, len(src)
    while i < n:
        if src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j < 0 else j
        elif src.startswith("/*", i):
            depth, i = 1, i + 2
            while i < n and depth:  # Kotlin block comments nest
                if src.startswith("/*", i):
                    depth, i = depth + 1, i + 2
                elif src.startswith("*/", i):
                    depth, i = depth - 1, i + 2
                else:
                    i += 1
            out.append(" ")
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j])
            i = j
        elif src[i] in "\"'":
            quote, j = src[i], i + 1
            while j < n and src[j] != quote and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            out.append(src[i:j + 1])
            i = j + 1
        else:
            out.append(src[i])
            i += 1
    return "".join(out)


def kotlin_files(root):
    found = []
    for dirpath, _, names in os.walk(root):
        found += [os.path.join(dirpath, f) for f in names if f.endswith(".kt")]
    return sorted(found)


def read(path):
    with open(path, encoding="utf-8") as f:
        return strip_comments(f.read())


def declarations(src):
    return {m.group(2) for m in DECL.finditer(src) if "private" not in m.group(1).split()}


def names_any(text, words):
    return any(re.search(r"\b" + re.escape(w) + r"\b", text) for w in words)


def main():
    for d in (MAIN, TEST):
        if not os.path.isdir(d):
            raise SystemExit(f"untested: no {d}/ (run from the repo root)")
    mains = kotlin_files(MAIN)
    if not mains:
        raise SystemExit(f"untested: no .kt files under {MAIN}/")
    tests = [os.path.join(dp, f) for dp, _, fs in os.walk(TEST) for f in fs]
    if not tests:
        raise SystemExit(f"untested: nothing under {TEST}/")

    text = {p: read(p) for p in mains}
    decls = {p: declarations(text[p]) for p in mains}
    test_text = "\n".join(read(p) for p in tests if p.endswith(".kt"))
    test_raw = "\n".join(open(p, encoding="utf-8", errors="replace").read() for p in tests)

    def reached_from(body, raw, p):
        rel = os.path.relpath(p, MAIN)
        return (names_any(body, decls[p])
                or os.path.basename(p) in raw or rel in raw or p in raw)

    direct = {p for p in mains if reached_from(test_text, test_raw, p)}
    hop = {q for q in mains if q not in direct
           and any(names_any(text[p], decls[q]) for p in direct)}
    untested = len(mains) - len(direct | hop)

    if "--explain" in sys.argv:
        for p in mains:
            how = "test" if p in direct else "hop" if p in hop else "-"
            print(f"{how:5} {os.path.relpath(p, MAIN)}", file=sys.stderr)
    print(json.dumps(round(untested / len(mains), 4)))


if __name__ == "__main__":
    try:
        main()
    except SystemExit:
        raise
    except Exception as e:  # never print a number we did not count
        sys.exit(f"untested: {type(e).__name__}: {e}")
