package com.watube.yard.util

// region Updates
/**
 * Watube versions are a year, then the number of the release in it, with an optional fix number:
 * 26.11, 26.10.4. That number followed the months at first, but goes on past 12: 26.13. A year may
 * also open with a zero: 27.0.
 *
 * The GitHub releases do not write them one way: in the tag ("Watube2611", "Watube_26.10"), in
 * the title ("Watube 26.10.3 Major Fix", "... (version 26.10.4)"), or not at all in the title
 * ("Your update is ready"). The version is looked for in each text given, and the most precise
 * one found is kept: a title saying 26.10.4 wins over a tag saying 26.10.
 *
 * Up to 26.13, the app only reads two digits after the dot, and no zero: the title of 27.0 has to
 * carry a number those versions read as newer than theirs, "Watube 27.0 (26.14)".
 */
object ReleaseVersion {
    /**
     * Two digits of year, one or two of release number, then an optional fix number. Written without a dot, the
     * version only counts glued to a name, as in the tag "Watube2611": a lone number such as the
     * version code in "Watube 26.12 (6212)" would otherwise read as year 62, newer than any
     * release, and the installed version would be offered to itself as an update forever.
     */
    private val VERSION =
        Regex("""(?<!\d)(?:(\d{2})\.(\d{1,2})|(?<=[A-Za-z_])(\d{2})(\d{2}))(?:\.(\d{1,3}))?(?!\d)""")

    /**
     * The version found in [texts] as one comparable number (26.10.4 -> 261004), or null when
     * none of them holds one.
     */
    fun code(vararg texts: String?): Int? = texts.asSequence()
        .filterNotNull()
        .flatMap { VERSION.findAll(it) }
        .map { match ->
            val (dottedYear, dottedNumber, gluedYear, gluedNumber, fix) = match.destructured
            val year = dottedYear.ifEmpty { gluedYear }.toInt()
            val number = dottedNumber.ifEmpty { gluedNumber }.toInt()
            year * 10_000 + number * 100 + (fix.toIntOrNull() ?: 0)
        }
        .maxOrNull()
}
// endregion
