package io.github.mideyy7.culprit.cli

import io.github.mideyy7.culprit.model.ComposableResult
import io.github.mideyy7.culprit.model.ScenarioResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparisonTest {

    private fun composable(
        name: String,
        recompositions: List<Int>,
        creations: List<Int> = listOf(0, 0, 0),
        selfStarted: List<Int> = listOf(0, 0, 0),
        parent: String? = null,
        line: Int = 10,
        file: String = "Chat.kt",
    ) = ComposableResult("app.$name", file, line, recompositions, creations, selfStarted, parent?.let { "app.$it" })

    private fun result(vararg composables: ComposableResult, scenario: String = "chat") =
        ScenarioResult(scenario = scenario, repeats = 3, composables = composables.toList())

    private fun only(base: ScenarioResult, head: ScenarioResult, minIncrease: Int = 1) =
        compare("base", "head", listOf(base), listOf(head), minIncrease).scenarios.single()

    @Test
    fun aHigherCountIsARegressionEvenWhenTheLineMoved() {
        val found = only(
            result(composable("Row", listOf(4, 4, 4), line = 80)),
            result(composable("Row", listOf(52, 52, 52), line = 88)),
        )
        assertEquals(Verdict.REGRESSION, found.verdict)
        val row = found.composables.single()
        assertEquals(88, row.line)
        assertEquals(48, row.recompositions.increase)
        assertTrue(row.likelyCause)
    }

    @Test
    fun aLowerCountIsAnImprovement() {
        assertEquals(Verdict.IMPROVED, only(result(composable("Row", listOf(9, 9, 9))), result(composable("Row", listOf(3, 3, 3)))).verdict)
    }

    @Test
    fun overlappingRepeatsAreUnsteadyNotWorse() {
        val found = only(result(composable("Row", listOf(3, 5, 4))), result(composable("Row", listOf(5, 7, 6))))
        assertEquals(Verdict.UNCHANGED, found.verdict)
        assertEquals(Change.UNSTEADY, found.composables.single().change)
    }

    @Test
    fun repeatsThatDisagreeStillCountWhenTheGapIsClear() {
        assertEquals(Change.WORSE, change(listOf(3, 5, 4), listOf(6, 9, 7)).change)
    }

    @Test
    fun moreNewInstancesIsARegression() {
        val found = only(
            result(composable("Row", listOf(0, 0, 0), creations = listOf(1, 1, 1))),
            result(composable("Row", listOf(0, 0, 0), creations = listOf(8, 8, 8))),
        )
        assertEquals(Verdict.REGRESSION, found.verdict)
    }

    @Test
    fun addedAndRemovedComposablesAreListedButAreNotRegressions() {
        val found = only(result(composable("OldRow", listOf(4, 4, 4))), result(composable("NewRow", listOf(4, 4, 4))))
        assertEquals(Verdict.UNCHANGED, found.verdict)
        assertEquals(listOf("app.NewRow"), found.added.map { it.name })
        assertEquals(listOf("app.OldRow"), found.removed.map { it.name })
    }

    @Test
    fun sameNameInAnotherFileIsAnotherComposable() {
        val found = only(
            result(composable("Row", listOf(1, 1, 1), file = "A.kt")),
            result(composable("Row", listOf(9, 9, 9), file = "B.kt")),
        )
        assertEquals(Verdict.UNCHANGED, found.verdict)
    }

    @Test
    fun theComposableThatStartsRecomposingItselfIsTheCause() {
        val found = only(
            result(composable("Screen", listOf(0, 0, 0)), composable("Row", listOf(1, 1, 1), parent = "Screen")),
            result(
                composable("Screen", listOf(5, 5, 5), selfStarted = listOf(5, 5, 5)),
                composable("Row", listOf(40, 40, 40), parent = "Screen"),
            ),
        )
        assertEquals("app.Screen", found.composables.first().name)
        assertEquals(listOf("app.Screen"), found.composables.filter { it.likelyCause }.map { it.name })
    }

    @Test
    fun withoutANewStateReadTheOutermostWorseComposableIsTheCause() {
        val found = only(
            result(composable("Row", listOf(0, 0, 0), parent = "Screen"), composable("Badge", listOf(0, 0, 0), parent = "Row")),
            result(composable("Row", listOf(9, 9, 9), parent = "Screen"), composable("Badge", listOf(9, 9, 9), parent = "Row")),
        )
        assertEquals(listOf("app.Row"), found.composables.filter { it.likelyCause }.map { it.name })
    }

    @Test
    fun hoistedLambdasMatchWhenTheirHashChanges() {
        val found = only(
            result(composable("ComposableSingletons\$ChatKt.<get-lambda$-185>.<anonymous>", listOf(2, 2, 2))),
            result(composable("ComposableSingletons\$ChatKt.<get-lambda$991>.<anonymous>", listOf(2, 2, 2))),
        )
        assertEquals(Verdict.UNCHANGED, found.verdict)
        assertTrue(found.added.isEmpty() && found.removed.isEmpty())
    }

    @Test
    fun aSmallIncreaseCanBeAllowed() {
        val base = result(composable("Row", listOf(4, 4, 4)))
        val head = result(composable("Row", listOf(6, 6, 6)))
        assertEquals(Verdict.UNCHANGED, only(base, head, minIncrease = 3).verdict)
        assertEquals(Verdict.REGRESSION, only(base, head, minIncrease = 2).verdict)
    }

    @Test
    fun missingScenariosAreReportedNotCounted() {
        val report = compare("base", "head", listOf(result(scenario = "gone")), listOf(result(scenario = "new")))
        assertEquals(mapOf("gone" to Verdict.REMOVED, "new" to Verdict.NO_BASELINE), report.scenarios.associate { it.scenario to it.verdict })
        assertEquals(0, report.regressions)
    }

    @Test
    fun reportsShowWhatChanged() {
        val report = compare(
            "main", "a<b",
            listOf(result(composable("Row", listOf(4, 4, 4)), composable("Input", listOf(6, 6, 6)))),
            listOf(result(composable("Row", listOf(52, 52, 52)), composable("Input", listOf(6, 6, 6)))),
        )
        val text = report.toText()
        assertTrue(text, text.contains("REGRESSION") && text.contains("4 -> 52 recompositions   Chat.kt:10   <- likely cause"))
        assertFalse(text.contains("Input"))
        assertTrue(report.toText(showUnchanged = true).contains("Input"))
        assertTrue(text.endsWith("1 regression in 1 scenario"))
        assertTrue(report.toMarkdown().contains("| `Row` (likely cause) | 4 -> 52 | 0 | `Chat.kt:10` |"))
        assertTrue(report.toHtml().contains("a&lt;b") && !report.toHtml().contains("a<b"))
    }

    @Test
    fun lambdaNamesAreShortened() {
        assertEquals("ChatScreen (lambda)", displayName("app.ChatScreen.<anonymous>.<anonymous>"))
        assertEquals("ChatScreen", displayName("app.ChatScreen"))
        assertEquals("ChatKt (lambda)", displayName("app.ComposableSingletons\$ChatKt.<lambda>.<anonymous>"))
    }
}
