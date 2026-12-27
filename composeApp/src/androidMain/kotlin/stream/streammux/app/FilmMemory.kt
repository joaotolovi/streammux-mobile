package stream.streammux.app

/** What Media3 allows a film in any device's memory. */
private const val STOCK_MB = 138L
private const val MOST_MB = 256L

/**
 * How much of a film the phone holds. Media3 stops loading at 138 MB, which a heavy 4K scene fills
 * in seconds, and loads again only when almost nothing is left. A phone with memory to spare holds
 * more. Null keeps Media3's own.
 */
internal fun bufferBytes(): Int? =
    if (StreamMuxConfig.ENABLED) bufferMb(Runtime.getRuntime().maxMemory() / MB)?.let { (it * MB).toInt() } else null

internal fun bufferMb(heapMb: Long): Long? = (heapMb * 45 / 100).coerceAtMost(MOST_MB).takeIf { it > STOCK_MB }

private const val MB = 1024L * 1024L
