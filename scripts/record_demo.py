#!/usr/bin/env python3
"""Records docs/demo.svg: one real comparison and one real commit search on Jetchat.

The output is exactly what the command printed. Long waits are cut to 1.5 seconds, and the real time
is shown after each command. Needs evaluation/prepare.py, the installed command, and the `s16` and
`history` branches that evaluation/evaluate.py makes.
"""
import html
import pathlib
import subprocess
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
CULPRIT = ROOT / "culprit-cli/build/install/culprit/bin/culprit"
APP = ROOT / "evaluation/work/jetchat"
COMMANDS = [
    ["compare", "--base", "main", "--head", "s16", "--scenario", "conversation_typing", "--fresh"],
    ["bisect", "--good", "main", "--bad", "history", "--scenario", "conversation_typing", "--fresh"],
]
LONGEST_WAIT, LINE, WIDTH = 1.5, 19, 980

lines, clock = [], 0.5
for command in COMMANDS:
    lines.append((clock, "$ culprit " + " ".join(command), "command"))
    clock += 1
    started = last = time.time()
    process = subprocess.Popen([str(CULPRIT), *command], cwd=APP, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    for text in process.stdout:
        now = time.time()
        clock += min(now - last, LONGEST_WAIT)
        last = now
        kind = "worse" if "REGRESSION" in text or "likely cause" in text or text.startswith("made ") else ""
        lines.append((clock, text.rstrip(), kind))
    if process.wait() == 2:
        raise SystemExit("culprit failed: " + lines[-1][1])
    lines.append((clock + 0.2, f"({time.time() - started:.0f} seconds, exit code {process.returncode})", "note"))
    lines.append((clock + 0.2, "", ""))
    clock += 2.5

total = clock + 4
height = len(lines) * LINE + 30
rules, rows = [], []
for index, (at, text, kind) in enumerate(lines):
    share = at / total * 100
    rules.append(f"@keyframes l{index}{{0%,{share:.2f}%{{opacity:0}}{share + 0.01:.2f}%,100%{{opacity:1}}}}")
    rows.append(f'<text x="16" y="{28 + index * LINE}" class="{kind}" style="animation:l{index} {total:.1f}s infinite" '
                f'xml:space="preserve">{html.escape(text)}</text>')
(ROOT / "docs/demo.svg").write_text(
    f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {WIDTH} {height}" role="img" '
    'aria-label="Terminal recording of culprit comparing two versions and finding a commit">'
    "<style>text{font:13px ui-monospace,Menlo,Consolas,monospace;fill:#d6dbe4}"
    ".command{fill:#8ec5ff}.worse{fill:#ff9f6b}.note{fill:#8891a0}" + "".join(rules) + "</style>"
    f'<rect width="{WIDTH}" height="{height}" rx="8" fill="#161a21"/>' + "".join(rows) + "</svg>\n")
print(f"docs/demo.svg: {len(lines)} lines, {total:.0f} seconds")
