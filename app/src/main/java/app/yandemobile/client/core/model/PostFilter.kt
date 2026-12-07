package app.yandemobile.client.core.model

import java.util.Calendar

/**
 * Sorting options that yande.re actually honours.
 *
 * Verified against the live API: `order:score`, `order:fav`, `order:random` and the
 * default date ordering all return distinct, correctly-ordered result sets.
 */
enum class SortOrder(val label: String, val expression: String?) {
    NEWEST("最新", null),
    SCORE("评分最高", "order:score"),
    FAVORITE("收藏最多", "order:fav"),
    RANDOM("随机", "order:random"),
}

/**
 * Published-time window.
 *
 * Expressed as relative days so the query stays current, then converted to an absolute
 * lower bound at query time — the one date form the API accepts.
 *
 * The labels name the *range* rather than the day boundary because that is what the user is
 * choosing between. "今天" is one day, not "since midnight": the server has no clock-relative
 * operator, so the window is computed from the device clock and a post uploaded this morning
 * but counted from yesterday's date would otherwise fall outside it.
 */
enum class TimeWindow(val label: String, val days: Int?) {
    ALL("全部时间", null),
    TODAY("今天", 1),
    THIS_WEEK("本周", 7),
    THIS_MONTH("本月", 30),
}

/**
 * Everything the filter sheet collects in one value.
 *
 * Kept separate from [TagQuery] because these are global gallery modifiers, whereas tags
 * are the actual search. The two are combined into a single API expression only at the
 * repository boundary, so a screen never has to reason about concatenation order.
 *
 * **Only fields the server can genuinely filter on live here.** An orientation row was
 * removed rather than fixed: Moebooru compares dimensions only against numeric literals
 * (`width:1000..2000`), never against another column, so there is no expression for
 * "taller than it is wide". The `portrait` tag it used to send does not exist — it returned
 * nothing at all — and `landscape` turned out to be an ordinary subject tag ("风景"), which
 * is why that row appeared to half-work while actually filtering on a completely different
 * concept. A score floor was removed for the same reason: it is a second way to say
 * "popular", and the sort list already covers that intent.
 */
data class PostFilter(
    val timeWindow: TimeWindow = TimeWindow.ALL,
    val sortOrder: SortOrder = SortOrder.NEWEST,
) {
    /** True when the user has changed nothing, which lets the UI skip the filter bar. */
    val isDefault: Boolean
        get() = timeWindow == TimeWindow.ALL && sortOrder == SortOrder.NEWEST

    /** Number of active filters, shown as a badge on the filter button. */
    val activeCount: Int
        get() = listOf(
            timeWindow != TimeWindow.ALL,
            sortOrder != SortOrder.NEWEST,
        ).count { it }

    /**
     * Converts to tag-expression fragments.
     *
     * Order matters: the server applies these as additional search terms, and putting
     * `order:` last matches how the site itself builds URLs.
     */
    fun toExpressions(now: Calendar = Calendar.getInstance()): List<String> =
        buildList {
            timeWindow.days?.let { days ->
                // The API has no relative-time operator (`age:<1day` returns nothing), so
                // the window is converted to an absolute date lower bound at query time.
                // Calendar is used instead of java.time because minSdk is 24.
                val boundary = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -days) }
                add("date:>=${toApiDate(boundary)}")
            }
            sortOrder.expression?.let(::add)
        }

    /** Formats as `yyyy-MM-dd`, the only date form the API accepts. */
    private fun toApiDate(calendar: Calendar): String = buildString {
        append(calendar.get(Calendar.YEAR))
        append('-')
        append((calendar.get(Calendar.MONTH) + 1).toString().padStart(2, '0'))
        append('-')
        append(calendar.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0'))
    }

    /** Identifies this gallery in [app.yandemobile.client.core.data.GallerySession]. */
    fun key(tags: TagQuery): String = buildString {
        append(tags.key)
        val extras = toExpressions().joinToString(" ")
        if (extras.isNotEmpty()) {
            if (isNotEmpty()) append(' ')
            append(extras)
        }
    }

    companion object {
        val Default = PostFilter()
    }
}
