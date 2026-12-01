package app.foodlife;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;

public final class DailyReportShareProvider extends ContentProvider {
    private static final String FOLDER = "daily-report-shares";

    static Uri save(Context context, LocalDate date, Bitmap image) throws IOException {
        File folder = new File(context.getCacheDir(), FOLDER);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create report folder");
        File[] previous = folder.listFiles();
        if (previous != null) {
            long cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
            for (File old : previous) if (old.lastModified() < cutoff) old.delete();
        }
        File file = new File(folder, "FoodLife-" + date + "-" + UUID.randomUUID() + ".png");
        try (FileOutputStream output = new FileOutputStream(file)) {
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("Cannot encode report");
        } catch (IOException | RuntimeException failure) {
            file.delete();
            throw failure;
        }
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".daily-report")
                .appendPath(file.getName()).build();
    }

    private File file(Uri uri) {
        String name = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1 || name == null
                || !name.matches("FoodLife-[0-9]{4}-[0-9]{2}-[0-9]{2}-[a-f0-9-]{36}\\.png")) {
            throw new IllegalArgumentException("Invalid report URI");
        }
        return new File(new File(getContext().getCacheDir(), FOLDER), name);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "image/png"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Reports are read-only");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] columns, String filter, String[] args, String order) {
        File report = file(uri);
        String[] fields = columns == null ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : columns;
        MatrixCursor cursor = new MatrixCursor(fields);
        if (!report.isFile()) return cursor;
        Object[] values = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(fields[i])) values[i] = report.getName().substring(0, 19) + ".png";
            if (OpenableColumns.SIZE.equals(fields[i])) values[i] = report.length();
        }
        cursor.addRow(values);
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String filter, String[] args) {
        throw new UnsupportedOperationException();
    }
    @Override public int delete(Uri uri, String filter, String[] args) { throw new UnsupportedOperationException(); }
}
