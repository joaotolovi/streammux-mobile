package stream.streammux.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What StreamMux knows of a play's source and the phone cannot see. */
internal class Facts(
    /** Weight of the picture. */
    val mbps: Double,
    /** Film ready there beyond what the phone asked for. */
    val aheadMs: Long,
    /** How fast the source comes: 1 is as fast as it plays, 0 unknown. */
    val speed: Double,
    /** Why the source is gone for good; empty while it works. */
    val lost: String,
) {
    companion object {
        fun of(body: String): Facts? = runCatching {
            val said = Json.parseToJsonElement(body).jsonObject
            fun number(name: String) = said[name]?.jsonPrimitive?.doubleOrNull ?: 0.0
            Facts(number("mbps"), number("aheadMs").toLong(), number("speed"), said["lost"]?.jsonPrimitive?.content.orEmpty())
        }.getOrNull()
    }
}

/** Why the film needs another source, in the words StreamMux takes. */
internal enum class Why(val word: String) {
    /** This network does not carry the picture. */
    SLOW("slow"),
    /** The source is slow, or gone. */
    SOURCE("source"),
    /** This phone does not play the file. */
    FORMAT("format"),
}

/** [gone]: the film does not go on where it is. */
internal class Need(val why: Why, val maxMbps: Int = 0, val gone: Boolean = false)

/**
 * Sees a film about to stop while the phone still has some of it to show. It looks at the player
 * every second: how much film arrives per second of clock is all it takes to know both when the
 * picture will freeze and what the network carries.
 */
internal class SourceWatch {
    class Look(
        val atMs: Long,
        val link: String,
        /** The viewer wants it playing. */
        val wanted: Boolean,
        val positionMs: Long,
        val bufferedMs: Long,
        val loading: Boolean,
        /** The picture stands still for want of film. */
        val waiting: Boolean,
        val durationMs: Long,
    )

    private val looks = ArrayDeque<Look>()
    private var last: Look? = null
    private var waitingSince = 0L
    private var jumpedAt = 0L
    /** When the picture stood still, however briefly, without a jump to blame. */
    private val stops = ArrayDeque<Long>()

    /** Film arrived per second, over the last seconds of loading; null while too few were seen. */
    var fill: Double? = null
        private set

    fun forget() {
        looks.clear()
        stops.clear()
        last = null
        waitingSince = 0L
        fill = null
    }

    /** Whether the film stopped, or will before another source could be ready. */
    fun look(now: Look): Boolean {
        val before = last
        if (before == null || before.link != now.link) {
            forget()
            jumpedAt = now.atMs
        } else {
            val moved = now.positionMs - before.positionMs
            if (moved < -JUMP_MS || moved > now.atMs - before.atMs + JUMP_MS) {
                looks.clear()
                fill = null
                waitingSince = 0L
                jumpedAt = now.atMs
            }
        }
        last = now
        val complete = now.durationMs > 0 && now.positionMs + now.bufferedMs >= now.durationMs - END_MS
        if (!now.wanted || complete) {
            looks.clear()
            fill = null
            waitingSince = 0L
            return false
        }
        if (now.loading) looks.addLast(now) else { looks.clear(); fill = null }
        while (looks.size > 1 && now.atMs - looks.first().atMs > WINDOW_MS) looks.removeFirst()
        looks.firstOrNull()?.let { first ->
            val clock = now.atMs - first.atMs
            if (clock >= LEAST_MS) fill = ((now.positionMs + now.bufferedMs) - (first.positionMs + first.bufferedMs)).coerceAtLeast(0L) / clock.toDouble()
        }
        if (now.waiting && waitingSince == 0L && now.atMs - jumpedAt >= SETTLE_MS) stops.addLast(now.atMs)
        while (stops.isNotEmpty() && now.atMs - stops.first() > STOPS_WITHIN_MS) stops.removeFirst()
        waitingSince = if (!now.waiting) 0L else if (waitingSince == 0L) now.atMs else waitingSince
        if (stops.size >= STOPS) return true
        val filling = fill ?: 0.0
        if (waitingSince != 0L) {
            // A jump, and the start of a link, wait for a new place of the file: that is no trouble yet.
            val patience = if (now.atMs - jumpedAt < SETTLE_MS) AFTER_JUMP_MS else STOPPED_MS
            return now.atMs - waitingSince >= patience && filling < 1.5
        }
        if (looks.isEmpty() || now.atMs - looks.first().atMs < SURE_MS || filling >= .95) return false
        return now.bufferedMs / (1 - filling) < AHEAD_MS
    }

