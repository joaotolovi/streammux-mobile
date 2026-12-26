package com.nuvio.app.features.trailer

data class TrailerPlaybackSource(
    val videoUrl: String,
    val audioUrl: String? = null,
    /** Language of the audio picked, where the video has more than one. */
    val audioLanguage: String? = null,
    /** Height of the picture as if it were 16:9, null when unknown. */
    val lines: Int? = null,
    /** The languages YouTube heard in it. */
    val heard: List<String> = emptyList(),
)
