package stream.streammux.app.title

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How loud a sound is, step by step, gathered while it is decoded. */
internal class Loudness(private val rate: Int, private val channels: Int, startUs: Long = 0L) {
    private var levels = FloatArray(12_000)
    private var steps = 0
    private var frame = (startUs.coerceAtLeast(0L) * rate / 1_000_000L)
    private var sum = 0.0
    private var count = 0

    /** [sample] gives the samples of [frames] frames, channel after channel. One in [SKIP] is enough. */
    fun add(frames: Int, sample: (Int) -> Short) {
        var i = 0
        while (i < frames) {
            val step = ((frame + i) * PER_SECOND / rate).toInt()
            while (steps < step) close()
            var all = 0
            for (c in 0 until channels) all += sample(i * channels + c)
            sum += abs(all / channels)
            count++
            i += SKIP
        }
        frame += frames
    }

    private fun close() {
        if (steps == levels.size) levels = levels.copyOf(steps * 2)
        levels[steps++] = ln(1.0 + if (count > 0) sum / count else 0.0).toFloat()
        sum = 0.0
        count = 0
    }

    /** Where the sound swells: music and blows are the same in every language, and voices are not. */
    fun swells(): FloatArray {
        close()
        return FloatArray((steps - 2).coerceAtLeast(0)) { i ->
            (levels[i + 1] - levels[i]).coerceAtLeast(0f) + .5f * (levels[i + 2] - levels[i + 1]).coerceAtLeast(0f)
        }
    }

    companion object {
        const val PER_SECOND = 50
        private const val SKIP = 4
    }
}

/**
 * Tells whether a dub was made over the very cut of another video, so that its sound can go with the other's
 * picture. Being as long proves little: half of the trailers of equal length are different ones.
 */
internal object SameCut {
    private const val WINDOWS = 7
    private const val WINDOW = 14 * Loudness.PER_SECOND
    private const val REACH = 80
    private const val STEP_MS = 1000 / Loudness.PER_SECOND

    /** Most of a trailer has to agree, and within what an eye forgives between lips and voice. */
    private const val AGREE = 5
    private const val SPREAD = 3.5f

    /** By how many milliseconds a moment comes later in [other] than in [dub]; null when they are not the same cut. */
    fun shift(dub: FloatArray, other: FloatArray): Int? {
        val length = minOf(dub.size, other.size)
        if (length < WINDOW * 2) return null
        val lags = (0 until WINDOWS).mapNotNull { n ->
            // Not the very ends: each language has its own logos there.
            val at = ((length - WINDOW) * (.05f + .85f * n / (WINDOWS - 1))).toInt()
            lagAt(dub, other, at)
        }
        if (lags.size < AGREE) return null
        val middle = lags.sorted()[lags.size / 2]
        val near = lags.filter { abs(it - middle) <= SPREAD }
        return if (near.size >= AGREE) (near.average() * STEP_MS).roundToInt() else null
    }

    private fun lagAt(dub: FloatArray, other: FloatArray, at: Int): Float? {
        var mean = 0f
        for (i in 0 until WINDOW) mean += dub[at + i]
        mean /= WINDOW
        val likeness = FloatArray(2 * REACH + 1)
        for (lag in -REACH..REACH) {
            if (at + lag < 0 || at + lag + WINDOW > other.size) continue
            var ab = 0f; var b = 0f; var bb = 0f
            for (i in 0 until WINDOW) {
                val v = other[at + lag + i]
                ab += (dub[at + i] - mean) * v; b += v; bb += v * v
            }
            val spread = bb - b * b / WINDOW
            likeness[lag + REACH] = if (spread > 1e-4f) ab / sqrt(spread) else 0f
        }
        val best = likeness.indices.maxBy { likeness[it] }
        if (likeness[best] <= 0f) return null
        // Between the steps: the top of the curve through the best and its neighbours.
        val before = likeness.getOrElse(best - 1) { 0f }; val after = likeness.getOrElse(best + 1) { 0f }
        val bend = before - 2 * likeness[best] + after
        return best - REACH + if (bend < 0f) (.5f * (before - after) / bend).coerceIn(-.5f, .5f) else 0f
    }
}
