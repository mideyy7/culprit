# Culprit: catch Compose slowdowns before they're merged

## What it is

Culprit tells an Android developer whether a code change made a Jetpack Compose screen slower, which composable caused it, and which commit introduced it.

It has two parts:

1. **A Kotlin library** for writing short performance scenarios for a screen.
2. **A command-line tool** that runs those scenarios on two versions of an app, compares them, and reports real regressions.

## The problem

A small Compose change can make a screen redraw far more than it needs to. Nothing crashes and ordinary UI tests still pass, so it gets merged. When someone notices the stutter, there may be dozens of commits to search through.

Checking by hand with Layout Inspector works, but it can't run on every change. Frame timings are also noisy, so one slow run doesn't prove anything.

## Existing tools, and what's different here

- **Dejavu** already lets a test assert recomposition counts. Credit it in the README.
- **Macrobenchmark** already measures frame timing.
- **Culprit's focus** is the comparison: two versions of an app, no hand-written expected counts, statistics for noisy timings, and a search for the commit responsible.

Dejavu's source was read first, to avoid repeating what it already does.

## Who it's for

- An Android developer checking their branch before opening a pull request
- A CI job that comments on pull requests

## Features

### Part 1: must have

| # | Feature | Detail |
|---|---|---|
| 1 | Scenario API | Name a scenario, set the content, and perform actions such as click, type and scroll |
| 2 | Recomposition counts | Record how many times each composable recomposes during the scenario, with name, file and line |
| 3 | Two-version comparison | Build the base and changed versions, run the same scenarios on both, and match up the results |
| 4 | Clear report | Show what got worse, by how much, and in which composable, in the terminal and as JSON |
| 5 | Exit codes | 0 for no regression, 1 for a regression, 2 for a tool or build error |

### Part 2: follow-up

| # | Feature | Detail |
|---|---|---|
| 6 | Frame timing | Record frame durations on a real device, and report the median and 95th percentile |
| 7 | Noise handling | Alternate runs of the two versions, and only flag a change that is both statistically clear and large enough to matter |
| 8 | Commit search | Binary search between a good and a bad commit, skipping commits that don't build |
| 9 | Pull request comment | A GitHub Action that posts the report using recomposition counts only |
| 10 | HTML report | Side-by-side charts for each scenario |

### Not in scope

- Apps that use Views instead of Compose
- iOS, desktop or web
- Automatic fixes
- Production monitoring
- An Android Studio plugin

## How a developer uses it

Write a scenario (example API, to be refined in milestone 1):

```kotlin
@get:Rule
val culprit = CulpritRule()

@Test
fun sendingAMessage() = culprit.scenario("chat_send") {
    setContent { ChatScreen(fakeState) }
    measure {
        onNodeWithTag("input").performTextInput("hello")
        onNodeWithTag("send").performClick()
    }
}
```

Compare a branch with main:

```
culprit compare --base main --head my-branch
```

Example output (made-up numbers, showing the format only):

```
chat_send            REGRESSION
  MessageRow         4 -> 52 recompositions   ChatScreen.kt:88
  ChatInput          6 -> 6                   unchanged

1 regression in 5 scenarios
```

Find the commit that caused it:

```
culprit bisect --good v1.2 --bad main --scenario chat_send
```

## How it works

```
git refs (base, head)
   -> one git worktree per version
   -> build app + scenario tests with Gradle
   -> install and run on the device over adb
   -> pull one JSON result file per run
   -> match scenarios and composables
   -> compare
   -> terminal, JSON, later HTML and PR comment
```

### Modules

| Module | Type | Contents |
|---|---|---|
| `culprit-runtime` | Android library | Scenario API, recorders, JSON output |
| `culprit-model` | Plain Kotlin | Result format shared by the library and the tool |
| `culprit-cli` | Kotlin JVM app | Git, Gradle, adb, comparison, reports, commit search |
| `sample` | Android app | Small app with known good and bad versions |
| `evaluation` | Scripts and data | Injected slowdowns, harmless changes, results |

### Main design decisions

**Counting recompositions.** Start with the Compose runtime's composition tracing hook (`CompositionTracer`). It is an internal API, so check how it behaves in the Compose version used, and keep it behind a `RecompositionRecorder` interface so it can be replaced.

**Keep counts and timings in separate runs.** Recording every recomposition slows the app down, which would spoil the frame timings.

**Matching composables.** Match by name and file, not line number, because lines move between versions. Report added and removed composables separately.

**Same scenarios on both versions.** Use the head version's scenario files for both builds. If they don't compile against the base, report "no baseline" and carry on.

**Frame timings.** Use a non-debuggable build on a real device. Alternate base and head runs so that heat and battery affect both equally. Never report emulator frame timings as results.

**Deciding what counts as a regression.** For counts, check first that repeated runs agree, then compare directly. For timings, use a bootstrap confidence interval on the difference in medians, plus a minimum change worth reporting. Set both limits on practice data, never on the final evaluation set.

## Milestones

Start a milestone only when the one before it passes.

### Part 1

| # | Build | Done when |
|---|---|---|
| 0 | Read Dejavu, set up the modules, try the tracing hook | The recomposition count for a one-button screen is printed and correct |
| 1 | Scenario API and recorder | Counts match hand-worked answers for 5 small test screens, and agree over 10 runs |
| 2 | **Feasibility check** | A slowdown added to one DevCore screen shows up in the counts |
| 3 | JSON output and `compare` on two result files | The report names the right composable |
| 4 | `compare --base --head` with worktrees and Gradle | One command compares two commits from a clean checkout |
| 5 | Unit tests, README and a short demo recording | Someone else can follow the README and get a result |

**If milestone 2 fails, stop.** Counts would not be a sound basis for the rest.

### Part 2

| # | Build | Done when |
|---|---|---|
| 6 | Frame timing on the Galaxy Tab A7 | Comparing a version with itself 20 times gives few or no false alarms, with the rate recorded |
| 7 | Commit search | It finds a planted commit among at least 16 |
| 8 | Full evaluation | Every figure in the README comes from a committed results file |
| 9 | GitHub Action | A test pull request gets the correct comment |

## Evaluation

Use DevCore, MeetSpot and one open-source Compose app, such as Now in Android.

**1. Injected slowdowns (about 20).** For example:
- State read too high in the tree
- Missing `remember` around expensive work
- Missing keys in a lazy list
- Scroll position read directly instead of through `derivedStateOf`
- A new object created on every recomposition and passed down
- Slow work done during composition

Some older examples no longer cause extra recompositions, because newer Compose compilers skip more by default. Confirm that each slowdown is real before counting it.

**2. Harmless changes (about 20).** Renames, moved functions, extracted composables and text changes. These measure false alarms.

**3. Report**

Measure slowdowns caught (by counts alone, and by counts and timing), false alarms on harmless changes, whether the correct composable and commit were found, and the time to compare two versions. The results are in the [README](../README.md#results).

Include the failures and explain them. Slow work during composition may not change the counts at all, and that is a good example of why timing matters too.

## Testing the tool itself

- Unit tests for matching, comparison and report output, with no device needed
- Instrumented tests on small screens with known counts
- Statistics tests using made-up data where the right answer is known
- An end-to-end test on the sample app

## Tech stack

Kotlin, Jetpack Compose, AndroidX Test, kotlinx.serialization, Gradle, adb, git, GitHub Actions. Clikt for the command line. Python is fine for evaluation charts.
