package app.yandemobile.client.core.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/**
 * Copies a tag name to the system clipboard.
 *
 * On Android 13+ the system shows its own "copied" confirmation, so a caller that also
 * shows a snackbar will double up. That is accepted rather than special-cased: the platform
 * banner is easy to miss, and a silent failure (clipboard unavailable) would be worse.
 */
fun copyTagToClipboard(context: Context, tag: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return
    manager.setPrimaryClip(ClipData.newPlainText("tag", tag))
}
