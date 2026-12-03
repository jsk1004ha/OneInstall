package dev.junseo.oneinstall.packages;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.Closeable;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Instrumentation-only fixture provider. Its separate test-APK process cannot use the
 * target app's Kotlin runtime, so this class deliberately depends only on Android and Java.
 */
public final class PipeImportProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        String[] columns = projection != null ? projection
                : new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE };
        Object[] row = new Object[columns.length];
        for (int index = 0; index < columns.length; index++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[index])) row[index] = "pipe-base.apk";
        }
        MatrixCursor cursor = new MatrixCursor(columns);
        cursor.addRow(row);
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"/base.apk".equals(uri.getPath()) || !"r".equals(mode) || getContext() == null) {
            throw new FileNotFoundException("Unknown test fixture");
        }
        final ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createPipe();
        } catch (IOException failure) {
            throw fileFailure(failure);
        }
        final AssetManager assets = getContext().getAssets();
        try {
            Thread writer = new Thread(new Runnable() {
                @Override public void run() {
                    try (OutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);
                         InputStream input = assets.open("split-fixture/base.apk")) {
                        byte[] buffer = new byte[8 * 1024];
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            if (count > 0) output.write(buffer, 0, count);
                        }
                    } catch (Exception ignored) {
                        // The seekability probe intentionally closes its first read end early.
                        closeQuietly(pipe[0]);
                        closeQuietly(pipe[1]);
                    }
                }
            }, "oneinstall-fixture-pipe");
            writer.setDaemon(true);
            writer.start();
            return pipe[0];
        } catch (Throwable failure) {
            closeQuietly(pipe[0]);
            closeQuietly(pipe[1]);
            if (failure instanceof Error) throw (Error) failure;
            throw fileFailure(failure);
        }
    }

    private static FileNotFoundException fileFailure(Throwable cause) {
        FileNotFoundException failure = new FileNotFoundException("Unable to open test fixture pipe");
        failure.initCause(cause);
        return failure;
    }

    private static void closeQuietly(Closeable value) {
        try { value.close(); } catch (IOException ignored) { }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection,
                                String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
