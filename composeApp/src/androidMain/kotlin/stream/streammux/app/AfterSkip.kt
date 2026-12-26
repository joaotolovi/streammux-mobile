package stream.streammux.app

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * On some devices a start or a skip brings the sound and leaves the picture behind: black, frozen, or a
 * few pictures a second. Seen for [BAD_LOOKS] seconds of a film that plays, it is mended once each time.
 */
@OptIn(UnstableApi::class)
internal class AfterSkip(private val player: ExoPlayer, private val scope: CoroutineScope, private val onScreen: () -> Boolean) : Player.Listener {
    private var watch: Job? = null
    private var mending = false
    private var useless = false
    private var started = false

    fun leave() {
        watch?.cancel()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying || started || !StreamMuxConfig.ENABLED) return
        started = true
        look()
    }

    override fun onPositionDiscontinuity(from: Player.PositionInfo, to: Player.PositionInfo, reason: Int) {
        // Its own jump is no skip.
        if (StreamMuxConfig.ENABLED && started && !mending && reason == Player.DISCONTINUITY_REASON_SEEK) look()
    }

    private fun look() {
        watch?.cancel()
        watch = scope.launch {
            val found = verdict() ?: return@launch
            Log.w("AfterSkip", "$found at ${player.currentPosition}")
            if (useless) return@launch
            mending = true
            try {
                player.seekTo(player.currentPosition)
            } finally {
                mending = false
            }
            // The device is slow with this film, not with the skip.
            if (verdict() != null) useless = true
        }
    }

    /** What is wrong with the picture; null when it is fine or nothing can be said. */
    private suspend fun verdict(): Verdict? {
        val judge = Judge()
        repeat(MOST_LOOKS) {
            val before = player.videoDecoderCounters?.apply { ensureUpdated() }
            val shown = before?.renderedOutputBufferCount ?: 0
            val dropped = before?.droppedBufferCount ?: 0
            val from = player.currentPosition
            val playing = watches()
            delay(LOOK_MS)
            val counters = player.videoDecoderCounters
            // Another decoder counts from zero.
            if (counters == null || counters !== before) return@repeat
            counters.ensureUpdated()
            val moved = player.currentPosition - from
            when (val found = judge.second(
                playing = playing && watches() && moved in LOOK_MS * 7 / 10..LOOK_MS * 2,
                shown = counters.renderedOutputBufferCount - shown,
                dropped = counters.droppedBufferCount - dropped,
            )) {
                Verdict.UNSURE -> Unit
                Verdict.FINE -> return null
                Verdict.NO_PICTURE, Verdict.SLOW -> return found
            }
        }
        return null
    }

    /** With the app away only the sound goes on, and nothing is wrong. */
    private fun watches() = player.isPlaying && player.playbackParameters.speed == 1f && onScreen() &&
        player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)

    enum class Verdict { UNSURE, FINE, NO_PICTURE, SLOW }

    /** Judges the seconds after a skip, one by one. */
    class Judge {
        private var good = 0
        private var bad = 0
        private var shownInBad = 0

        /** [playing]: the film moved on through the whole second. */
        fun second(playing: Boolean, shown: Int, dropped: Int): Verdict {
            if (!playing) {
                good = 0
                bad = 0
                shownInBad = 0
                return Verdict.UNSURE
            }
            if (shown < FEW_PICTURES || dropped > shown) {
                good = 0
                bad++
                shownInBad += shown
                return if (bad < BAD_LOOKS) Verdict.UNSURE else if (shownInBad == 0) Verdict.NO_PICTURE else Verdict.SLOW
            }
            bad = 0
            shownInBad = 0
            good++
            return if (good < GOOD_LOOKS) Verdict.UNSURE else Verdict.FINE
        }
    }

    companion object {
        const val LOOK_MS = 1_000L
        const val BAD_LOOKS = 3
        const val GOOD_LOOKS = 3
        /** Any film shows more than twenty pictures a second. */
        const val FEW_PICTURES = 8
        /** Seconds looked at after a skip, played or not. */
        const val MOST_LOOKS = 60
    }
}
