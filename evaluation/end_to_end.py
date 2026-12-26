#!/usr/bin/env python3
"""Runs the installed culprit command on real commits of the sample app and checks what it says.

Needs `./gradlew :culprit-cli:installDist` first. Works in a throwaway clone, so this repository is
not touched. Pass test names to run only those.
"""
import os
import pathlib
import subprocess
import sys
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
CULPRIT = ROOT / "culprit-cli/build/install/culprit/bin/culprit"
SCREEN = "sample/src/main/kotlin/io/github/mideyy7/culprit/sample/ChatScreen.kt"
SCENARIOS = "sample/src/test/kotlin/io/github/mideyy7/culprit/sample/ChatScenarios.kt"

# Every row now depends on the draft, so typing re-runs all of them.
SLOW = [
    ("MessageRow(message)\n", "MessageRow(message, state.draft)\n"),
    ("fun MessageRow(message: Message) {\n    Text(message.text,",
     "fun MessageRow(message: Message, draft: String) {\n    Text(if (draft == message.text) \"Sent\" else message.text,"),
]


class Clone:
    def __init__(self, folder):
        self.path = pathlib.Path(folder) / "culprit"
        subprocess.run(["git", "clone", "-q", "--no-hardlinks", str(ROOT), str(self.path)], check=True)
        self.git("checkout", "-q", "-B", "main")
        settings = ROOT / "local.properties"
        if settings.exists():
            (self.path / "local.properties").write_text(settings.read_text())

    def git(self, *args):
        return subprocess.run(["git", *args], cwd=self.path, check=True, capture_output=True, text=True).stdout.strip()

    def edit(self, path, *changes):
        text = (self.path / path).read_text()
        for old, new in changes:
            assert text.count(old) == 1, f"expected exactly one {old!r} in {path}"
            text = text.replace(old, new)
        (self.path / path).write_text(text)

    def commit(self, message):
        self.git("commit", "-qam", message)

    def branch(self, name, path, *changes):
        self.git("checkout", "-q", "-B", name, "main")
        self.edit(path, *changes)
        self.commit(name)

    def culprit(self, *args):
        environment = dict(os.environ, CULPRIT_HOME=str(self.path.parent / "home"))
        done = subprocess.run([str(CULPRIT), *args], cwd=self.path, env=environment, capture_output=True, text=True)
        return done.returncode, done.stdout, done.stderr


def expect(condition, what, result):
    if not condition:
        raise AssertionError(f"{what}\nexit code {result[0]}\n{result[1]}\n{result[2]}")


def slowdown(clone):
    clone.branch("slow", SCREEN, *SLOW)
    result = clone.culprit("compare", "--base", "main", "--head", "slow")
    expect(result[0] == 1, "a slowdown should exit with 1", result)
    expect("MessageRow" in result[1] and "<- likely cause" in result[1], "it should name MessageRow", result)


def harmless(clone):
    clone.branch("harmless", SCREEN, ('"Friday plans"', '"Friday evening"'))
    result = clone.culprit("compare", "--base", "main", "--head", "harmless")
    expect(result[0] == 0, "a text change should exit with 0", result)


def broken_build(clone):
    clone.branch("broken", SCREEN, ("ChatInput(state)\n    }", "ChatInput(nothing)\n    }"))
    result = clone.culprit("compare", "--base", "main", "--head", "broken")
    expect(result[0] == 2, "a head that does not build should exit with 2", result)
    expect("Unresolved reference" in result[2], "it should show the compiler's message", result)


def no_baseline(clone):
    clone.branch("new-api", SCREEN, ("fun send() {", "fun clear() { draft = \"\" }\n\n    fun send() {"))
    clone.edit(SCENARIOS, ("            onNodeWithTag(\"send\").performClick()\n",
                           "            onNodeWithTag(\"send\").performClick()\n            runOnIdle { state.clear() }\n"))
    clone.commit("Use the new function in a scenario")
    result = clone.culprit("compare", "--base", "main", "--head", "new-api")
    expect(result[0] == 0, "a scenario the base cannot compile is not a regression", result)
    expect("no baseline" in result[1], "it should say there is no baseline", result)


def commit_search(clone):
    """Sixteen commits with the slowdown planted at number 11, and number 8 broken."""
    clone.git("checkout", "-q", "-B", "history", "main")
    for number in range(1, 17):
        note = clone.path / "sample/NOTES.txt"
        note.write_text(f"Change {number}\n")
        clone.git("add", "-A")
        if number == 11:
            clone.edit(SCREEN, *SLOW)
        if number == 8:
            clone.edit(SCREEN, ("ChatInput(state)\n    }", "ChatInput(nothing)\n    }"))
        if number == 9:
            clone.edit(SCREEN, ("ChatInput(nothing)\n    }", "ChatInput(state)\n    }"))
        clone.commit(f"Change {number}")
    result = clone.culprit("bisect", "--good", "main", "--bad", "history", "--scenario", "chat_type")
    expect(result[0] == 0 and "Change 11\n" in result[1], "it should find change 11", result)
    expect("skip" in result[2], "it should have skipped the broken commit", result)


TESTS = [slowdown, harmless, broken_build, no_baseline, commit_search]

if __name__ == "__main__":
    chosen = [test for test in TESTS if not sys.argv[1:] or test.__name__ in sys.argv[1:]]
    failures = 0
    with tempfile.TemporaryDirectory(prefix="culprit-") as folder:
        clone = Clone(folder)
        for test in chosen:
            started = time.time()
            try:
                test(clone)
                outcome = "ok"
            except AssertionError as error:
                failures += 1
                outcome = f"FAILED: {error}"
            print(f"{test.__name__:14} {time.time() - started:4.0f}s  {outcome}", flush=True)
    sys.exit(1 if failures else 0)
