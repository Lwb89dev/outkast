package net.primal.android.navigation

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import net.primal.core.utils.getOrElse
import net.primal.core.utils.runCatching

private const val NAVIGATION_EXTRA_PREFIX = "android-support-nav:controller:"
private const val NAVIGATION_ROUTE_SCHEME = "android-app"

/**
 * The main activity is exported, so any app on the device can start it with any intent. This removes
 * the parts that would let that app steer the UI or borrow this app's access to its own files:
 *
 * - androidx Navigation obeys `android-support-nav:controller:*` extras, and gives destinations an
 *   `android-app://androidx.navigation/<route>` link. Either one opens an arbitrary screen with
 *   arbitrary arguments, including the editor with files already attached. This app's own intents use
 *   neither.
 * - a file shared into the editor is uploaded as soon as the editor opens. A `file://` URI, or a
 *   `content://` one served by this app, would make it publish its own private files for whoever sent
 *   the intent. Only content served by someone else can be shared in.
 *
 * Changes the intent in place, and has to run before anything else reads it.
 */
fun Intent.sanitizeAsExternal(isOwnAuthority: (String) -> Boolean) {
    removeNavigationCommands()
    if (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) {
        keepOnlyForeignStreams(isOwnAuthority)
    }
}

/** Whether the content provider answering for [authority] belongs to this app. */
fun Context.ownsContentAuthority(authority: String): Boolean =
    authority.startsWith("$packageName.") ||
        packageManager.resolveContentProvider(authority, 0)?.packageName == packageName

private fun Intent.removeNavigationCommands() {
    // setData() would also clear the MIME type, which a share needs.
    if (data?.scheme.equals(NAVIGATION_ROUTE_SCHEME, ignoreCase = true)) setDataAndType(null, type)

    val keys = runCatching { extras?.keySet()?.toList() }.getOrElse {
        // Extras that cannot even be listed are not ones this app can use.
        replaceExtras(null as Bundle?)
        null
    }
    keys.orEmpty()
        .filter { it.startsWith(NAVIGATION_EXTRA_PREFIX) }
        .forEach(::removeExtra)
}

private fun Intent.keepOnlyForeignStreams(isOwnAuthority: (String) -> Boolean) {
    // Read untyped: the sender chooses what is in there, and a wrong type must not crash.
    @Suppress("DEPRECATION")
    val offered = when (val extra = runCatching { extras?.get(Intent.EXTRA_STREAM) }.getOrNull()) {
        is Uri -> listOf(extra)
        is List<*> -> extra.filterIsInstance<Uri>()
        else -> emptyList()
    }
    val allowed = offered.filter { it.isForeignContent(isOwnAuthority) }

    removeExtra(Intent.EXTRA_STREAM)
    when {
        allowed.isEmpty() -> Unit
        action == Intent.ACTION_SEND -> putExtra(Intent.EXTRA_STREAM, allowed.first())
        else -> putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(allowed))
    }
}

private fun Uri.isForeignContent(isOwnAuthority: (String) -> Boolean): Boolean {
    if (scheme != ContentResolver.SCHEME_CONTENT) return false
    // `content://0@authority/...` addresses the same provider as `content://authority/...`.
    val provider = authority?.substringAfterLast('@')
    return !provider.isNullOrEmpty() && !isOwnAuthority(provider)
}
