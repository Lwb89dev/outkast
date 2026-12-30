#!/usr/bin/env python3
"""Keeps third_party/nspam in step with its two upstreams. Nothing in there is edited by hand.

    python3 -I tools/nspam/sync.py            take the newest model and classifier code
    python3 -I tools/nspam/sync.py --check    fail if upstream has something newer
    python3 -I tools/nspam/sync.py --verify   offline: fail if a vendored file was changed

The model and its fixtures come from huggingface.co/barrydeen/nspam, the Kotlin that runs it from
github.com/barrydeen/wisp. After taking an update, NSpamParityTest says whether the two still agree.
"""

import hashlib
import json
import re
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2] / "third_party" / "nspam"
PINS = ROOT / "upstream.json"

WISP = "barrydeen/wisp"
WISP_ML = "app/src/main/kotlin/com/wisp/app/ml"
MODEL = "barrydeen/nspam"
MODEL_FILES = {
    "model.txt": "assets/nspam/model.txt",
    "calibration.npz": "assets/nspam/calibration.npz",
    "parity_fixtures.jsonl": "fixtures/parity_fixtures.jsonl",
}
MAX_BYTES = 64 * 1024 * 1024


def get(url):
    request = urllib.request.Request(url, headers={"User-Agent": "nspam-sync"})
    with urllib.request.urlopen(request, timeout=60) as response:
        data = response.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        sys.exit(f"{url} is larger than expected")
    return data


def newest():
    """What upstream offers now: the commit of the code, and the version and revision of the model."""
    commits = json.loads(get(f"https://api.github.com/repos/{WISP}/commits?path={WISP_ML}&per_page=1"))
    revision = json.loads(get(f"https://huggingface.co/api/models/{MODEL}"))["sha"]
    tree = json.loads(get(f"https://huggingface.co/api/models/{MODEL}/tree/{revision}?recursive=true"))
    # Only releases holding every file the classifier needs: the first ones used another format.
    paths = {entry["path"] for entry in tree}
    versions = [
        path
        for path in paths
        if re.fullmatch(r"v\d+(\.\d+)*", path) and all(f"{path}/{name}" in paths for name in MODEL_FILES)
    ]
    if not versions:
        sys.exit("no usable model release upstream")
    version = max(versions, key=lambda name: [int(part) for part in name[1:].split(".")])
    # A release can be corrected in place, so its content is compared as well as its number.
    oids = {name: next(e["oid"] for e in tree if e["path"] == f"{version}/{name}") for name in MODEL_FILES}
    return {"wisp_commit": commits[0]["sha"], "model_version": version, "model_oids": oids}, revision


def update():
    pins, revision = newest()
    commit, version = pins["wisp_commit"], pins["model_version"]
    listing = json.loads(get(f"https://api.github.com/repos/{WISP}/contents/{WISP_ML}?ref={commit}"))
    raw = f"https://raw.githubusercontent.com/{WISP}/{commit}"
    sources = {"LICENSE": f"{raw}/LICENSE", "assets/licenses/nspam.txt": f"{raw}/LICENSE"}
    for entry in listing:
        name = entry["name"]
        if not re.fullmatch(r"\w+\.kt", name):
            sys.exit(f"unexpected file next to the classifier: {name!r}")
        sources[f"kotlin/com/wisp/app/ml/{name}"] = f"{raw}/{WISP_ML}/{name}"
    for name, target in MODEL_FILES.items():
        sources[target] = f"https://huggingface.co/{MODEL}/resolve/{revision}/{version}/{name}"

    # Everything is fetched before anything is written, so a failure leaves the old copy whole.
    with ThreadPoolExecutor(max_workers=6) as pool:
        contents = dict(zip(sources, pool.map(get, sources.values())))

    old = json.loads(PINS.read_text())["sha256"] if PINS.exists() else {}
    for target, data in contents.items():
        path = ROOT / target
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    for target in old.keys() - contents.keys():
        (ROOT / target).unlink(missing_ok=True)

    pins["model_revision"] = revision
    pins["sha256"] = {name: hashlib.sha256(data).hexdigest() for name, data in sorted(contents.items())}
    PINS.write_text(json.dumps(pins, indent=2) + "\n")
    print(f"nspam {version}, wisp {commit[:12]}. Now run:")
    print("  ./gradlew :app:testDebugUnitTest --tests '*NSpamParityTest'")


def verify():
    pinned = json.loads(PINS.read_text())["sha256"]
    present = {
        str(path.relative_to(ROOT))
        for path in ROOT.rglob("*")
        if path.is_file() and path.name not in ("upstream.json", "README.md")
    }
    wrong = sorted(present ^ pinned.keys())
    wrong += [
        name
        for name in sorted(present & pinned.keys())
        if hashlib.sha256((ROOT / name).read_bytes()).hexdigest() != pinned[name]
    ]
    if wrong:
        sys.exit("not as upstream published it: " + ", ".join(wrong))
    print("vendored files match upstream.json")


def check():
    pins = json.loads(PINS.read_text())
    latest, _ = newest()
    changed = [key for key, value in latest.items() if pins[key] != value]
    if changed:
        sys.exit(f"upstream moved ({', '.join(changed)}): run python3 -I tools/nspam/sync.py")
    print(f"up to date with nspam {pins['model_version']}")


if __name__ == "__main__":
    actions = {(): update, ("--check",): check, ("--verify",): verify}
    action = actions.get(tuple(sys.argv[1:]))
    if action is None:
        sys.exit(__doc__)
    action()
