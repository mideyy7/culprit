package io.github.mideyy7.culprit.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BisectTest {
    private val commits = List(16) { "c$it" }

    private fun search(firstBad: Int, broken: Set<Int> = emptySet()) = findFirstBad(commits) { commit ->
        val index = commits.indexOf(commit)
        if (index in broken) Trial.SKIP else if (index >= firstBad) Trial.BAD else Trial.GOOD
    }

    @Test
    fun findsEveryPossibleCommitInAtMostFourTests() {
        commits.indices.forEach { firstBad ->
            val found = search(firstBad)
            assertEquals(listOf("c$firstBad"), found.candidates)
            assertTrue("${found.tested} tests for $firstBad", found.tested <= 4)
        }
    }

    @Test
    fun skipsCommitsThatDoNotBuild() {
        assertEquals(listOf("c11"), search(11, broken = setOf(6, 7, 8)).candidates)
    }

    @Test
    fun namesEveryCandidateWhenTheAnswerIsHiddenBySkippedCommits() {
        assertEquals(listOf("c8", "c9", "c10"), search(9, broken = setOf(8, 9)).candidates)
    }

    @Test
    fun aSingleCommitNeedsNoTests() {
        assertEquals(0, findFirstBad(listOf("only")) { error("not needed") }.tested)
    }
}
