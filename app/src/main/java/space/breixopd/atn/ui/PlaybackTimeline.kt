package space.breixopd.atn.ui

/** Media3 may have a position before it knows the current item's duration. */
internal class PlaybackTimeline(positionMs: Long, durationMs: Long) {
    private val elapsedMs = positionMs.coerceAtLeast(0L)
    private val totalMs = durationMs.takeIf { it > 0L }

    val progressFraction: Float?
        get() = totalMs?.let { (elapsedMs.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }

    fun label(formatTime: (Long) -> String): String {
        val elapsed = formatTime(elapsedMs)
        return totalMs?.let { "$elapsed / ${formatTime(it)}" } ?: "$elapsed elapsed"
    }
}
