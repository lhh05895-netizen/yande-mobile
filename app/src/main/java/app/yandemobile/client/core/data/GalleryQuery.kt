package app.yandemobile.client.core.data

import app.yandemobile.client.core.model.PostFilter
import app.yandemobile.client.core.model.TagQuery
import java.util.Calendar

/**
 * Builds the `tags` string sent to yande.re.
 *
 * Extracted from the ViewModel so the composition rules can be tested without a database, a
 * network or an Android runtime — this is the one place where a wrong order or a missing
 * separator silently changes what the user sees.
 *
 * The parts, in order:
 * 1. **Rating gate** — a hard constraint; no other term may override it.
 * 2. **User tags** — the actual search.
 * 3. **Blacklist** — `-tag` for each blocked tag. Sent to the server rather than filtered
 *    afterwards, because a page of 40 with blocked content removed might leave only a
 *    handful, and the user would scroll through pages to fill one screen.
 * 4. **Sheet filters** — orientation, score, date window, sort.
 */
object GalleryQuery {

    fun build(
        contentFilter: ContentFilter,
        query: TagQuery,
        blockedTags: List<String>,
        filter: PostFilter,
        now: Calendar = Calendar.getInstance(),
    ): String? {
        val parts = buildList {
            when (contentFilter) {
                ContentFilter.SAFE -> add("rating:safe")
                // The API has no union operator for ratings, so the middle option is
                // expressed by excluding the one rating the user did not opt into.
                ContentFilter.SAFE_AND_QUESTIONABLE -> add("-rating:explicit")
                ContentFilter.ALL -> Unit
                // The exact inverse of SAFE. Expressed as a negation for the same reason:
                // `rating:q rating:e` would require a post to be both at once.
                ContentFilter.QUESTIONABLE_AND_EXPLICIT -> add("-rating:safe")
            }

            query.expression?.let(::add)

            BlacklistRepository.negativeExpression(blockedTags)
                .takeIf { it.isNotEmpty() }
                ?.let(::add)

            addAll(filter.toExpressions(now))
        }

        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}
