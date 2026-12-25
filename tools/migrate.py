#!/usr/bin/env python3
"""Moves a program's imports from the copies it carried onto the libraries here.

    tools/migrate.py PROGRAM --root fabricator --carried shared,window,ui,... [--apply]

PROGRAM is the program's checkout, `--root` the package its modules live under (`fabricator.ui` is root
`fabricator`), and `--carried` the modules it carried a copy of, which are being deleted: by the last part of
their package. Every `import ROOT.MODULE.….Name` in what remains is looked up among what the libraries declare,
and written as the library that declares it now: a name that stayed where it was (`prime.ui.Button`), or one that
moved between libraries (`fabricator.shared.Guarded` is `prime.concurrent.Guarded`).

A module that was split, part of it a library's now and part still the program's, is `--carried` too: an import
of a name the program still declares in that package is left as it is. One whose parts went to several libraries
says which with `--split shared=concurrent,values,stored`, most likely first: a name of that module is then taken
from the first of them that declares it, without a word, where otherwise it would be listed for a person.

What that module's remaining files used of the part that left, they used without an import, being in its
package. The compiler finds those, and `--unresolved LOG` reads its errors (`Unresolved reference 'Name'`) out of
a build's output and adds the import of each name that one library declares; a name several declare is taken
from the libraries `--split` gives for the module the file is in, by its directory (`--split browser=ui`).
Where a module's libraries are given, a name is taken from those alone: what the compiler could not resolve is
often a member of something it could not resolve either (`it.text`), and some library will have that name too.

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

# What is beside the libraries here and is none of them: a program imports nothing of these.
NOT_LIBRARIES = ("build-logic", "ktlint-rules", "checks", "tools")


def skipped(relative):
    """Whether a file of a program is none of its sources: what a build made, or its copy of the libraries."""
    return any(part in ("build", ".gradle", ".primelibs", ".kotlin") for part in relative.parts)


def declared(under=HERE, source_sets=SOURCE_SETS):
    """The names each package declares at the top of its files, in the source sets under a checkout: name -> the
    packages. The libraries', unless it is a program that is asked about."""
    names = collections.defaultdict(set)

    for sources in sorted(under.glob("**/src/*/kotlin")):
        relative = sources.relative_to(under)
        if sources.parent.name not in source_sets or skipped(relative) or relative.parts[0] in NOT_LIBRARIES:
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


def moved(root, carried, names, own, split, rest):
    """What `ROOT.MODULE.rest` is now, or why that cannot be said: (the new path, None) or (None, why). What the
    program still declares there itself ([own]) is where it was: (None, None)."""
    module, _, path = rest.partition(".")
    parts = path.split(".")

    if parts and f"{root}.{module}" in own.get(parts[0], ()):
        return None, None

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
            # A module said to have been split between libraries: the first of them, as given, that declares it.
            for library in split.get(module, ()):
                if f"prime.{library}" in packages:
                    return f"prime.{library}.{inside}", None
            if len(packages) == 1:
                # Another library declares it, and only that one: taken to be where it went, and said, since a
                # name two libraries each have a different thing under reads the same.
                there = next(iter(packages))
                return f"{there}.{inside}", f"taken from another library: {module}.{part} is {there}.{part}"
            return None, f"{part} is declared by several, and not by {same}: {', '.join(sorted(packages))}"

    return None, f"no library declares {parts[0] if parts else path}"


UNRESOLVED = re.compile(r"^e: file://(\S+?):\d+:\d+ Unresolved reference '([^']+)'")


def imports_added(log, names, apply, split, program):
    """The import of each name a build's output says is unresolved and one library declares, added to the file
    that lacks it; what several declare, or none, is returned to be listed: why -> the places. A name several
    declare is taken from the first that the file's module was split into (`split`: the module, by its directory
    in `program`, -> its libraries), where it says."""
    wanted = collections.defaultdict(set)
    undecided = collections.defaultdict(set)

    for line in log.read_text().splitlines():
        found = UNRESOLVED.match(line)
        if not found:
            continue
        file, name = pathlib.Path(found.group(1)), found.group(2)
        packages = names.get(name, ())
        module = file.resolve().relative_to(program.resolve()).parts[0] if file.is_absolute() else file.parts[0]
        among = [f"prime.{library}" for library in split.get(module, ())]
        said = next((package for package in among if package in packages), None)
        if said or (len(packages) == 1 and not among):
            wanted[file].add(f"{said or next(iter(packages))}.{name}")
        elif packages and among:
            # A name of some other library's is as likely a member the compiler could not reach (`it.text`).
            undecided[f"{name} is declared by none of the module's, only: {', '.join(sorted(packages))}"].add(file.name)
        elif packages:
            undecided[f"{name} is declared by several: {', '.join(sorted(packages))}"].add(file.name)
        else:
            undecided[f"no library declares {name}"].add(file.name)

    for file, paths in sorted(wanted.items()):
        lines = file.read_text().split("\n")
        have = {line.split()[1] for line in lines if line.startswith("import ") and len(line.split()) == 2}
        new = sorted(paths - have)
        if not new:
            continue
        # After the last import there is, or after the package where there is none: the formatter orders them.
        at = max(
            (number for number, line in enumerate(lines) if line.startswith("import ")),
            default=next((number for number, line in enumerate(lines) if line.startswith("package ")), -1),
        )
        blank = [] if any(line.startswith("import ") for line in lines) else [""]
        lines[at + 1:at + 1] = blank + [f"import {path}" for path in new]
        if apply:
            file.write_text("\n".join(lines))

    return len(wanted), {why: sorted(places) for why, places in undecided.items()}


def main():
    asked = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    asked.add_argument("program", type=pathlib.Path)
    asked.add_argument("--root", required=True)
    asked.add_argument("--carried", required=True)
    asked.add_argument("--split", action="append", default=[], metavar="MODULE=LIBRARY,…")
    asked.add_argument("--unresolved", type=pathlib.Path, help="a build's output, to add the imports it lacks")
    asked.add_argument("--apply", action="store_true")
    given = asked.parse_args()

    carried = given.carried.split(",")
    names = declared()

    split = {module: libraries.split(",") for module, _, libraries in (said.partition("=") for said in given.split)}

    if given.unresolved:
        changed, undecided = imports_added(given.unresolved, names, given.apply, split, given.program)
        print(f"{changed} files {'given' if given.apply else 'would be given'} imports")
        for why, places in sorted(undecided.items()):
            print(f"  {why}: {' '.join(places)}")
        return 0

    own = declared(given.program, ("main", "test", "testFixtures"))
    imported = re.compile(
        rf"^(import\s+){re.escape(given.root)}\.((?:{'|'.join(map(re.escape, carried))})\.[\w.*`]+)(.*)$"
    )
    # A carried module named in full in the middle of code, not in an import.
    in_code = re.compile(rf"\b{re.escape(given.root)}\.(?:{'|'.join(map(re.escape, carried))})\.\w")
    undecided = collections.defaultdict(list)
    changed = 0

    for file in sorted(given.program.rglob("*.kt")) + sorted(given.program.rglob("*.kts")):
        relative = file.relative_to(given.program)
        if skipped(relative):
            continue

        lines = file.read_text().split("\n")
        written = []
        for number, line in enumerate(lines, 1):
            found = imported.match(line)
            if found:
                now, why = moved(given.root, carried, names, own, split, found.group(2))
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
