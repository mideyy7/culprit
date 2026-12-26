package io.github.mideyy7.culprit.cli

import kotlinx.serialization.Serializable
import java.util.Random
import kotlin.math.floor

/** Frame durations of one scenario on two versions, in milliseconds. */
@Serializable
data class FrameComparison(
    val baseMedian: Double,
    val headMedian: Double,
    val baseP95: Double,
    val headP95: Double,
    /** 95% confidence interval on head median minus base median. */
    val intervalLow: Double,
    val intervalHigh: Double,
    val change: Change,
    val runs: Int,
)

data class TimingLimits(
    /** A change smaller than this many milliseconds is never reported. */
    val minMs: Double = 0.5,
    /** Nor is one smaller than this share of the base median. */
    val minShare: Double = 0.05,
    val confidence: Double = 0.95,
    val resamples: Int = 4000,
)

const val MIN_TIMING_RUNS = 5

/**
 * Compares frame times using a bootstrap on the difference in medians.
 *
 * Frames in one run share the same heat, clock speed and background work, so they are not independent.
 * Whole runs are resampled first and then frames within them, which keeps the interval honest.
 */
fun compareFrames(
    base: List<List<Double>>,
    head: List<List<Double>>,
    limits: TimingLimits = TimingLimits(),
    seed: Long = 1,
): FrameComparison {
    require(base.size >= MIN_TIMING_RUNS && head.size >= MIN_TIMING_RUNS) {
        "Comparing timings needs at least $MIN_TIMING_RUNS runs of each version"
    }
    require((base + head).all { it.isNotEmpty() }) { "A timing run recorded no frames" }

    val random = Random(seed)
    val differences = DoubleArray(limits.resamples) {
        median(resample(head, random)) - median(resample(base, random))
    }
    differences.sort()
    val tail = (1 - limits.confidence) / 2
    val low = quantileOfSorted(differences, tail)
    val high = quantileOfSorted(differences, 1 - tail)

    val basePooled = base.flatten().toDoubleArray()
    val headPooled = head.flatten().toDoubleArray()
    val baseMedian = median(basePooled)
    val headMedian = median(headPooled)
    val worthReporting = maxOf(limits.minMs, limits.minShare * baseMedian)
    return FrameComparison(
        baseMedian = baseMedian,
        headMedian = headMedian,
        baseP95 = quantile(basePooled, 0.95),
        headP95 = quantile(headPooled, 0.95),
        intervalLow = low,
        intervalHigh = high,
        change = when {
            low > 0 && headMedian - baseMedian >= worthReporting -> Change.WORSE
            high < 0 && baseMedian - headMedian >= worthReporting -> Change.BETTER
            else -> Change.SAME
        },
        runs = minOf(base.size, head.size),
    )
}

private fun resample(runs: List<List<Double>>, random: Random): DoubleArray {
    val picked = List(runs.size) { runs[random.nextInt(runs.size)] }
    val result = DoubleArray(picked.sumOf { it.size })
    var next = 0
    picked.forEach { run -> repeat(run.size) { result[next++] = run[random.nextInt(run.size)] } }
    return result
}

fun median(values: DoubleArray) = quantile(values, 0.5)

/** Linear interpolation between the two nearest values, the same as numpy's default. */
fun quantile(values: DoubleArray, q: Double) = quantileOfSorted(values.sortedArray(), q)

private fun quantileOfSorted(sorted: DoubleArray, q: Double): Double {
    require(sorted.isNotEmpty()) { "No values" }
    val position = q * (sorted.size - 1)
    val below = floor(position).toInt()
    val above = minOf(below + 1, sorted.size - 1)
    return sorted[below] + (sorted[above] - sorted[below]) * (position - below)
}
