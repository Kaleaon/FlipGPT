package org.webgpt.app

/**
 * Color of the D-pad stepping highlight. Orange is the original,
 * but it vanishes over orange-tinted pictures and some eyes pick
 * it out poorly on a small screen, so the left-softkey menu cycles
 * a short list of colors that stay distinct from the page's own
 * blue typing ring. Stored by index; the hex values are the exact
 * whitelist the page helper accepts. Pure logic, JVM-tested.
 */
internal object HighlightColor {

    class Choice(val index: Int, val key: String, val hex: String)

    val CHOICES = arrayOf(
        Choice(0, "orange", "#F09609"),
        Choice(1, "pink", "#FF2E88"),
        Choice(2, "green", "#00C853"),
        Choice(3, "purple", "#B388FF"),
    )

    const val DEFAULT = 0

    /** Known choice for [index]; unknown/corrupt prefs fall back to orange. */
    fun sanitize(index: Int): Choice =
        CHOICES.getOrElse(index) { CHOICES[DEFAULT] }

    /** Next color in the list, wrapping from purple back to orange. */
    fun next(current: Int): Choice =
        CHOICES[(sanitize(current).index + 1) % CHOICES.size]
}
