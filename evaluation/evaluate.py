#!/usr/bin/env python3
"""Runs the evaluation and writes evaluation/results/.

    evaluate.py check            every edit still applies, without building anything
    evaluate.py probe  [ids]     confirm each slowdown is real, without using Culprit's recorder
    evaluate.py run    [ids]     run `culprit compare` on every case
    evaluate.py report           summarise what has been run

Needs evaluation/prepare.py and `./gradlew :culprit-cli:installDist` first. Results are kept per
case, so an interrupted run can be continued: cases that already have a result are skipped unless
they are named.
"""
import json
import os
import pathlib
import statistics
import subprocess
import sys
import time

from cases import CASES, HARMLESS, NO_REMEMBER, SLOW_WORK, SLOWDOWNS

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parent
WORK = HERE / "work"
RESULTS = HERE / "results"
CULPRIT = ROOT / "culprit-cli/build/install/culprit/bin/culprit"
INIT_SCRIPT = ROOT / "culprit-cli/src/main/resources/culprit.init.gradle"

# Appends one line to a file each time a slowdown's code runs. It knows nothing about Compose.
PROBE_SOURCE = """package culpritprobe

object Probe {
    fun hit(name: String): Int {
        java.io.File(System.getenv("PROBE_FILE")).appendText(name + "\\n")
        return 0
    }
}
"""


def git(app, *args):
    done = subprocess.run(["git", *args], cwd=WORK / app, capture_output=True, text=True)
    if done.returncode:
        raise RuntimeError(done.stderr)
    return done.stdout.strip()


def replace_once(path, old, new):
    text = path.read_text()
    if text.count(old) != 1:
        raise ValueError(f"{path.name}: expected exactly one {old[:70]!r}, found {text.count(old)}")
    path.write_text(text.replace(old, new))


def apply(case):
    for file, old, new in case.edits:
        replace_once(WORK / case.app / file, old, new)
    for file, text in case.new_files.items():
        (WORK / case.app / file).write_text(text)


def reset(app):
    git(app, "checkout", "-q", "--force", "main")
    git(app, "clean", "-fdq")


def save(kind, case, data):
    folder = RESULTS / kind
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{case.id}.json").write_text(json.dumps(data, indent=2) + "\n")


def load(kind, case):
    path = RESULTS / kind / f"{case.id}.json"
    return json.loads(path.read_text()) if path.exists() else None


def check():
    for case in CASES:
        reset(case.app)
        try:
            if case.probe:
                insert_probe(case, "base")
                reset(case.app)
            apply(case)
            if case.probe:
                insert_probe(case, "head")
        finally:
            reset(case.app)
    print(f"All {len(CASES)} cases apply")


def run(case):
    reset(case.app)
    git(case.app, "checkout", "-q", "-B", case.id)
    apply(case)
    git(case.app, "add", "-A")
    git(case.app, "commit", "-qm", case.what)
    reset(case.app)
    report = WORK / "report.json"
    report.unlink(missing_ok=True)
    started = time.time()
    done = subprocess.run([str(CULPRIT), "compare", "--base", "main", "--head", case.id, "--json", str(report)],
                          cwd=WORK / case.app, capture_output=True, text=True)
    seconds = round(time.time() - started, 1)
    if done.returncode == 2:
        print(f"{case.id}: ERROR\n{done.stderr[-1500:]}")
        return
    scenarios = json.loads(report.read_text())["scenarios"]
    worse = [
        {"scenario": s["scenario"], "composable": c["name"], "likelyCause": c["likelyCause"],
         "recompositions": [c["recompositions"]["base"]["max"], c["recompositions"]["head"]["min"]],
         "creations": [c["creations"]["base"]["max"], c["creations"]["head"]["min"]]}
        for s in scenarios for c in s["composables"] if "WORSE" in (c["recompositions"]["change"], c["creations"]["change"])
    ]
    save("cases", case, {
        "id": case.id, "app": case.app, "what": case.what, "slowdown": case.slowdown or None,
        "expected": {"scenario": case.scenario, "composable": case.composable} if case.slowdown else None,
        "exitCode": done.returncode, "seconds": seconds, "baseWasSaved": "Using the saved results" in done.stderr,
        "worse": worse,
    })
    print(f"{case.id:18} exit {done.returncode}  {seconds:5.1f}s  {case.what}", flush=True)


