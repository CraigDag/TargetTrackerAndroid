package rangetarget.core.session

/** Reads a calibre as typed under My kit into the size of hole it makes. */
object Calibre {
    // First match wins. Bullet diameters in mm, as the range names them.
    private val KNOWN = listOf(
        Regex("""(^|[^0-9])\.?22(lr|[^0-9]|$)""") to 5.6,
        Regex("""(^|[^0-9])\.?45([^0-9]|$)""") to 11.4,
        Regex("""(^|[^0-9])\.?44([^0-9]|$)""") to 10.9,
        Regex("""(^|[^0-9])(\.?40([^0-9]|$)|10mm)""") to 10.2,
        Regex("""(^|[^0-9])\.?(357|38)([^0-9]|$)""") to 9.1,
        Regex("""(^|[^0-9])(\.?32([^0-9]|$)|7[.,]65)""") to 7.9,
        Regex("""(^|[^0-9.,])(9mm|9x|9[.,]0|9para|9luger|9$)""") to 9.0,
    )

    /** Hole diameter in mm for [text] ("9 mm", ".22 LR", "9x19"...), or null if it isn't one we know. */
    fun holeDiameterMm(text: String?): Double? {
        val t = text?.lowercase()?.replace(" ", "")?.takeIf { it.isNotEmpty() } ?: return null
        return KNOWN.firstOrNull { it.first.containsMatchIn(t) }?.second
    }
}
