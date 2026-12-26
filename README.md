# Culprit

Catch Jetpack Compose slowdowns before they're merged.

Culprit compares two versions of an Android app and tells you whether a change made a Compose screen slower, which composable caused it, and which commit introduced it.

It has two parts:

- a Kotlin library for writing short performance scenarios for a screen
- a command-line tool that runs those scenarios on both versions and reports regressions

## Status

Not started: nothing here runs yet. The design and milestones are in [docs/PLAN.md](docs/PLAN.md).

## Related tools

- **Dejavu** lets a test assert recomposition counts.
- **Macrobenchmark** measures frame timing.

Culprit focuses on comparing two versions, without hand-written expected counts.
