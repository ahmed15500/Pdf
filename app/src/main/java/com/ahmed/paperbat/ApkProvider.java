package com.ahmed.paperbat;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

public class ApkProvider extends ContentProvider {
    @Override
    public boolean onCreate() {
        return true;
    }

    private boolean matches(Uri uri) {
        return ("/" + AppUpdates.APK).equals(uri.getPath());
    }

    @Override
    public Cursor query(Uri uri, String[] fields, String selection, String[] args, String order) {
        if (!matches(uri)) {
            return null;
        }
        String[] columns = fields != null ? fields
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        File apk = new File(getContext().getCacheDir(), AppUpdates.APK);
        for (String column : columns) {
            switch (column) {
                case OpenableColumns.DISPLAY_NAME:
                    row.add(AppUpdates.APK);
                    break;
                case OpenableColumns.SIZE:
                    row.add(apk.length());
                    break;
                default:
                    row.add(null);
            }
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return matches(uri) ? "application/vnd.android.package-archive" : null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!matches(uri) || !"r".equals(mode)) {
            throw new FileNotFoundException();
        }
        return ParcelFileDescriptor.open(new File(getContext().getCacheDir(), AppUpdates.APK),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
