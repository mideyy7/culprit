package io.github.mideyy7.culprit.cli

/** One self-contained page, with a pair of bars for every composable. */
fun Report.toHtml(): String = buildString {
    append(
        """
        <!DOCTYPE html>
        <html lang="en">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>Culprit report</title>
        <style>$STYLE</style>
        </head>
        <body>
        <h1>${summary().escaped()}</h1>
        <p class="key"><span class="swatch base"></span>${base.escaped()} <span class="swatch head"></span>${head.escaped()}</p>
        """.trimIndent(),
    )
    appendLine()
    scenarios.sortedBy { it.verdict.ordinal }.forEach { append(it.toHtml()) }
    appendLine("</body>\n</html>")
}

private fun ScenarioComparison.toHtml(): String = buildString {
    appendLine("<section class=\"${verdict.name.lowercase()}\">")
    appendLine("<h2>${scenario.escaped()} <span class=\"verdict\">${verdict.label.lowercase()}</span></h2>")
    val (same, changed) = composables.partition { it.change == Change.SAME }
    if (changed.isNotEmpty()) append(table(changed))
    if (same.isNotEmpty()) {
        appendLine("<details><summary>${plural(same.size, "composable")} did not change</summary>")
        append(table(same))
        appendLine("</details>")
    }
    if (added.isNotEmpty()) appendLine("<p>Only in head: ${added.names()}</p>")
    if (removed.isNotEmpty()) appendLine("<p>Only in base: ${removed.names()}</p>")
    frames?.let { appendLine("<p>${it.describe().escaped()}</p>") }
    appendLine("</section>")
}

private fun table(composables: List<ComposableComparison>) = buildString {
    val longest = composables.maxOf { maxOf(it.recompositions.base.max, it.recompositions.head.max) }.coerceAtLeast(1)
    appendLine("<table><thead><tr><th>Composable</th><th>Recompositions</th><th>Created</th></tr></thead><tbody>")
    composables.forEach { row ->
        appendLine("<tr class=\"${row.change.name.lowercase()}\"><td><code>${displayName(row.name).escaped()}</code>")
        if (row.likelyCause) append("<strong>likely cause</strong>")
        appendLine("<small>${row.file.escaped()}:${row.line}</small></td>")
        appendLine("<td>${bar("base", row.recompositions.base, longest)}${bar("head", row.recompositions.head, longest)}</td>")
        val created = if (row.creations.change == Change.SAME) "${row.creations.head}" else row.creations.arrow()
        appendLine("<td>${created.escaped()}</td></tr>")
    }
    appendLine("</tbody></table>")
}

private fun List<ComposableCounts>.names() =
    joinToString { "<code>${displayName(it.name).escaped()}</code> (${it.recompositions})" }

private fun bar(version: String, count: Range, longest: Int) =
    "<div class=\"row\"><div class=\"bar $version\" style=\"width:${count.max * 100 / longest}%\"></div><span>$count</span></div>"

private fun String.escaped() =
    replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private val STYLE = """
:root { color-scheme: light dark; --base: #7a8ca3; --head: #2f6fd0; --worse: #c2410c; --line: #8884; }
@media (prefers-color-scheme: dark) { :root { --base: #8b9bb0; --head: #6ea3f5; --worse: #fb923c; } }
body { font: 15px/1.5 system-ui, sans-serif; max-width: 860px; margin: 2rem auto; padding: 0 1rem; }
h1 { font-size: 1.5rem; } h2 { font-size: 1.1rem; margin: 0 0 .5rem; }
section { border-top: 1px solid var(--line); padding: 1.25rem 0; }
.verdict { font-weight: 400; opacity: .75; } .regression .verdict { color: var(--worse); font-weight: 600; opacity: 1; }
.swatch { display: inline-block; width: .8em; height: .8em; border-radius: 2px; margin: 0 .3em 0 .8em; }
.key .swatch:first-child { margin-left: 0; }
table { width: 100%; border-collapse: collapse; table-layout: fixed; }
th { text-align: left; font-weight: 600; font-size: .85rem; } th:first-child { width: 42%; } th:last-child { width: 14%; }
td { padding: .4rem .5rem .4rem 0; vertical-align: top; overflow-wrap: anywhere; }
td strong { color: var(--worse); font-size: .8rem; margin-left: .5rem; } small { display: block; opacity: .7; }
.row { display: flex; align-items: center; gap: .5rem; } .row span { font-size: .8rem; font-variant-numeric: tabular-nums; }
.bar { height: .7rem; min-width: 2px; border-radius: 2px; } .base { background: var(--base); } .head { background: var(--head); }
.worse .head { background: var(--worse); }
""".trim()
