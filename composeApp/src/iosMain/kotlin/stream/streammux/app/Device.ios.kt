package stream.streammux.app

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.eligibleForHDRPlayback
import platform.CoreMedia.kCMVideoCodecType_AV1
import platform.CoreMedia.kCMVideoCodecType_HEVC
import platform.VideoToolbox.VTIsHardwareDecodeSupported

@OptIn(ExperimentalForeignApi::class)
private val measured by lazy {
    linkedMapOf<String, Boolean?>(
        // Every device that decodes HEVC in hardware decodes it in 4K.
        "4k" to VTIsHardwareDecodeSupported(kCMVideoCodecType_HEVC),
        "hdr" to AVPlayer.eligibleForHDRPlayback,
        "hevc" to VTIsHardwareDecodeSupported(kCMVideoCodecType_HEVC),
        "av1" to VTIsHardwareDecodeSupported(kCMVideoCodecType_AV1),
        // The app's player decodes these itself.
        "dd" to true, "ddp" to true, "truehd" to true, "dts" to true,
    )
}

internal actual fun measuredPlayback(): Map<String, Boolean?> = measured