def insert_probe(case, version):
    file, body = case.probe
    call = f'culpritprobe.Probe.hit("{case.id}")'
    text = (WORK / case.app / file).read_text()
    if body not in text and version == "base" and case.slowdown in (SLOW_WORK, NO_REMEMBER):
        return  # The slowdown adds this function, so the base version never runs it.
    if body.endswith(" = "):
        replace_once(WORK / case.app / file, body, f"{body}{call} + " if "Int = " in body else f"{body}{call}.let {{ _ -> emptyList<String>() }} + ")
    else:
        # SideEffect only runs when the composition that contains it does.
        effect = f"androidx.compose.runtime.SideEffect {{ {call} }}\n"
        opens_block = body.rstrip().endswith("{")
        if opens_block and not body.lstrip().startswith(("Column", "Box", "LazyColumn")):
            new = body + effect
        else:
            new = effect + body
        replace_once(WORK / case.app / file, body, new)


def count_probe(case, version):
    reset(case.app)
    if version == "head":
        apply(case)
    insert_probe(case, version)
    probe = WORK / case.app / "app/src/main/java/culpritprobe/Probe.kt"
    probe.parent.mkdir(parents=True, exist_ok=True)
    probe.write_text(PROBE_SOURCE)
    hits = WORK / "hits.txt"
    hits.write_text("")
    environment = dict(os.environ, PROBE_FILE=str(hits), CULPRIT_REPO=str(ROOT / "build/repo"), CULPRIT_VERSION="0.1.0",
                       CULPRIT_OUTPUT_DIR=str(WORK / "probe-output"))
    done = subprocess.run(["./gradlew", "-I", str(INIT_SCRIPT), ":app:testDebugUnitTest", "--rerun", "-q"],
                          cwd=WORK / case.app, env=environment, capture_output=True, text=True)
    reset(case.app)
    if done.returncode:
        raise RuntimeError((done.stdout + done.stderr)[-1500:])
    return len(hits.read_text().splitlines())


def probe(case):
    base, head = count_probe(case, "base"), count_probe(case, "head")
    save("probes", case, {"id": case.id, "base": base, "head": head, "real": head > base})
    print(f"{case.id:18} {base:4} -> {head:4}  {'real' if head > base else 'NOT REAL'}", flush=True)


def function_name(composable):
    """`app.RunCard.<anonymous>` and `app.RunCard` both belong to RunCard."""
    return composable.split(".<")[0].split(".")[-1]


def report():
    rows, ran = [], [(c, load("cases", c)) for c in SLOWDOWNS + HARMLESS]
    missing = [c.id for c, r in ran if r is None]
    probes = {c.id: load("probes", c) for c in SLOWDOWNS}
    slow = [(c, r) for c, r in ran if r and c.slowdown and (probes[c.id] or {}).get("real")]
    harmless = [(c, r) for c, r in ran if r and not c.slowdown]
    caught = [(c, r) for c, r in slow if any(w["scenario"] == c.scenario for w in r["worse"])]
    named = [c for c, r in caught if any(
        w["likelyCause"] and w["scenario"] == c.scenario and function_name(w["composable"]) == c.composable for w in r["worse"])]
    alarms = [c for c, r in harmless if r["exitCode"] == 1]
    first = [r["seconds"] for _, r in ran if r and not r["baseWasSaved"]]
    later = [r["seconds"] for _, r in ran if r and r["baseWasSaved"]]
    summary = {
        "slowdownsConfirmed": len(slow), "slowdownsCaughtByCounts": len(caught),
        "missed": [c.id for c, _ in slow if c not in [x for x, _ in caught]],
        "correctComposableNamed": len(named), "wrongComposable": [c.id for c, _ in caught if c not in named],
        "harmlessChanges": len(harmless), "falseAlarms": [c.id for c in alarms],
        "notConfirmed": [c.id for c in SLOWDOWNS if probes[c.id] and not probes[c.id]["real"]],
        "medianSecondsBothVersions": statistics.median(first) if first else None,
        "medianSecondsBaseSaved": statistics.median(later) if later else None,
        "notRun": missing + [f"probe {i}" for i, p in probes.items() if p is None],
    }
    (RESULTS / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    command, names = sys.argv[1], sys.argv[2:]
    if command == "check":
        check()
    elif command == "report":
        report()
    else:
        kind, action = {"run": ("cases", run), "probe": ("probes", probe)}[command]
        pool = [c for c in (SLOWDOWNS + HARMLESS if not names else CASES) if command == "run" or c.slowdown]
        for case in pool:
            if case.id in names or (not names and load(kind, case) is None):
                try:
                    action(case)
                except (RuntimeError, ValueError) as error:
                    print(f"{case.id}: {error}", flush=True)
