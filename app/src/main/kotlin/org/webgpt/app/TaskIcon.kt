package org.webgpt.app

import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Which site icon, if any, FlipGPT's task carries in Recents.
 * Plain Kotlin, so the rule can be checked without Android.
 *
 * The task label already names the chat on screen (see
 * [TaskLabel]); the icon beside it was still always the app
 * icon, because neither WebView client overrode
 * onReceivedIcon. On a keypad phone, stepping through Recents
 * is how the user switches back, so the site's own icon next
 * to the chat's name makes the right task recognisable at a
 * glance. Only the main page reports here: a sign-in popup's
 * icon must not rebrand the task.
 *
 * The icon is page-supplied, so it is bounded before it is
 * handed to the system: a speck too small to recognise and a
 * huge image are both refused, and anything accepted is
 * scaled down to at most [MAX_TASK_ICON_PX] on its long side,
 * so a page cannot make the task description carry a
 * multi-megabyte bitmap. The single-page app re-reports its
 * icon often, so an icon from the host already shown is kept
 * rather than re-set; when the main page moves to a different
 * host whose icon is unusable, the old site's icon is cleared
 * instead of standing for a site no longer on screen.
 */
internal object TaskIcon {

    /** Smallest icon worth showing; below this it is a speck. */
    const val MIN_ICON_PX = 16

    /** Largest source icon accepted at all, before scaling. */
    const val MAX_SOURCE_PX = 1024

    /** Long-side cap for the icon handed to the system. */
    const val MAX_TASK_ICON_PX = 192

    enum class Decision { KEEP, REPLACE, CLEAR }

    fun isUsable(width: Int, height: Int): Boolean =
        width in MIN_ICON_PX..MAX_SOURCE_PX &&
            height in MIN_ICON_PX..MAX_SOURCE_PX

    /**
     * The size to hand to the system: unchanged when it already
     * fits, otherwise scaled down with the aspect ratio kept
     * and neither side allowed to round away to nothing.
     */
    fun scaledSize(width: Int, height: Int): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= MAX_TASK_ICON_PX) return width to height
        val scale = MAX_TASK_ICON_PX.toDouble() / longest
        return max(1, (width * scale).roundToInt()) to
            max(1, (height * scale).roundToInt())
    }

    /**
     * Remembers which host's icon is showing, so repeats from
     * the same host are kept and a move to another host is
     * noticed. Hosts compare case-insensitively; a page with
     * no host shares the unnamed bucket. Written on the UI
     * thread only.
     */
    class Tracker {
        private var shownHost: String? = null
        private var hasIcon = false

        fun decide(host: String?, width: Int, height: Int): Decision {
            val key = host?.trim()?.lowercase(Locale.ROOT)
                ?.ifEmpty { null }
            if (!isUsable(width, height)) {
                // An unusable icon from the host already shown
                // changes nothing; from a different host it
                // means the icon on screen belongs to a site
                // that has been left, so it goes.
                return if (hasIcon && key != shownHost) {
                    hasIcon = false
                    shownHost = null
                    Decision.CLEAR
                } else {
                    Decision.KEEP
                }
            }
            if (hasIcon && key == shownHost) return Decision.KEEP
            hasIcon = true
            shownHost = key
            return Decision.REPLACE
        }

        /**
         * Records that [host]'s icon is now showing through
         * a route other than [decide] — the fetched touch
         * icon (see [TouchIcon]) — so a favicon reported
         * afterwards from the same host is kept from
         * replacing the larger icon with a smaller one.
         */
        fun noteReplaced(host: String?) {
            hasIcon = true
            shownHost = host?.trim()?.lowercase(Locale.ROOT)
                ?.ifEmpty { null }
        }
    }
}
