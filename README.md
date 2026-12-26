# Culprit

Catch Jetpack Compose slowdowns before they're merged.

Culprit runs the same short scenarios on two versions of an Android app and tells you whether a change made a screen do more work, which composable is responsible, and which commit introduced it. You never write down expected counts: the other version is the expectation.

![Terminal recording: culprit compares two versions of Jetchat, names the composable that got worse, then finds the commit](docs/demo.svg)

## How it works

1. You describe what a user does on a screen in an ordinary unit test.
2. `culprit compare` builds both commits in separate worktrees, runs the same scenarios on each, and counts how often every composable in your app recomposed or was created.
3. It reports what got worse, with the file and line, and marks the most likely cause: the composable that started recomposing by itself or because of its own inputs, rather than because its parent did.

Counts run on your computer through Robolectric, so no device is needed and the result does not depend on how busy the machine is.

## Write a scenario

Put this in `src/test`. The app needs Robolectric and Compose UI tests set up. The command adds the Culprit library itself when it builds, so for the scenarios to compile in your editor as well, publish it with `./gradlew :culprit-cli:installDist` and add `build/repo` as a Maven repository.

```kotlin
@RunWith(AndroidJUnit4::class)
class ChatScenarios {
    @get:Rule val culprit = CulpritRule()

    @Test
    fun sendingAMessage() = culprit.scenario("chat_send") {
        val state = ChatState()            // create state in here, so every repeat starts afresh
        setContent { ChatScreen(state) }   // the first composition is not counted
        measure {
            onNodeWithTag("input").performTextInput("hello")
            onNodeWithTag("send").performClick()
        }
    }
}
```

## Compare two versions

```bash
./gradlew :culprit-cli:installDist
```

```bash
culprit-cli/build/install/culprit/bin/culprit compare --project ~/code/my-app --base main --head HEAD
```

| Exit code | Meaning |
|---|---|
| 0 | Nothing got worse |
| 1 | Something got worse |
| 2 | Culprit could not compare the versions, for example because one does not build |

Useful options: `--scenario`, `--module :app`, `--variant freeDebug`, `--min-increase 3`, `--json`, `--html`, `--markdown`. Results are saved per commit, so comparing against the same base again only builds the head. `--fresh` ignores them.

A scenario that does not compile on the base version is reported as having no baseline, not as a regression.

## Find the commit

```bash
culprit-cli/build/install/culprit/bin/culprit bisect --good v1.2 --bad main --scenario chat_send
```

This is a binary search. Commits that do not build are skipped, and if that leaves several candidates it lists them all.

## Comment on pull requests

```yaml
on: pull_request
permissions:
  contents: read
  pull-requests: write
jobs:
  culprit:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with: { fetch-depth: 0 }
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 21 }
      - uses: mideyy7/culprit@main
        with: { module: ":app" }
```

It uses counts only, because frame times from a CI machine mean nothing. It updates one comment instead of adding more, and also writes the report to the job summary.

## Frame times

`culprit compare --timing` measures frame durations on a connected phone or tablet, using scenarios in `src/androidTest`. It makes a build that is not debuggable, alternates the two versions so heat and battery affect both equally, and compares medians with a bootstrap confidence interval. It refuses results from emulators and debuggable builds.

**This part has not been run on a real device yet**, so there are no timing results below and its limits (0.5 ms and 5% of the median) have not been tuned.

<!-- results:start -->
## Results

20 slowdowns and 20 harmless changes (renames, extracted composables, moved files, new wording) were made to three real apps: [DevCore](https://github.com/mideyy7/GDG-Hackathon), [MeetSpot](https://github.com/mideyy7/MeetSpot) and Google's [Jetchat](https://github.com/android/compose-samples/tree/main/Jetchat). They were written and committed before Culprit first ran on them. A separate check that does not use Culprit confirmed that 18 of the 20 really run their code more often. The others are left out of the slowdown figures and listed below.

| Measure | Result |
|---|---|
| Slowdowns caught, by counts alone | 14 of 18 |
| Slowdowns caught, by counts and timing | not measured, needs a real device |
| False alarms on harmless changes | 0 of 20 |
| Flagged, though the check found no extra work | 1 of 2 |
| False alarms comparing a version with itself | 0 of 20 |
| Expected composable named as a likely cause | 13 of 14 caught |
| Correct commit found among 16 | 6 of 6 |
| Median time to compare, base already saved | 13 s |
| Median time to compare, both versions run | 51 s |

Times are from an 8 GB M1 MacBook that was short of memory. Running both versions took between 29 and 127 seconds. 1 of the commit searches was run again after the computer ran out of disk space.

| Kind of slowdown | Caught |
|---|---|
| New object every time | 5 of 5 |
| Missing list keys | 1 of 1 |
| State read too high | 5 of 5 |
| Scroll position read directly | 2 of 2 |
| Slow work in composition | 0 of 3 |
| Missing remember | 0 of 1 |
| Content thrown away | 1 of 1 |

**Missed:**

- Count words in every event while composing the summary (slow work in composition, `s07`). The slow code runs as often as `SummaryCards` always did. Only its duration changed
- Sort the task examples again on every keystroke (missing remember, `s08`). The examples are sorted again on every keystroke, but `NewTaskScreen` already recomposed on every keystroke
- Score every place while composing the results (slow work in composition, `s13`). `ResultsPanel` runs as often as before. Only its duration changed
- Do slow work each time a message is formatted (slow work in composition, `s19`). Each message is formatted as often as before. Only the duration changed

**Caught, but a different composable was named:**

- Drop the keys from the runs list (missing list keys, `s02`). The counts rose in the list's item lambda in `RunsScreen`, one level above `RunCard`. That is where the missing key is, but it is not what the case expected

**Left out, because the check did not confirm a slowdown:**

- Drop the keys from the repositories list (missing list keys, `s05`). Culprit reported a regression, which is a false alarm. Without keys, Compose reuses a row where it used to create one, so a creation became a recomposition and the total stayed the same
- Tidy the names into a new list before showing the place cards (new object every time, `s11`). Compose skipped `PlaceCard` both before and after, so the new list cost nothing extra. Culprit rightly reported nothing

Raw results: [evaluation/results](evaluation/results). The changes themselves: [evaluation/cases.py](evaluation/cases.py).
<!-- results:end -->

## Limits

- Counts miss work that got slower without happening more often. That is what frame times are for.
- Culprit measures the scenarios you write. It says nothing about screens without one.
- More recompositions are not always a problem. A small rise can be the right price for a feature, which is what `--min-increase` and human judgement are for.
- If repeats of a scenario disagree, Culprit says so and does not call it a regression unless the ranges are fully apart.
- It hooks into Compose's own tracing, which Compose marks as internal. A future Compose release could break it. It was developed against Compose 1.12.

## Related tools

- [Dejavu](https://github.com/mttmcknn/dejavu) lets a test assert recomposition counts, and showed that `CompositionTracer` can identify composables without changing the app. Culprit's recorder starts from that idea. It also separates a new instance from a recomposition, and compares versions instead of asserting numbers.
- [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) measures frame timing and startup of a whole app. Use it when you want absolute numbers.

## Working on Culprit

```bash
./gradlew :culprit-runtime:testDebugUnitTest :culprit-cli:test :sample:testDebugUnitTest
```

```bash
python3 evaluation/end_to_end.py
```

The design and milestones are in [docs/PLAN.md](docs/PLAN.md). To repeat the evaluation, run `evaluation/prepare.py` and then the commands at the top of [evaluation/evaluate.py](evaluation/evaluate.py).
