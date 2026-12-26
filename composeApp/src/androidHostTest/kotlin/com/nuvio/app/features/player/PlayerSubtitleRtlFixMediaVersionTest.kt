package com.nuvio.app.features.player

import androidx.media3.common.MediaLibraryInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Fails on Media3 bump so SubtitlePainter BiDi interaction (1.9.0+ BidiUtils.wrapText) is re-checked. */
class PlayerSubtitleRtlFixMediaVersionTest {

    @Test
    fun media3VersionIsReviewedForBidiBehaviour() {
        assertEquals(
            "Media3 version changed: re-verify SubtitlePainter / BidiUtils.wrapText interaction with PlayerSubtitleRtlFix.",
            // 1.11.2, ours: the painter puts an LRM on each side of the line that RLE...PDF already holds, so
            // its words keep their order and only the line itself starts from the left, centred as before.
            if (stream.streammux.app.StreamMuxConfig.ENABLED) "1.11.2" else "1.8.0",
            MediaLibraryInfo.VERSION
        )
    }
}
