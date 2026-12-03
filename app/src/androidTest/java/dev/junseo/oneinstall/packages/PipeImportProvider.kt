package dev.junseo.oneinstall.packages

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileNotFoundException

/** Never included in the app: tests fallback when a document provider supplies a non-seekable pipe. */
class PipeImportProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/vnd.android.package-archive"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply { addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) "pipe-base.apk" else null }) }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri.path != "/base.apk" || mode != "r") throw FileNotFoundException("Unknown test fixture")
        val pipe = ParcelFileDescriptor.createPipe()
        val assets = requireNotNull(context).assets
        Thread {
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { output ->
                assets.open("split-fixture/base.apk").use { it.copyTo(output) }
            } }
        }.apply { isDaemon = true; start() }
        return pipe[0]
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
