package io.github.mideyy7.culprit.cli

/** Hidden marker that lets the GitHub Action update its own comment instead of adding another. */
const val COMMENT_MARKER = "<!-- culprit-report -->"

fun Report.toMarkdown(): String = buildString {
    appendLine(COMMENT_MARKER)
    appendLine("### Culprit: ${summary()}")
    appendLine()
    val changed = scenarios.filter { it.verdict == Verdict.REGRESSION || it.verdict == Verdict.IMPROVED }
    changed.forEach { scenario ->
        appendLine("**`${scenario.scenario}`** ${scenario.verdict.label.lowercase()}")
        appendLine()
        val rows = scenario.composables.filter { it.change == Change.WORSE || it.change == Change.BETTER }
        if (rows.isNotEmpty()) {
            appendLine("| Composable | Recompositions | Created | Where |")
            appendLine("|---|---|---|---|")
            rows.forEach { row ->
                val name = "`${displayName(row.name)}`" + if (row.likelyCause) " (likely cause)" else ""
                appendLine("| $name | ${row.recompositions.short()} | ${row.creations.short()} | `${row.file}:${row.line}` |")
            }
            appendLine()
        }
        scenario.frames?.let { appendLine(it.describe()).appendLine() }
    }
    val quiet = scenarios - changed.toSet()
    if (quiet.isNotEmpty()) {
        appendLine("<details><summary>${plural(quiet.size, "other scenario")}</summary>")
        appendLine()
        quiet.forEach { appendLine("- `${it.scenario}`: ${it.verdict.label}") }
        appendLine()
        appendLine("</details>")
    }
}

private fun CountChange.short() = if (change == Change.SAME) "${head}" else arrow()
