package org.webgpt.app

/**
 * How many popup WebViews may exist at once.
 *
 * Every popup is a whole extra WebView — its own page, scripts and
 * renderer share — on a Go-edition phone, and a page could ask for
 * them without bound (each popup can itself open another). The
 * sign-in chain needs one, occasionally a second nested one; four
 * leaves generous room for that while a page looping window.open()
 * runs into a refusal instead of eating the phone. Detached popups
 * count too: they are just as heavy before they attach, and the
 * ones routed to the system browser are removed as soon as their
 * first navigation lands, so they only hold a slot briefly.
 */
internal object PopupLimit {

    const val MAX_POPUPS = 4

    /** True if one more popup may open beside [open] existing ones. */
    fun canOpen(open: Int): Boolean = open in 0 until MAX_POPUPS

    /**
     * True if a popup whose main-frame navigation the policy routed
     * out of the app (or blocked) should be torn down. A popup that
     * never attached has nothing on screen and nothing left to load,
     * whatever the address looked like: hostless ones (mailto:, tel:,
     * intent:) used to survive detached, invisible and unclosable,
     * each holding a cap slot until even the sign-in popup was
     * refused. A popup already on screen keeps the old rule — a web
     * address routed to the browser ends it, a hostless one (the
     * dialer or mail app opening over it) leaves its page in place
     * to come back to.
     */
    fun shouldRemoveRoutedPopup(attached: Boolean, hasHost: Boolean): Boolean =
        !attached || hasHost
}
