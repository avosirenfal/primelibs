#!/usr/bin/env python3
"""
Copies a module's sources out of one of the programs into this repository, renamed as these libraries name things.

    tools/lift.py REPO MODULE [--as DEST] [--package FROM] [--only FILE ...] [--skip FILE ...] [--sets main test ...]

REPO is a checkout beside this one (../prism), MODULE a module of it. Every Kotlin file under its
src/<set>/kotlin, and every resource under src/<set>/resources, is written under DEST (MODULE unless --as says
otherwise) here, in the package prime.DEST, with the program's name for itself (its root package, and its name in
words, constants and strings) made these libraries' own. What moved between modules on the way here (the old
`shared` module's parts) is imported from where it now is.

It only copies: what a file needs changed beyond its names is changed by hand afterwards, and said in
docs/migration.
"""
import argparse
import os
import re
import sys

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# The programs' names for themselves: a root package, and the name in words.
ROOTS = ["prism", "frontend", "fabricator", "xira"]

# Where what was in a program's `shared` module is now, by its name.
MOVED = {
    **{n: "concurrent" for n in ["Guarded", "Published", "Once"]},
    **{n: "values" for n in ["Value", "Handle", "PersistentListSerializer", "PersistentSetSerializer", "PersistentMapSerializer"]},
    **{n: "stored" for n in ["Stored", "OnDisk", "Snapshot", "Writers", "Loaded", "Parsed", "Format", "orElse", "mapped"]},
    "ScrollDirection": "window",
}


def renamed(text, package_from, dest):
    for root in ROOTS:
        text = re.sub(r"\b%s\." % root, "prime.", text)
        text = text.replace("llm-" + root, "prime")
        text = re.sub(r"\b%s\b" % root, "prime", text)
        text = text.replace(root.capitalize(), "Prime")
        text = text.replace(root.upper() + "_", "PRIME_")
    if package_from:
        # A module whose package was its own name, with no root (`package concurrent`).
        text = re.sub(r"^(package|import) %s\b" % re.escape(package_from), r"\1 prime.%s" % dest, text, flags=re.M)
        text = re.sub(r"\[%s\.([A-Z])" % re.escape(package_from), r"[prime.%s.\1" % dest, text)
    for name, module in MOVED.items():
        text = re.sub(r"\bprime\.shared\.%s\b" % name, "prime.%s.%s" % (module, name), text)
    return text


def main():
    args = argparse.ArgumentParser()
    args.add_argument("repo")
    args.add_argument("module")
    args.add_argument("--as", dest="dest")
    args.add_argument("--package", help="the module's package where it is not <root>.<module>")
    args.add_argument("--only", nargs="*")
    args.add_argument("--skip", nargs="*", default=[])
    args.add_argument("--sets", nargs="*")
    a = args.parse_args()

    dest = a.dest or a.module
    source = os.path.join(HERE, "..", a.repo, a.module, "src")
    count = 0

    for directory, _, files in os.walk(source):
        relative = os.path.relpath(directory, source).split(os.sep)
        if len(relative) < 2 or relative[1] not in ("kotlin", "resources", "java"):
            continue
        if a.sets and relative[0] not in a.sets:
            continue
        inner = relative[2:]
        if relative[1] in ("kotlin", "java"):
            # The package's folders: the root and the module, or the module's own name alone.
            package = (a.package or "").split(".") if a.package else None
            if package and inner[: len(package)] == package:
                inner = inner[len(package):]
            elif inner and inner[0] in ROOTS:
                inner = inner[2:] if len(inner) > 1 else []
            inner = ["prime"] + dest.replace("-", "").split(".") + inner
        else:
            inner = [("prime" if part in ROOTS else part) for part in inner]
        for name in sorted(files):
            if a.only is not None and name not in a.only:
                continue
            if name in a.skip:
                continue
            target = os.path.join(HERE, dest, "src", relative[0], relative[1], *inner, name)
            os.makedirs(os.path.dirname(target), exist_ok=True)
            path = os.path.join(directory, name)
            try:
                with open(path, encoding="utf-8") as file:
                    text = file.read()
            except UnicodeDecodeError:
                with open(path, "rb") as file, open(target, "wb") as out:
                    out.write(file.read())
            else:
                with open(target, "w", encoding="utf-8") as out:
                    out.write(renamed(text, a.package, dest.replace("-", "")))
            count += 1
    print("%s/%s -> %s: %d files" % (a.repo, a.module, dest, count))
    if not count:
        sys.exit("nothing was copied")


if __name__ == "__main__":
    main()
