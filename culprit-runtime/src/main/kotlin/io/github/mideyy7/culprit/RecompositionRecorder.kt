package io.github.mideyy7.culprit

/** Counts how often composables run. Hides the Compose internals it needs so they can be replaced. */
internal interface RecompositionRecorder {
    /** Begin watching. Call on the main thread before the content being measured is composed. */
    fun attach()

    /** Forget the previous screen. Call just before new content is shown. */
    fun newContent()

    /** Begin counting, from zero. */
    fun start()

    /**
     * Stop counting and return what happened since [start].
     *
     * Includes every app composable seen since [newContent], even with no activity. Otherwise one that
     * was quiet in the base version and busy in the head version would look new instead of worse.
     */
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
