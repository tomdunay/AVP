package com.avp.tv.player

import org.videolan.libvlc.Dialog
import org.videolan.libvlc.LibVLC

/**
 * LibVLC keeps one dialog handler for the whole process, whichever instance it was set on. Every
 * instance therefore shares this one, and a folder being browsed borrows it for its own login.
 */
internal object VlcDialogs : Dialog.Callbacks {
    @Volatile
    var browsing: Dialog.Callbacks? = null

    fun attach(vlc: LibVLC) = Dialog.setCallbacks(vlc, this)

    override fun onDisplay(dialog: Dialog.ErrorMessage) { browsing?.onDisplay(dialog) }
    override fun onDisplay(dialog: Dialog.LoginDialog) {
        browsing?.let { return it.onDisplay(dialog) }
        dialog.postLogin("Guest", "", false)
    }
    override fun onDisplay(dialog: Dialog.QuestionDialog) { dialog.postAction(1) }
    override fun onDisplay(dialog: Dialog.ProgressDialog) {}
    override fun onCanceled(dialog: Dialog) {}
    override fun onProgressUpdate(dialog: Dialog.ProgressDialog) {}
}
