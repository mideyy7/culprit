package io.github.mideyy7.culprit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.ui.test.IdlingResource
import androidx.test.platform.app.InstrumentationRegistry

/** True when the culprit command asked for frame times. Counting would slow the app down, so never both. */
internal val isTimingRun: Boolean
    get() = !isRobolectric && InstrumentationRegistry.getArguments().getString("culpritMode") == "timing"

/**
 * Shows content the way the real app does and records how long each frame takes.
 *
 * The Compose test rule recomposes on its own test clock, outside the frame, which would hide
 * exactly the work being measured. So the content gets its own view and an ordinary recomposer that
 * runs inside the frame. As an [IdlingResource] it tells the test rule when that recomposer is busy.
 */
internal class FrameTimer(private val host: View) : IdlingResource {
    private val window: Window = host.context.findActivity().window
    private val thread = HandlerThread("culprit-frames").apply { start() }
    private val durations = mutableListOf<Double>()
    private var recomposer: Recomposer? = null
    private var view: ComposeView? = null

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        // The first frame of a window includes creating it.
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 0L) {
            synchronized(durations) { durations += metrics.getMetric(FrameMetrics.TOTAL_DURATION) / NANOS_PER_MS }
        }
    }

    override val isIdleNow: Boolean get() = recomposer?.hasPendingWork != true

    /** Call on the main thread. */
    @OptIn(ExperimentalComposeUiApi::class)
    fun show(content: @Composable () -> Unit) {
        removeView()
        val current = recomposer ?: host.createLifecycleAwareWindowRecomposer().also { recomposer = it }
        view = ComposeView(host.context).apply {
            setParentCompositionContext(current)
            setContent(content)
            (host.parent as ViewGroup).addView(this)
        }
    }

    /** Call on the main thread. */
    fun start() {
        synchronized(durations) { durations.clear() }
        window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
    }

    /** Waits for the last frames to be reported. Call from the test thread. */
    fun stop(): List<Double> {
        SystemClock.sleep(REPORTING_DELAY_MS)
        window.removeOnFrameMetricsAvailableListener(listener)
        return synchronized(durations) { durations.toList() }
    }

    /** Call on the main thread. */
    fun close() {
        removeView()
        recomposer?.cancel()
        thread.quitSafely()
    }

    private fun removeView() {
        view?.let {
            it.disposeComposition()
            (it.parent as ViewGroup).removeView(it)
        }
        view = null
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000.0
        const val REPORTING_DELAY_MS = 100L

        tailrec fun Context.findActivity(): Activity = when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.findActivity()
            else -> error("Culprit needs an activity to measure frames")
        }
    }
}
