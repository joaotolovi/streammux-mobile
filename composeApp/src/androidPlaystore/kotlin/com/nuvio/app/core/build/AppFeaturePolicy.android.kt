package com.nuvio.app.core.build

import stream.streammux.app.StreamMuxConfig

actual object AppFeaturePolicy {
    actual val pluginsEnabled: Boolean = false
    actual val supportersContributorsPageEnabled: Boolean = !StreamMuxConfig.ENABLED
    actual val donationActionsEnabled: Boolean = false
    actual val donationProgressEnabled: Boolean = !StreamMuxConfig.ENABLED
    actual val accountDeletionEnabled: Boolean = !StreamMuxConfig.ENABLED
    actual val personalMediaAddonCopyEnabled: Boolean = false
    actual val p2pEnabled: Boolean = !StreamMuxConfig.ENABLED
    actual val usenetEnabled: Boolean = !StreamMuxConfig.ENABLED
    actual val trailerPlaybackMode: TrailerPlaybackMode = TrailerPlaybackMode.IN_APP
    actual val youTubeTrailerPlaybackEnabled: Boolean = StreamMuxConfig.ENABLED
    actual val heroTrailerPlaybackSupported: Boolean = true
    actual val inAppUpdaterEnabled: Boolean = StreamMuxConfig.ENABLED
    actual val imdbRatingLogoEnabled: Boolean = false
    actual val mediaPlaybackForegroundServiceEnabled: Boolean = StreamMuxConfig.ENABLED
    actual val downloadForegroundServiceEnabled: Boolean = StreamMuxConfig.ENABLED
    actual val customServerConnectionsEnabled: Boolean = false
}
