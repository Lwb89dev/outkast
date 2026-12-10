#!/usr/bin/env python3
"""Checks the app's resolved libraries against the OSV vulnerability database.

    ./gradlew :app:dependencies --configuration altReleaseRuntimeClasspath -q > dependencies.txt
    python3 -I scripts/security/check-dependencies.py dependencies.txt [--sbom sbom.cdx.json]

Fails on a HIGH or CRITICAL advisory (or one with no severity) that is not listed, with its reason,
in dependency-exceptions.txt. Only library names and versions are sent to OSV.
"""

import json
import pathlib
import re
import sys
import urllib.request

OSV = "https://api.osv.dev/v1"
DEPENDENCY = re.compile(
    r"[+\\]--- ([\w.\-]+):([\w.\-]+)(?::(?:\{strictly )?([\w.\-+]+)\}?)?"
    r"(?: -> (?:([\w.\-]+):([\w.\-]+):)?([\w.\-+]+))?"
)


def resolved_libraries(report):
    libraries = set()
    for line in report.splitlines():
        match = DEPENDENCY.search(line)
        if not match:
            continue
        group, artifact, version, new_group, new_artifact, new_version = match.groups()
        if new_group:
            group, artifact = new_group, new_artifact
        version = new_version or version
        if version and group != "project":
            libraries.add((f"{group}:{artifact}", version))
    return sorted(libraries)


def fetch(path, body=None):
    request = urllib.request.Request(
        OSV + path,
        data=None if body is None else json.dumps(body).encode(),
        headers={"Content-Type": "application/json", "User-Agent": "dependency-check"},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def write_sbom(libraries, path):
    components = []
    for name, version in libraries:
        group, artifact = name.split(":")
        components.append(
            {
                "type": "library",
                "group": group,
                "name": artifact,
                "version": version,
                "purl": f"pkg:maven/{group}/{artifact}@{version}",
            }
        )
    sbom = {"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1, "components": components}
    pathlib.Path(path).write_text(json.dumps(sbom, indent=2) + "\n")


def main():
    libraries = resolved_libraries(pathlib.Path(sys.argv[1]).read_text())
    if len(libraries) < 100:
        sys.exit(f"Only {len(libraries)} libraries found: the dependency report is not complete.")
    if "--sbom" in sys.argv:
        write_sbom(libraries, sys.argv[sys.argv.index("--sbom") + 1])

    exceptions_file = pathlib.Path(__file__).with_name("dependency-exceptions.txt")
    excepted = {
        line.split()[0]
        for line in exceptions_file.read_text().splitlines()
        if line.strip() and not line.startswith("#")
    }

    blocking = []
    for start in range(0, len(libraries), 500):
        chunk = libraries[start : start + 500]
        queries = [{"package": {"ecosystem": "Maven", "name": n}, "version": v} for n, v in chunk]
        for (name, version), result in zip(chunk, fetch("/querybatch", {"queries": queries})["results"]):
            for advisory in result.get("vulns", []):
                details = fetch(f"/vulns/{advisory['id']}")
                severity = details.get("database_specific", {}).get("severity", "UNKNOWN")
                blocks = severity not in ("LOW", "MODERATE") and advisory["id"] not in excepted
                state = "BLOCKING" if blocks else "excepted" if advisory["id"] in excepted else "noted"
                print(f"{state:8} {severity:8} {name}:{version} {advisory['id']} {details.get('summary', '')}")
                if blocks:
                    blocking.append(advisory["id"])

    print(f"{len(libraries)} libraries checked, {len(blocking)} blocking advisories.")
    sys.exit(1 if blocking else 0)


if __name__ == "__main__":
    main()
