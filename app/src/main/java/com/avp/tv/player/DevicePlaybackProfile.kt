package com.avp.tv.player

import com.avp.tv.data.model.HwDecodingMode

/** One compatibility policy for LibVLC initialization and each subsequent media change. */
internal class DevicePlaybackProfile(private val legacy: Boolean, private val amazon: Boolean, private val api: Int = 26) {
    fun liveCache(ms: Int) = if (legacy) ms.coerceAtLeast(3000) else ms
    fun networkCache(ms: Int) = if (legacy) ms.coerceAtLeast(2000) else ms
    fun disableDirectRendering(mode: HwDecodingMode, filters: Boolean = false) =
        filters || legacy || mode == HwDecodingMode.DISABLED || mode == HwDecodingMode.DECODING_ONLY ||
            (amazon && api < 28 && mode != HwDecodingMode.FULL)
}
