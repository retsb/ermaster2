package org.ermaster2.edit

/**
 * Interval values as PostgreSQL writes them (`'14 days'`, `'1 day 02:00:00'`, `'3 hours 15 mins'`, `'1 year 2 mons'`)
 * or as ISO 8601 durations (`'P14D'`, `'P1Y2M'`, `'PT3H15M'`), read into their fields and written as the SQL standard
 * interval literals of Oracle and H2: `INTERVAL '14 00:00:00' DAY TO SECOND`, `INTERVAL '1-2' YEAR TO MONTH`.
 */
internal object IntervalLiterals {

    /** The fields of an interval; seconds may have a fraction. */
    data class Interval(val years: Long = 0, val months: Long = 0, val days: Long = 0, val hours: Long = 0, val minutes: Long = 0, val seconds: Double = 0.0) {
        val hasYearMonth get() = years != 0L || months != 0L
        val hasDayTime get() = days != 0L || hours != 0L || minutes != 0L || seconds != 0.0
    }

    /** [text] (without quotes) read as an interval; `null` if it is none of the known forms or mixes signs. */
    fun parse(text: String): Interval? {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return null
        return if (t.startsWith("p")) iso(t) else postgres(t)
    }

    private val ISO = Regex("""p(?:(\d+)y)?(?:(\d+)m)?(?:(\d+)w)?(?:(\d+)d)?(?:t(?:(\d+)h)?(?:(\d+)m)?(?:(\d+(?:\.\d+)?)s)?)?""")

    private fun iso(t: String): Interval? {
        val m = ISO.matchEntire(t) ?: return null
        if (t == "p" || t.endsWith("t")) return null
        fun n(i: Int) = m.groupValues[i].ifEmpty { "0" }.toLong()
        return Interval(n(1), n(2), n(3) * 7 + n(4), n(5), n(6), m.groupValues[7].ifEmpty { "0" }.toDouble())
    }

    private val PART = Regex("""(\d+(?:\.\d+)?)\s*([a-z]+)""")
    private val TIME = Regex("""(\d+):(\d{1,2})(?::(\d{1,2}(?:\.\d+)?))?""")

    private fun postgres(t: String): Interval? {
        if ('-' in t || '+' in t) return null
        var rest = t
        var r = Interval()
        TIME.find(rest)?.let { m ->
            r = r.copy(hours = m.groupValues[1].toLong(), minutes = m.groupValues[2].toLong(), seconds = m.groupValues[3].ifEmpty { "0" }.toDouble())
            rest = rest.removeRange(m.range)
        }
        for (m in PART.findAll(rest)) {
            val value = m.groupValues[1]
            val whole = value.toDoubleOrNull()?.takeIf { it == kotlin.math.floor(it) }?.toLong()
            r = when (m.groupValues[2]) {
                "year", "years", "y", "yr", "yrs" -> r.copy(years = r.years + (whole ?: return null))
                "mon", "mons", "month", "months" -> r.copy(months = r.months + (whole ?: return null))
                "week", "weeks", "w" -> r.copy(days = r.days + 7 * (whole ?: return null))
                "day", "days", "d" -> r.copy(days = r.days + (whole ?: return null))
                "hour", "hours", "h", "hr", "hrs" -> r.copy(hours = r.hours + (whole ?: return null))
                "min", "mins", "minute", "minutes", "m" -> r.copy(minutes = r.minutes + (whole ?: return null))
                "sec", "secs", "second", "seconds", "s" -> r.copy(seconds = r.seconds + value.toDouble())
                else -> return null
            }
            rest = rest.replaceFirst(m.value, "")
        }
        return r.takeIf { rest.isBlank() }
    }

    /**
     * [interval] as a literal for a column of [type] (`interval year to month`, `interval day(3) to second` …);
     * `null` if the column cannot hold it (months in a day-to-second interval, more days than its precision allows).
     */
    fun literal(interval: Interval, type: String): String? {
        val t = type.lowercase()
        if (t.startsWith("interval year")) {
            if (interval.hasDayTime) return null
            val years = interval.years + interval.months / 12
            val precision = Regex("""^interval year\s*\(\s*(\d+)\s*\)""").find(t)?.groupValues?.get(1)?.toInt() ?: 2
            if (years.toString().length > precision) return null
            return "INTERVAL '$years-${interval.months % 12}' YEAR TO MONTH"
        }
        if (!t.startsWith("interval day")) return null
        if (interval.hasYearMonth) return null
        var seconds = interval.seconds
        var minutes = interval.minutes + (seconds / 60).toLong()
        seconds %= 60
        var hours = interval.hours + minutes / 60
        minutes %= 60
        val days = interval.days + hours / 24
        hours %= 24
        val precision = Regex("""^interval day\s*\(\s*(\d+)\s*\)""").find(t)?.groupValues?.get(1)?.toInt() ?: 2
        if (days.toString().length > precision) return null
        val whole = seconds.toLong()
        val fraction = seconds - whole
        val secondText = whole.toString().padStart(2, '0') + if (fraction > 0) fraction.toString().removePrefix("0").take(7) else ""
        return "INTERVAL '$days ${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:$secondText' DAY TO SECOND"
    }
}