    /** What would keep the film going, by what StreamMux says of the source; null while neither is to blame. */
    fun need(facts: Facts): Need? {
        val seen = last ?: return null
        val waited = if (waitingSince == 0L) 0L else seen.atMs - waitingSince
        return when {
            facts.lost.isNotEmpty() -> Need(Why.SOURCE, gone = true)
            // The film is ready there and does not get here.
            facts.aheadMs >= READY_MS -> Need(Why.SLOW, (facts.mbps * (fill ?: 0.0) * MARGIN).toInt())
            facts.speed > 0.0 && facts.speed < 1.0 -> Need(Why.SOURCE, gone = waited >= TOO_LONG_MS)
            waited >= TOO_LONG_MS -> Need(Why.SOURCE, gone = true)
            else -> null
        }
    }

    internal companion object {
        const val WINDOW_MS = 15_000L
        const val LEAST_MS = 3_000L
        const val SURE_MS = 10_000L
        /** Another source takes its time to open: asked for while this much is left. */
        const val AHEAD_MS = 40_000L
        const val STOPPED_MS = 4_000L
        /** Short stops that keep coming back are trouble too. */
        const val STOPS = 3
        const val STOPS_WITHIN_MS = 120_000L
        const val SETTLE_MS = 20_000L
        const val AFTER_JUMP_MS = 15_000L
        const val TOO_LONG_MS = 25_000L
        const val READY_MS = 8_000L
        /** Room for the parts of a film that weigh more than the rest. */
        const val MARGIN = .8
        const val JUMP_MS = 3_000L
        const val END_MS = 1_500L
    }
}

/** What to do after an error, before anybody hears of it. */
internal class Retries {
    enum class Kind {
        /** Nothing answered. */
        NETWORK,
        /** StreamMux answered that it cannot. */
        SERVER,
        /** The link is no longer known. */
        GONE,
        /** The phone did not play what came. */
        FORMAT,
    }

    sealed interface Step {
        /** The same link, at the same second. */
        data class Again(val afterMs: Long) : Step
        /** Another link from the one that failed. */
        data class Other(val why: Why) : Step
        /** The title is searched again. */
        data class Anew(val afterMs: Long) : Step
        data object GiveUp : Step
    }

    private var since = 0L
    private val seen = IntArray(Kind.entries.size)

    /** The film plays: what went wrong before counts no more. */
    fun forget() {
        since = 0L
        seen.fill(0)
    }

    fun next(kind: Kind, nowMs: Long): Step {
        if (since == 0L) since = nowMs
        val before = seen[kind.ordinal]++
        return when (kind) {
            Kind.NETWORK -> if (nowMs - since < NETWORK_MS) Step.Again((1_000L shl before.coerceAtMost(4)).coerceAtMost(10_000L)) else Step.GiveUp
            Kind.SERVER -> listOf(Step.Again(2_000L), Step.Again(5_000L), Step.Other(Why.SOURCE), Step.Anew(2_000L), Step.Anew(15_000L)).getOrElse(before) { Step.GiveUp }
            Kind.GONE -> listOf(Step.Again(500L), Step.Anew(1_000L), Step.Anew(10_000L), Step.Anew(30_000L)).getOrElse(before) { Step.GiveUp }
            Kind.FORMAT -> listOf(Step.Again(500L), Step.Other(Why.FORMAT), Step.Other(Why.FORMAT)).getOrElse(before) { Step.GiveUp }
        }
    }

    internal companion object {
        /** A lift, a tunnel, a router that restarts, a server that changes its version. */
        const val NETWORK_MS = 180_000L
    }
}

/** What the player's engine knows of an error beyond its message. */
internal object FilmErrors {
    class Trouble(val kind: Retries.Kind, val status: Int?)

    private var last: Pair<String, Trouble>? = null

    fun note(link: String, kind: Retries.Kind, status: Int?) {
        last = link to Trouble(kind, status)
    }

    /** What is known of [link]'s error; an engine that only tells in words is read for HTTP's number. */
    fun take(link: String, message: String): Trouble {
        val known = last?.takeIf { it.first == link }?.second
        last = null
        if (known != null) return known
        val status = Regex("""\b[45]\d\d\b""").find(message)?.value?.toInt()
        return Trouble(kindOf(status) ?: Retries.Kind.SERVER, status)
    }

    fun kindOf(status: Int?): Retries.Kind? = when {
        status == null -> null
        status >= 500 -> Retries.Kind.SERVER
        else -> Retries.Kind.GONE
    }
}
