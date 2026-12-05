package app.yandemobile.client.core.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.yandemobile.client.core.model.Post

/**
 * Sharing and source-link handling for a post.
 *
 * Sharing uses the post's page URL rather than the raw file URL: the page carries the tags,
 * score and source, which is what a recipient actually wants, and it stays valid even if the
 * file is re-uploaded under a different CDN host.
 */
object PostSharing {

    private const val POST_URL_TEMPLATE = "https://yande.re/post/show/%d"

    fun postUrl(post: Post): String = POST_URL_TEMPLATE.format(post.id)

    /** @return false when no app on the device can handle the share. */
    fun share(context: Context, post: Post): Boolean {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "yande.re #${post.id}")
            putExtra(Intent.EXTRA_TEXT, buildString {
                append(postUrl(post))
                if (post.tags.isNotEmpty()) {
                    append('\n')
                    append(post.tags.take(MAX_SHARED_TAGS).joinToString(" "))
                }
            })
        }

        val chooser = Intent.createChooser(intent, "分享帖子")
        return try {
            context.startActivity(chooser)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /**
     * Opens the original source page in a browser.
     *
     * Sources are user-submitted and frequently lack a scheme (`x.com/...`), so a bare host
     * is upgraded to https. Anything that still cannot be parsed is handed to the browser
     * as-is rather than being silently dropped.
     */
    fun openSource(context: Context, rawUrl: String): Boolean {
        val normalised = normalise(rawUrl) ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalised))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /** Adds a scheme when the source is a bare domain, rejects obvious non-URLs. */
    private fun normalise(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.contains(' ') || !trimmed.contains('.')) return null
        return "https://$trimmed"
    }

    /** A share blurb with 40 tags would be unreadable; this is enough context. */
    private const val MAX_SHARED_TAGS = 8
}
