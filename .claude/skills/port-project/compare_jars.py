#!/usr/bin/env python3
"""Compare the JARs of an original build (Maven, Gradle) with those of its JeKa port.

Usage: compare_jars.py [--json report.json] <original.jar> <jeka.jar> [<original2.jar> <jeka2.jar> ...]

One pair per module. Lists every difference; exits with 0 when there is none, 1 otherwise. Needs only Python 3 and the
'javap' of a JDK at least as recent as the classes. Compared:
 - the entries (directories, META-INF/maven/** and the manifest apart);
 - the classes: class file version, then 'javap -v -p' without the constant pool numbering. A class that differs only
   by its debug information is reported as such: it is still a difference;
 - the other files, byte for byte; a nested JAR is compared the same way;
 - the main attributes of the manifest, except those naming the tool and its environment.
"""
import argparse
import io
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

MANIFEST = "META-INF/MANIFEST.MF"
IGNORED_ATTRIBUTES = {"manifest-version", "created-by", "built-by", "build-jdk", "build-jdk-spec", "build-time",
                      "archiver-version"}
DEBUG = re.compile(r"^\s+(LineNumberTable|LocalVariableTable|LocalVariableTypeTable):|^SourceFile: ")


def entries(data):
    """The files of a JAR, by name. Duplicated names are an error: tools disagree on which one wins."""
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        names = [i.filename for i in z.infolist() if not i.is_dir()]
        assert len(names) == len(set(names)), f"duplicated entries: {sorted(n for n in names if names.count(n) > 1)}"
        return {n: z.read(n) for n in names}


def manifest(data):
    lines = data.decode("utf-8").replace("\r\n", "\n").replace("\n ", "").split("\n\n")[0].split("\n")
    pairs = (line.split(":", 1) for line in lines if ":" in line)
    return {k.strip(): v.strip() for k, v in pairs if k.strip().lower() not in IGNORED_ATTRIBUTES}


def javap(data):
    """The disassembled class without what depends on the numbering of its constant pool: (all lines, no debug tables)."""
    with tempfile.TemporaryDirectory() as d:
        f = Path(d) / "C.class"
        f.write_bytes(data)
        p = subprocess.run(["javap", "-v", "-p", str(f)], capture_output=True, text=True)
    if p.returncode:
        raise RuntimeError(f"javap failed: {p.stderr.strip()}")
    full, pool = [], False
    for line in p.stdout.split("\n"):
        if re.match(r"^(Classfile |  Last modified |  SHA-256 |  Compiled from )", line):
            continue
        if line == "Constant pool:":
            pool = True
            continue
        if pool and re.match(r"^\s+#\d+ = ", line):
            continue
        pool = False
        if line.startswith("  interfaces: "):  # counts, implied by the members and attributes listed below
            continue
        code, sep, comment = line.partition(" // ")
        if sep or re.match(r"^\s+\d+: #\d+\(", code):  # the resolved value follows: drop the numbers
            code = re.sub(r"#\d+", "#", code)
        else:  # keep any '#1' of a string value
            code = re.sub(r"^(\s*(?:\d+: )?)#\d+", r"\1#", code)
        comment = re.sub(r"^(InvokeDynamic|Dynamic) #\d+", r"\1 #", comment)
        full.append(re.sub(r"\s+", " ", code) + sep + comment)
        full[-1] = (line[:len(line) - len(line.lstrip())] + full[-1].lstrip())
    code, skip = [], None
    for line in full:
        indent = len(line) - len(line.lstrip())
        if skip is not None and indent > skip:
            continue
        skip = indent if DEBUG.match(line) else None
        if skip is None:
            code.append(line)
    return full, code


def compare(a, b, prefix=""):
    """The differences between two JARs, given as bytes: a list of (entry, what differs)."""
    a, b, out = entries(a), entries(b), []
    ma, mb = manifest(a.pop(MANIFEST, b"")), manifest(b.pop(MANIFEST, b""))
    for k in sorted(ma.keys() | mb.keys()):
        if ma.get(k) != mb.get(k):
            out.append((prefix + MANIFEST, f"{k}: {ma.get(k)!r} / {mb.get(k)!r}"))
    for name in sorted(a.keys() | b.keys()):
        if name.startswith("META-INF/maven/"):
            continue
        x, y = a.get(name), b.get(name)
        if x == y:
            continue
        if x is None or y is None:
            what = "only in the JeKa JAR" if x is None else "only in the original JAR"
        elif name.endswith(".class"):
            vx, vy = int.from_bytes(x[6:8], "big"), int.from_bytes(y[6:8], "big")
            if vx != vy:
                what = f"class file version {vx} / {vy}"
            else:
                (fx, cx), (fy, cy) = javap(x), javap(y)
                if fx == fy:
                    continue
                what = "debug information only" if cx == cy else "bytecode"
        elif name.endswith(".jar"):
            out += compare(x, y, f"{prefix}{name}!/")
            continue
        else:
            what = f"content ({len(x)} / {len(y)} bytes)"
        out.append((prefix + name, what))
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--json", help="also write the report to this file")
    parser.add_argument("jars", nargs="+", help="pairs: the original JAR, then the JeKa one")
    args = parser.parse_args()
    if len(args.jars) % 2:
        parser.error("give the JARs by pairs")
    report = []
    for x, y in zip(args.jars[::2], args.jars[1::2]):
        a, b = Path(x).read_bytes(), Path(y).read_bytes()
        differences = compare(a, b)
        report.append(dict(original=x, jeka=y, entries=len(entries(a)), differences=differences))
        print(f"{x} / {y}: {len(entries(a))} entries, {len(differences)} difference(s)")
        for name, what in differences:
            print(f"  {name}: {what}")
    if args.json:
        Path(args.json).write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    sys.exit(1 if any(r["differences"] for r in report) else 0)


if __name__ == "__main__":
    main()
