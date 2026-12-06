package com.yeshandev.kinematv.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.model.Kind

/**
 * Shares the Continue watching row, read-only, with a home screen on the same TV.
 * Only apps signed with Kinema's own key may read it (see the permission in the
 * manifest): what you watch is private.
 */
class ContinueProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (uri.pathSegments != listOf(PATH)) return null
        val app = context?.applicationContext as? KinemaApp ?: return null
        // A query can arrive while the process is still starting.
        if (!app.ready.await(5, java.util.concurrent.TimeUnit.SECONDS)) return null
        val cursor = MatrixCursor(COLUMNS)
        for (row in app.library.state.value.continueRows()) {
            cursor.addRow(
                arrayOf<Any?>(
                    row.title.id,
                    if (row.title.kind == Kind.Series) "series" else "movie",
                    row.title.name,
                    row.title.year,
                    row.title.poster,
                    row.backdrop,
                    row.season,
                    row.episode,
                    row.positionMs,
                    row.durationMs,
                    row.updatedAt,
                    row.link,
                ),
            )
        }
        context?.contentResolver?.let { cursor.setNotificationUri(it, uri) }
        return cursor
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read-only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")

    companion object {
        const val AUTHORITY = "com.yeshandev.kinematv.continue"
        const val PATH = "items"
        val URI: Uri = Uri.parse("content://$AUTHORITY/$PATH")
        val COLUMNS = arrayOf(
            "id", "kind", "title", "year", "poster", "backdrop",
            "season", "episode", "position_ms", "duration_ms", "updated_at", "link",
        )
    }
}
