package com.avp.tv.player

import android.view.KeyEvent

/** A held button keeps repeating after it has done its job; without this it would go on to move the highlight. */
internal object HeldKey {
    private var ignored = 0

    fun ignoreUntilReleased(keyCode: Int) {
        ignored = keyCode
    }

    /** True for the rest of an ignored press, its release included. */
    fun swallows(event: KeyEvent): Boolean {
        if (ignored == 0 || event.keyCode != ignored) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return true
        ignored = 0
        return event.action == KeyEvent.ACTION_UP
    }
}
