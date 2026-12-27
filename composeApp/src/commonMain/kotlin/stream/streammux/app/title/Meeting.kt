package stream.streammux.app.title

/** The film, held at a scene ahead, and its light version that plays towards it. The TV app's rules. */
internal object Meeting {
    /** What must be here before the light version gives its place up. */
    const val ENOUGH_MS = 5_000L
    /** How far ahead of the light version the film starts: about what it takes to get there. */
    const val LEAD_MS = 9_000L
    /** A player begins a moment after it is told to. */
    const val LAG_MS = 60L
    private const val OFF_MS = 150L
    private const val AHEAD_MS = 400L
    /** The player holds all it is going to, and the light version went past it. */
    private const val FULL_MS = 20_000L
    private const val SEEKS = 4

    sealed interface Next {
        data object Wait : Next
        data object Now : Next
        data class Seek(val toMs: Long) : Next
    }

    /** [scene] is what the light version shows, [at] where the film waits, [upTo] what it holds. */
    fun next(scene: Long, at: Long, upTo: Long, seeks: Int): Next {
        val late = scene + LAG_MS - at
        return when {
            late > OFF_MS && seeks < SEEKS -> when {
                upTo - scene > ENOUGH_MS + LAG_MS + AHEAD_MS -> Next.Seek(scene + LAG_MS + AHEAD_MS)
                upTo - at >= FULL_MS -> Next.Seek(scene + LEAD_MS)
                else -> Next.Wait
            }
            late < 0 || upTo - at < ENOUGH_MS -> Next.Wait
            else -> Next.Now
        }
    }
}
