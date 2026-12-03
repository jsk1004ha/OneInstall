package dev.junseo.oneinstall.packages

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/** The descriptor belongs to this import only. It is never retained by PreparedPackage. */
internal class SeekableImportSource private constructor(val file: File, private val descriptor: AssetFileDescriptor) : Closeable {
    override fun close() = descriptor.close()

    companion object {
        fun open(resolver: ContentResolver, uri: Uri): SeekableImportSource? {
            val descriptor = try { resolver.openAssetFileDescriptor(uri, "r") } catch (_: Exception) { null } ?: return null
            try {
                val parcel = descriptor.parcelFileDescriptor
                val length = parcel.statSize
                if (descriptor.startOffset != 0L || length <= 0 ||
                    descriptor.declaredLength >= 0 && descriptor.declaredLength != length) {
                    descriptor.close()
                    return null
                }
                Os.lseek(parcel.fileDescriptor, 0, OsConstants.SEEK_CUR)
                val file = File("/proc/self/fd/${parcel.fd}")
                val readable = RandomAccessFile(file, "r").use { input ->
                    input.length() == length && input.read() >= 0
                }
                if (!readable) { descriptor.close(); return null }
                return SeekableImportSource(file, descriptor)
            } catch (_: Exception) {
                runCatching { descriptor.close() }
                return null
            }
        }
    }
}
