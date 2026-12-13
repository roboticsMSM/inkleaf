#!/usr/bin/env python3
"""Fetches Maven libraries and what they depend on, for build.sh (there is no Gradle here).

usage: python -I tools/fetch.py OUT_DIR group:artifact[:version] ...
Highest version wins, as in Gradle. Every file is checked against the repository's SHA-1.
"""
import hashlib
import os
import re
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

REPOS = ["https://dl.google.com/android/maven2/", "https://repo1.maven.org/maven2/",
         "https://developer.huawei.com/repo/"]


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "maven-fetch"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def first(path):
    for repo in REPOS:
        try:
            return repo, get(repo + path)
        except urllib.error.HTTPError:
            pass
    return None, None


def number(v):
    return [(0, int(p)) if p.isdigit() else (-1, p) for p in re.split(r"[.\-]", v)]


def latest(group, name):
    _, data = first(f"{group.replace('.', '/')}/{name}/maven-metadata.xml")
    versions = [v.text for v in ET.fromstring(data).iter("version")]
    stable = [v for v in versions if not re.search("alpha|beta|rc|SNAPSHOT", v, re.I)]
    return max(stable or versions, key=number)


def pom(group, name, version):
    repo, data = first(f"{group.replace('.', '/')}/{name}/{version}/{name}-{version}.pom")
    if data is None:
        raise SystemExit(f"not found: {group}:{name}:{version}")
    root = ET.fromstring(re.sub(rb'\sxmlns="[^"]+"', b"", data, count=1))
    deps = []
    for d in root.findall("./dependencies/dependency"):
        if (d.findtext("scope") or "compile") not in ("compile", "runtime") or d.findtext("optional") == "true":
            continue
        v = (d.findtext("version") or "").strip("[]() ").split(",")[0]
        g, n = d.findtext("groupId"), d.findtext("artifactId")
        deps.append((g, n, v.replace("${project.version}", version)))
    return repo, root.findtext("packaging") or "jar", deps


def main():
    out, wanted = sys.argv[1], sys.argv[2:]
    chosen, seen = {}, {}
    queue = [tuple((w.split(":") + [""])[:3]) for w in wanted]
    while queue:
        g, n, v = queue.pop()
        v = v or latest(g, n)
        if (g, n) in chosen and number(chosen[(g, n)]) >= number(v):
            continue
        chosen[(g, n)] = v
        seen[(g, n)] = pom(g, n, v)
        queue.extend(seen[(g, n)][2])
    os.makedirs(out, exist_ok=True)
    total = 0
    for (g, n), v in sorted(chosen.items()):
        repo, packaging, _ = seen[(g, n)]
        if packaging == "pom":
            continue
        ext = "aar" if packaging == "aar" else "jar"
        path = f"{g.replace('.', '/')}/{n}/{v}/{n}-{v}.{ext}"
        data = get(repo + path)
        want = get(repo + path + ".sha1").decode().split()[0].lower()
        if hashlib.sha1(data).hexdigest() != want:
            raise SystemExit("checksum differs: " + path)
        with open(os.path.join(out, f"{g}__{n}-{v}.{ext}"), "wb") as f:
            f.write(data)
        total += len(data)
        print(f"{len(data) // 1024:7d} KB  {g}:{n}:{v}  ({repo.split('/')[2]})")
    print(f"total {total / 1048576:.1f} MB")


main()
