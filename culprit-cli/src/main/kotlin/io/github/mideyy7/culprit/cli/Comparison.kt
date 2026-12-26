package io.github.mideyy7.culprit.cli

import io.github.mideyy7.culprit.model.ComposableResult
import io.github.mideyy7.culprit.model.ScenarioResult
import kotlinx.serialization.Serializable

/** Everything found by comparing two versions. This is what `--json` writes. */
@Serializable
data class Report(
    val base: String,
    val head: String,
    val scenarios: List<ScenarioComparison>,
) {
    val regressions get() = scenarios.count { it.verdict == Verdict.REGRESSION }
}

@Serializable
enum class Verdict { REGRESSION, IMPROVED, UNCHANGED, NO_BASELINE, REMOVED }

@Serializable
data class ScenarioComparison(
    val scenario: String,
    val verdict: Verdict,
    /** Matched composables, with the most likely cause of a regression first. */
    val composables: List<ComposableComparison> = emptyList(),
    /** Composables that only ran in the head version. Listed, but never counted as regressions. */
    val added: List<ComposableCounts> = emptyList(),
    val removed: List<ComposableCounts> = emptyList(),
    val frames: FrameComparison? = null,
)

@Serializable
enum class Change { WORSE, BETTER, SAME, UNSTEADY }

@Serializable
data class ComposableComparison(
    val name: String,
    val file: String,
    /** Line in the head version. */
    val line: Int,
    val recompositions: CountChange,
    val creations: CountChange,
    /** True for a worse composable that is not simply being re-run by another worse one. */
    val likelyCause: Boolean = false,
) {
    val change: Change
        get() = when {
            recompositions.change == Change.WORSE || creations.change == Change.WORSE -> Change.WORSE
            recompositions.change == Change.UNSTEADY || creations.change == Change.UNSTEADY -> Change.UNSTEADY
            recompositions.change == Change.BETTER || creations.change == Change.BETTER -> Change.BETTER
            else -> Change.SAME
        }
}

@Serializable
data class CountChange(val base: Range, val head: Range, val change: Change) {
    val increase get() = head.max - base.max
}

/** Lowest and highest count over the repeats. They are equal when the repeats agree. */
@Serializable
data class Range(val min: Int, val max: Int) {
    override fun toString() = if (min == max) "$min" else "$min-$max"
}

@Serializable
data class ComposableCounts(
    val name: String,
    val file: String,
    val line: Int,
    val recompositions: Range,
    val creations: Range,
)

fun compare(
    baseLabel: String,
    headLabel: String,
    base: List<ScenarioResult>,
    head: List<ScenarioResult>,
    minIncrease: Int = 1,
): Report {
    val baseByName = base.associateBy { it.scenario }
    val headByName = head.associateBy { it.scenario }
    val scenarios = (headByName.keys + baseByName.keys).sorted().map { name ->
        val before = baseByName[name]
        val after = headByName[name]
        when {
            after == null -> ScenarioComparison(name, Verdict.REMOVED)
            before == null -> ScenarioComparison(name, Verdict.NO_BASELINE)
            else -> compareScenario(before, after, minIncrease)
        }
    }
    return Report(baseLabel, headLabel, scenarios)
}

private fun compareScenario(base: ScenarioResult, head: ScenarioResult, minIncrease: Int): ScenarioComparison {
    val before = normalise(base.composables)
    val after = normalise(head.composables)

    val matched = after.keys.intersect(before.keys).map { key ->
        val old = before.getValue(key)
        val new = after.getValue(key)
        val comparison = ComposableComparison(
            name = new.name,
            file = new.file,
            line = new.line,
            recompositions = change(old.recompositions, new.recompositions, minIncrease),
            creations = change(old.creations, new.creations, minIncrease),
        )
        Triple(comparison, new.selfStarted.max() - old.selfStarted.max(), new.parent)
    }
    val worse = matched.filter { it.first.change == Change.WORSE }.map { it.first.name }.toSet()
    val startsMore = matched.filter { it.first.name in worse && it.second > 0 }.map { it.first.name }.toSet()
    val ranked = matched.map { (comparison, _, parent) ->
        val name = comparison.name
        val cause = name in worse && if (startsMore.isNotEmpty()) name in startsMore else parent !in worse
        comparison.copy(likelyCause = cause)
    }.sortedWith(
        compareByDescending<ComposableComparison> { it.likelyCause }
            .thenBy { it.change.ordinal }
            .thenByDescending { it.recompositions.increase + it.creations.increase }
            .thenBy { it.name },
    )
    return ScenarioComparison(
        scenario = head.scenario,
        verdict = when {
            worse.isNotEmpty() -> Verdict.REGRESSION
            ranked.any { it.change == Change.BETTER } -> Verdict.IMPROVED
            else -> Verdict.UNCHANGED
        },
        composables = ranked,
        added = (after.keys - before.keys).map { after.getValue(it).toCounts() }.sortedBy { it.name },
        removed = (before.keys - after.keys).map { before.getValue(it).toCounts() }.sortedBy { it.name },
    )
}

/** Only a clear gap counts: every head repeat must be above every base repeat, or the reverse. */
internal fun change(base: List<Int>, head: List<Int>, minIncrease: Int = 1): CountChange {
    val before = base.range()
    val after = head.range()
    return CountChange(
        base = before,
        head = after,
        change = when {
            after.min >= before.max + minIncrease -> Change.WORSE
            after.max < before.min -> Change.BETTER
            before.min != before.max || after.min != after.max -> Change.UNSTEADY
            else -> Change.SAME
        },
    )
}

private fun List<Int>.range() = Range(min(), max())

private fun ComposableResult.toCounts() =
    ComposableCounts(name, file, line, recompositions.range(), creations.range())

/**
 * Groups composables by file and name. Lines are ignored because they move between versions.
 *
 * Compose numbers the lambdas it hoists out of a file with a hash that changes on any edit
 * (`ComposableSingletons$ChatKt.<get-lambda$-185345>`), so those are added together per file.
 */
private fun normalise(composables: List<ComposableResult>): Map<Pair<String, String>, ComposableResult> =
    composables
        .map { it.copy(name = stableName(it.name), parent = it.parent?.let(::stableName)) }
        .groupBy { it.file to it.name }
        .mapValues { (_, same) -> same.reduce(::add) }

private val HOISTED = Regex("""<get-lambda\$[^>]*>|lambda\$[-\d]+""")

internal fun stableName(name: String) = name.replace(HOISTED, "<lambda>")

private fun add(a: ComposableResult, b: ComposableResult) = a.copy(
    line = minOf(a.line, b.line),
    recompositions = a.recompositions.zip(b.recompositions, Int::plus),
    creations = a.creations.zip(b.creations, Int::plus),
    selfStarted = a.selfStarted.zip(b.selfStarted, Int::plus),
)
