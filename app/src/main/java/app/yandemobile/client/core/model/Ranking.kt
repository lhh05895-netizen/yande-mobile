package app.yandemobile.client.core.model

import java.util.Calendar

/** Which calendar period a popular list covers. */
enum class RankingPeriod(val label: String) {
    DAY("日榜"),
    WEEK("周榜"),
    MONTH("月榜"),
    ;

    /** True when the period has a meaningful day component. */
    val usesDay: Boolean get() = this != MONTH
}

/** Inclusive Monday-to-Sunday span of a weekly ranking. */
data class WeekRange(
    val startYear: Int,
    val startMonth: Int,
    val startDay: Int,
    val endYear: Int,
    val endMonth: Int,
    val endDay: Int,
)

/**
 * A specific popular list: a period plus the calendar date that identifies it.
 *
 * This mirrors the site's own "popular" pages, which are computed per calendar period. That
 * is a different thing from sorting `/post.json` by score over a rolling window: a rolling
 * window cannot show "the week of 24 November" once that week has passed, whereas the
 * server keeps the answer for every past period.
 */
data class RankingKey(
    val period: RankingPeriod,
    val year: Int,
    val month: Int,
    val day: Int,
) {
    /**
     * Human-readable period label: a date for daily, an inclusive range for weekly, and
     * year-month for monthly.
     */
    fun displayLabel(): String = when (period) {
        RankingPeriod.DAY -> dateText(year, month, day)
        RankingPeriod.MONTH -> dateText(year, month, null)
        RankingPeriod.WEEK -> {
            val range = weekRange()
            val start = dateText(range.startYear, range.startMonth, range.startDay)
            val end = dateText(range.endYear, range.endMonth, range.endDay)
            "$start ~ $end"
        }
    }

    /**
     * Inclusive start and end dates of the week containing the anchor date.
     *
     * Monday-first, matching the convention the site displays, so the label lines up with
     * what the user can verify on the website.
     */
    fun weekRange(): WeekRange {
        val start = calendar().apply {
            val dow = get(Calendar.DAY_OF_WEEK)
            // Sunday (1) belongs to the week that started six days earlier.
            val offset = if (dow == Calendar.SUNDAY) 6 else dow - Calendar.MONDAY
            add(Calendar.DAY_OF_YEAR, -offset)
        }
        val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 6) }
        return WeekRange(
            startYear = start.get(Calendar.YEAR),
            startMonth = start.get(Calendar.MONTH) + 1,
            startDay = start.get(Calendar.DAY_OF_MONTH),
            endYear = end.get(Calendar.YEAR),
            endMonth = end.get(Calendar.MONTH) + 1,
            endDay = end.get(Calendar.DAY_OF_MONTH),
        )
    }

    /** Calendar set to noon on the anchor date, avoiding DST edge cases at midnight. */
    fun calendar(): Calendar = Calendar.getInstance().apply {
        set(year, month - 1, if (period.usesDay) day else 1, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }

    /** Stable id for the gallery cache; includes the period so lists never collide. */
    val galleryKey: String
        get() = "popular:${period.name}:$year-$month-$day"

    /** True when this period is the one currently in progress. */
    fun isCurrent(): Boolean = this == current(period)

    /** True when this period starts after the current one, i.e. is unreachable. */
    fun isFuture(): Boolean = calendar().after(current(period).calendar())

    companion object {
        /** The period currently in progress, which is what most users want first. */
        fun current(period: RankingPeriod): RankingKey = from(Calendar.getInstance(), period)

        fun from(calendar: Calendar, period: RankingPeriod): RankingKey = RankingKey(
            period = period,
            year = calendar.get(Calendar.YEAR),
            month = calendar.get(Calendar.MONTH) + 1,
            day = calendar.get(Calendar.DAY_OF_MONTH),
        )

        /**
         * A key for an arbitrary calendar date chosen by the user.
         *
         * The three popular endpoints take a date, so any past date is addressable - this is
         * what the date picker uses to jump straight to "2024-03" without stepping back
         * month by month. Future dates are clamped to the current period of the same kind,
         * because the site has nothing to return for a period that has not happened yet and
         * an empty result would read as a failure.
         *
         * [day] is ignored for monthly keys and [month]/[day] for weekly keys beyond
         * anchoring the week, so a caller can always pass the full date.
         */
        fun at(period: RankingPeriod, year: Int, month: Int, day: Int): RankingKey {
            val anchor = Calendar.getInstance().apply {
                set(year, month - 1, if (period.usesDay) day else 1, 12, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val key = from(anchor, period)
            return if (key.isFuture()) current(period) else key
        }

        /**
         * The period immediately before [key].
         *
         * Shifting by calendar units rather than a fixed number of days keeps month lengths
         * and leap years correct.
         */
        fun previous(key: RankingKey): RankingKey {
            val shifted = key.calendar().apply {
                when (key.period) {
                    RankingPeriod.DAY -> add(Calendar.DAY_OF_YEAR, -1)
                    RankingPeriod.WEEK -> add(Calendar.WEEK_OF_YEAR, -1)
                    RankingPeriod.MONTH -> add(Calendar.MONTH, -1)
                }
            }
            return from(shifted, key.period)
        }

        /** The period after [key]; null when that would be in the future. */
        fun next(key: RankingKey): RankingKey? {
            val shifted = key.calendar().apply {
                when (key.period) {
                    RankingPeriod.DAY -> add(Calendar.DAY_OF_YEAR, 1)
                    RankingPeriod.WEEK -> add(Calendar.WEEK_OF_YEAR, 1)
                    RankingPeriod.MONTH -> add(Calendar.MONTH, 1)
                }
            }
            return from(shifted, key.period).takeUnless { it.isFuture() }
        }

        /** `yyyy-MM-dd`, or `yyyy-MM` when [day] is null. */
        fun dateText(year: Int, month: Int, day: Int?): String = buildString {
            append(year)
            append('-')
            append(month.toString().padStart(2, '0'))
            if (day != null) {
                append('-')
                append(day.toString().padStart(2, '0'))
            }
        }
    }
}
