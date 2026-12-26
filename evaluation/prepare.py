#!/usr/bin/env python3
"""Creates a standalone, buildable git repository for each evaluation app in evaluation/work/.

The apps are pinned to a commit. Their build files are replaced by the ones in overlay/, because
Culprit needs a recent Compose, and the scenarios are added. The apps' own tests are dropped, apart
from the fakes the scenarios use. No app source file is changed.
"""
import json
import pathlib
import shutil
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
WORK = HERE / "work"
APPS = json.loads((HERE / "apps.json").read_text())


def git(*args, cwd):
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True).stdout.strip()


def prepare(name):
    app = APPS[name]
    source, target = WORK / f"{name}-source", WORK / name
    if not source.exists():
        source.mkdir(parents=True)
        git("init", "-q", cwd=source)
        git("remote", "add", "origin", app["url"], cwd=source)
        git("sparse-checkout", "set", app["folder"], cwd=source)
        git("fetch", "-q", "--depth", "1", "--filter=blob:none", "origin", app["commit"], cwd=source)
        git("checkout", "-q", "FETCH_HEAD", cwd=source)
    if target.exists():
        shutil.rmtree(target)
    shutil.copytree(source / app["folder"], target, ignore=shutil.ignore_patterns(".git"))
    for path in app["remove"]:
        shutil.rmtree(target / path)
    for path in app["keep"]:
        (target / path).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source / app["folder"] / path, target / path)
    root = HERE.parent
    for path in ("gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"):
        shutil.copy2(root / path, target / path)
    shutil.copytree(HERE / "overlay" / name, target, dirs_exist_ok=True)
    git("init", "-q", "-b", "main", cwd=target)
    git("add", "-A", cwd=target)
    git("commit", "-q", "-m", f"{name} at {app['commit'][:10]}, with a current toolchain and scenarios", cwd=target)
    print(f"{name}: {target} at {git('rev-parse', '--short', 'HEAD', cwd=target)}")


if __name__ == "__main__":
    for name in sys.argv[1:] or APPS:
        prepare(name)
