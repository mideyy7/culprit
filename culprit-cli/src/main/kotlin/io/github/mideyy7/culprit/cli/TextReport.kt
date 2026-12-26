package io.github.mideyy7.culprit.cli

import java.util.Locale

fun Report.toText(showUnchanged: Boolean = false): String = buildString {
    scenarios.forEach { scenario ->
        appendLine("${scenario.scenario.padEnd(NAME_WIDTH)} ${scenario.verdict.label}")
        val shown = scenario.composables.filter { showUnchanged || it.change != Change.SAME }
        val width = maxOf(NAME_WIDTH - 2, (shown.map { it.name } + scenario.added.map { it.name }).maxOfOrNull { displayName(it).length } ?: 0)
        shown.forEach { composable ->
            append("  ${displayName(composable.name).padEnd(width)} ${composable.describe()}   ${composable.file}:${composable.line}")
            appendLine(if (composable.likelyCause) "   <- likely cause" else "")
        }
        scenario.added.filter { it.recompositions.max > 0 }.forEach {
            appendLine("  ${displayName(it.name).padEnd(width)} new, ${it.recompositions} recompositions   ${it.file}:${it.line}")
        }
        scenario.frames?.let { appendLine("  ${it.describe()}") }
    }
    appendLine()
    append(summary())
}

fun Report.summary(): String {
    val compared = scenarios.count { it.verdict != Verdict.NO_BASELINE && it.verdict != Verdict.REMOVED }
    val noBaseline = scenarios.count { it.verdict == Verdict.NO_BASELINE }
    return buildString {
        append(plural(regressions, "regression")).append(" in ").append(plural(compared, "scenario"))
        if (noBaseline > 0) append(", ").append(noBaseline).append(" with no baseline")
    }
}

val Verdict.label get() = when (this) {
    Verdict.REGRESSION -> "REGRESSION"
    Verdict.IMPROVED -> "improved"
    Verdict.UNCHANGED -> "unchanged"
    Verdict.NO_BASELINE -> "no baseline"
    Verdict.REMOVED -> "not in head"
}

fun ComposableComparison.describe(): String {
    val parts = buildList {
        if (recompositions.change != Change.SAME) add("${recompositions.arrow()} recompositions")
        if (creations.change != Change.SAME) add("${creations.arrow()} created")
    }
    val text = if (parts.isEmpty()) "${recompositions.head} recompositions, unchanged" else parts.joinToString(", ")
    return if (change == Change.UNSTEADY) "$text (repeats disagree)" else text
}

fun CountChange.arrow() = "$base -> $head"

fun FrameComparison.describe(): String = String.format(
    Locale.ROOT,
    "frames: median %.1f -> %.1f ms, 95th percentile %.1f -> %.1f ms, difference %.2f to %.2f ms (95%% interval, %d runs each)",
    baseMedian, headMedian, baseP95, headP95, intervalLow, intervalHigh, runs,
)

/**
 * `com.example.chat.ChatScreen.<anonymous>.<anonymous>` becomes `ChatScreen (lambda)`.
 */
fun displayName(name: String): String {
    val lambda = name.contains(".<anonymous>") || name.contains("<lambda>")
    val function = name.substringBefore(".<").substringAfterLast('.')
    val hoisted = function.removePrefix("ComposableSingletons$")
    return if (lambda) "$hoisted (lambda)" else hoisted
}

fun plural(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"

private const val NAME_WIDTH = 28
