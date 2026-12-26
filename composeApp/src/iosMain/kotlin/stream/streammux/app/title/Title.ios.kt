package stream.streammux.app.title

import com.nuvio.app.features.trailer.TrailerPlaybackSource

// Trailers and previews do not play by themselves on iOS yet: every network there counts as one that costs.

internal actual suspend fun findTrailer(wanted: WantedTrailer): TrailerPlaybackSource? = null

internal actual val comparesSounds = false

internal actual suspend fun soundSwells(data: ByteArray): FloatArray? = null

internal actual fun spokenIn(said: String, reader: String, language: String?, country: String?, dubbed: String): String = said

internal actual suspend fun listen(url: String, headers: Map<String, String>, heard: (event: String, data: String) -> Boolean) = Unit
