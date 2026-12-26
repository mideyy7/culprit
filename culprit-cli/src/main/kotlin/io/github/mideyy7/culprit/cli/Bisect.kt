package io.github.mideyy7.culprit.cli

enum class Trial { GOOD, BAD, SKIP }

/** What a search ended with. More than one candidate means skipped commits hid the exact one. */
class SearchResult(val candidates: List<String>, val tested: Int)

/**
 * Finds the first bad commit in [commits], which run from oldest to newest.
 *
 * The commit before the first one is known to be good and the last one is known to be bad. When a
 * commit cannot be tested, the nearest untested one is tried instead.
 */
fun findFirstBad(commits: List<String>, test: (String) -> Trial): SearchResult {
    require(commits.isNotEmpty()) { "There are no commits to search" }
    var good = -1
    var bad = commits.lastIndex
    var tested = 0
    val skipped = mutableSetOf<Int>()
    while (true) {
        val untested = (good + 1 until bad).filter { it !in skipped }
        if (untested.isEmpty()) return SearchResult(commits.subList(good + 1, bad + 1), tested)
        val middle = (good + bad) / 2
        val next = untested.minBy { kotlin.math.abs(it - middle) }
        tested++
        when (test(commits[next])) {
            Trial.GOOD -> good = next
            Trial.BAD -> bad = next
            Trial.SKIP -> skipped += next
        }
    }
}
