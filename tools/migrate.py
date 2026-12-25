#!/usr/bin/env python3
"""Moves a program's imports from the copies it carried onto the libraries here.

    tools/migrate.py PROGRAM --root fabricator --carried shared,window,ui,... [--apply]

PROGRAM is the program's checkout, `--root` the package its modules live under (`fabricator.ui` is root
`fabricator`), and `--carried` the modules it carried a copy of, which are being deleted: by the last part of
their package. Every `import ROOT.MODULE.….Name` in what remains is looked up among what the libraries declare,
and written as the library that declares it now: a name that stayed where it was (`prime.ui.Button`), or one that
moved between libraries (`fabricator.shared.Guarded` is `prime.concurrent.Guarded`).

Without `--apply` nothing is written. Either way, what a person should look at is listed: a name no library
declares (it was renamed, or not lifted), a name several declare where the module does not say which, and each
name taken from a library other than its module's (right for a module that was split, wrong where two libraries
have different things under one name). The places a library's version differs from the copy are in
docs/migration.md.
"""

import argparse
import collections
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).resolve().parent.parent

# A declaration at the top of a file, up to what it declares: its annotations, its modifiers and its keyword.
DECLARES = re.compile(
    r"^(?:@[\w.]+(?:\([^)]*\))?\s+)*"
    r"(?:(?:public|internal|actual|expect|abstract|open|sealed|data|value|inline|infix|operator|suspend|tailrec"
    r"|const|lateinit|annotation|enum|fun|external|override|final)\s+)*"
    r"(class|object|interface|typealias|fun|val|var)\s+"
)
NAME = re.compile(r"`[^`]+`|\w+")


def declared_by(line):
    """The name a line at the top of a file declares, or None: past its type parameters and its receiver."""
    found = DECLARES.match(line)
    if not found:
        return None

    rest = line[found.end():]
    if found.group(1) not in ("fun", "val", "var"):
        # A type's name is the first word: what follows is its parameters, its constructor, what it is.
        word = NAME.match(rest)
        return word.group(0) if word else None

    name = None
    depth = 0
    at = 0
    # A function's or a property's is the last word outside angle brackets (past its type parameters and its
    # receiver) before its parameters, its type, its value or its body.
    while at < len(rest):
        letter = rest[at]
        if letter == "<":
            depth += 1
        elif letter == ">":
            depth -= 1
        elif depth == 0:
            if letter in "(:={":
                break
            word = NAME.match(rest, at)
            if word:
                name = word.group(0)
                at = word.end()
                continue
        at += 1

    return name


SOURCE_SETS = ("main", "testFixtures")


def declared():
    """The names each package of the libraries declares at the top of its files: name -> the packages."""
    names = collections.defaultdict(set)

    for sources in sorted(HERE.glob("*/src/*/kotlin")):
        if sources.parent.name not in SOURCE_SETS:
            continue
        for file in sorted(sources.rglob("*.kt")):
            package = None
            for line in file.read_text().splitlines():
                if line.startswith("package "):
                    package = line.split()[1]
                elif package and not line.startswith(("private ", "\t", " ", "}", ")", "/", "*", "import ")):
                    name = declared_by(line)
                    if name:
                        names[name].add(package)

    return names


def moved(root, carried, names, rest):
    """What `ROOT.MODULE.rest` is now, or why that cannot be said: (the new path, None) or (None, why)."""
    module, _, path = rest.partition(".")
    parts = path.split(".")

    if parts == ["*"]:
        return f"prime.{module}.*", "everything of a module: check that the library has all that was meant"

    # The name is the first part the libraries declare; what follows it is inside it (a nested class, an entry).
    for at, part in enumerate(parts):
        if part in names:
            packages = names[part]
            same = "prime." + ".".join([module] + parts[:at])
            inside = ".".join(parts[at:])
            if same in packages:
                return f"{same}.{inside}", None
            if len(packages) == 1:
                # Another library declares it, and only that one: taken to be where it went, and said, since a
                # name two libraries each have a different thing under reads the same.
                there = next(iter(packages))
                return f"{there}.{inside}", f"taken from another library: {module}.{part} is {there}.{part}"
            return None, f"{part} is declared by several, and not by {same}: {', '.join(sorted(packages))}"

    return None, f"no library declares {parts[0] if parts else path}"


def main():
    asked = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    asked.add_argument("program", type=pathlib.Path)
    asked.add_argument("--root", required=True)
    asked.add_argument("--carried", required=True)
    asked.add_argument("--apply", action="store_true")
    given = asked.parse_args()

    carried = given.carried.split(",")
    names = declared()
    imported = re.compile(
        rf"^(import\s+){re.escape(given.root)}\.((?:{'|'.join(map(re.escape, carried))})\.[\w.*`]+)(.*)$"
    )
    # A carried module named in full in the middle of code, not in an import.
    in_code = re.compile(rf"\b{re.escape(given.root)}\.(?:{'|'.join(map(re.escape, carried))})\.\w")
    undecided = collections.defaultdict(list)
    changed = 0

    for file in sorted(given.program.rglob("*.kt")) + sorted(given.program.rglob("*.kts")):
        relative = file.relative_to(given.program)
        if any(part in ("build", ".gradle", ".primelibs", ".kotlin") for part in relative.parts):
            continue

        lines = file.read_text().split("\n")
        written = []
        for number, line in enumerate(lines, 1):
            found = imported.match(line)
            if found:
                now, why = moved(given.root, carried, names, found.group(2))
                if why:
                    undecided[why].append(f"{relative}:{number}")
                if now:
                    line = f"{found.group(1)}{now}{found.group(3)}"
            elif in_code.search(line) and not line.lstrip().startswith(("package ", "*", "//", "/*")):
                undecided["a carried module named in full, outside an import"].append(f"{relative}:{number}")
            written.append(line)

        if written != lines:
            changed += 1
            if given.apply:
                file.write_text("\n".join(written))

    print(f"{changed} files {'rewritten' if given.apply else 'would be rewritten'}")
    for why, places in sorted(undecided.items()):
        print(f"\n{why} ({len(places)}):")
        for place in places[:12]:
            print(f"  {place}")
        if len(places) > 12:
            print(f"  … and {len(places) - 12} more")

    return 0


if __name__ == "__main__":
    sys.exit(main())
