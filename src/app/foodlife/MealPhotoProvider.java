package app.foodlife;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.net.Uri;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.UUID;

public final class MealPhotoProvider extends ContentProvider {
    private static final String AUTHORITY = "app.foodlife.android.meal-photo";

    static Uri newCapture(android.content.Context context) {
        File folder = new File(context.getCacheDir(), "meal-captures");
        if (!folder.exists() && !folder.mkdirs()) {
            throw new IllegalStateException("Cannot create camera directory");
        }
        File[] old = folder.listFiles();
        long cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
        if (old != null) {
            for (File file : old) {
                if (file.lastModified() < cutoff) file.delete();
            }
        }
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(UUID.randomUUID() + ".jpg").build();
    }

    static boolean isCapture(Uri uri) {
        return uri != null && AUTHORITY.equals(uri.getAuthority());
    }

    private File file(Uri uri) {
        String name = uri.getLastPathSegment();
        if (!isCapture(uri) || uri.getPathSegments().size() != 1 || name == null
                || !name.matches("[a-f0-9-]{36}\\.jpg")) {
            throw new IllegalArgumentException("Invalid camera URI");
        }
        return new File(new File(getContext().getCacheDir(), "meal-captures"), name);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "image/jpeg"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode));
    }

    @Override public Cursor query(Uri uri, String[] columns, String filter, String[] args, String order) {
        File path = file(uri);
        String[] fields = columns == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : columns;
        MatrixCursor cursor = new MatrixCursor(fields);
        Object[] row = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(fields[i])) row[i] = path.getName();
            if (OpenableColumns.SIZE.equals(fields[i])) row[i] = path.length();
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override public int delete(Uri uri, String filter, String[] args) { return file(uri).delete() ? 1 : 0; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String filter, String[] args) {
        throw new UnsupportedOperationException();
    }
}
