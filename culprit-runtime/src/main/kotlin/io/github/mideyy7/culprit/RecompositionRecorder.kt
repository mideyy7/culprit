package io.github.mideyy7.culprit

/** Counts how often composables run. Hides the Compose internals it needs so they can be replaced. */
internal interface RecompositionRecorder {
    /** Begin watching. Call on the main thread before the content being measured is composed. */
    fun attach()

    /** Begin counting, from zero. */
    fun start()

    /** Stop counting and return what happened since [start]. */
    fun stop(): List<RecordedComposable>

    fun detach()
}

internal data class RecordedComposable(
    val name: String,
    val file: String,
    val line: Int,
    val recompositions: Int,
    val creations: Int,
    val selfStarted: Int,
    val parent: String?,
)
