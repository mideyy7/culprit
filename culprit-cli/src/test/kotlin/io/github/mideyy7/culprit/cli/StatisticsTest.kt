package io.github.mideyy7.culprit.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Uses made-up frame times where the right answer is known. */
class StatisticsTest {

    /** Runs differ from each other as well as frames within a run, as they do on a real device. */
    private fun runs(random: Random, median: Double, count: Int = 10, runNoise: Double = 0.4) = List(count) {
        val centre = median + random.nextGaussian() * runNoise
        List(60) { (centre + random.nextGaussian() * 1.5).coerceAtLeast(1.0) }
    }

    @Test
    fun quantilesMatchKnownValues() {
        assertEquals(2.5, median(doubleArrayOf(4.0, 1.0, 3.0, 2.0)), 1e-9)
        assertEquals(3.85, quantile(doubleArrayOf(1.0, 2.0, 3.0, 4.0), 0.95), 1e-9)
        assertEquals(7.0, quantile(doubleArrayOf(7.0), 0.95), 1e-9)
    }

    @Test
    fun findsASlowdown() {
        val random = Random(7)
        val found = (1..40).count {
            compareFrames(runs(random, 8.0), runs(random, 10.0), TimingLimits(resamples = 500), it.toLong()).change == Change.WORSE
        }
        assertTrue("found $found of 40", found >= 39)
    }

    @Test
    fun rarelyReportsAChangeBetweenIdenticalVersions() {
        val random = Random(11)
        val alarms = (1..200).count {
            compareFrames(runs(random, 8.0), runs(random, 8.0), TimingLimits(resamples = 500), it.toLong()).change != Change.SAME
        }
        assertTrue("$alarms false alarms in 200", alarms <= 10)
    }

    @Test
    fun ignoresAClearButTinyDifference() {
        val base = List(10) { List(200) { 8.0 + it % 5 * 0.01 } }
        val head = List(10) { List(200) { 8.2 + it % 5 * 0.01 } }
        val found = compareFrames(base, head)
        assertTrue(found.intervalLow > 0)
        assertEquals(Change.SAME, found.change)
    }

    @Test
    fun reportsAnImprovement() {
        val random = Random(3)
        assertEquals(Change.BETTER, compareFrames(runs(random, 12.0), runs(random, 8.0)).change)
    }

    @Test
    fun givesTheSameAnswerEveryTime() {
        val base = runs(Random(1), 8.0)
        val head = runs(Random(2), 9.0)
        assertEquals(compareFrames(base, head), compareFrames(base, head))
    }

    @Test
    fun refusesTooFewRuns() {
        assertThrows(IllegalArgumentException::class.java) { compareFrames(runs(Random(1), 8.0, 4), runs(Random(1), 8.0, 4)) }
    }
}
