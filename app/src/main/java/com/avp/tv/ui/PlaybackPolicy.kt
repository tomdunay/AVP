package com.avp.tv.ui

import com.avp.tv.data.model.ResumeMode

object PlaybackPolicy {
    fun completed(position: Long, duration: Long) =
        duration > 0 && position.toDouble() / duration >= 0.93

    fun resume(mode: ResumeMode, position: Long, live: Boolean) =
        if (live || mode == ResumeMode.OFF || position <= 5_000) 0L else position
}
