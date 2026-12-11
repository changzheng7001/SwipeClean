package com.stepx.swipeclean;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** MediaStore access is read-only here. Invoke query on a worker thread. */
final class MediaRepository {
    static final class Item {
        final Uri uri;
        final long added, bytes;
        final boolean shot;
        final int year, month, day;
        final String name, key;

        Item(Uri uri, long added, long imported, long bytes, String name, String path) {
            this.uri = uri;
            this.added = added;
            this.bytes = bytes;
            this.name = name == null || name.isEmpty() ? "未命名图片" : name;
            key = uri + "|" + imported + "|" + bytes;
            String lower = ((path == null ? "" : path) + "/" + this.name).toLowerCase(Locale.ROOT);
            shot = lower.contains("screenshot") || lower.contains("截屏")
                    || lower.contains("screencap") || lower.contains("截图");
            LocalDate date = Instant.ofEpochSecond(added).atZone(ZoneId.systemDefault()).toLocalDate();
            year = date.getYear();
            month = date.getMonthValue();
            day = date.getDayOfMonth();
        }
    }

    static final Comparator<Item> NEWEST_FIRST = (a, b) ->
            PhotoOrder.newestFirst(a.added, a.uri.toString(), b.added, b.uri.toString());

    private final ContentResolver resolver;

    MediaRepository(ContentResolver resolver) { this.resolver = resolver; }

    List<Item> query() {
        boolean scoped = Build.VERSION.SDK_INT >= 29;
        Uri collection = scoped ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String pathColumn = scoped ? MediaStore.MediaColumns.RELATIVE_PATH : MediaStore.Images.Media.BUCKET_DISPLAY_NAME;
        String[] projection = {
                MediaStore.Images.Media._ID, MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.Images.Media.DATE_TAKEN, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DISPLAY_NAME, pathColumn,
                scoped ? MediaStore.MediaColumns.VOLUME_NAME : MediaStore.Images.Media._ID
        };
        List<Item> items = new ArrayList<>();
        try (Cursor c = resolver.query(collection, projection, null, null, null)) {
            if (c == null) throw new IllegalStateException("MediaStore did not return a cursor");
            while (c.moveToNext()) {
                long imported = c.getLong(1);
                long takenMs = c.getLong(2);
                String volume = scoped ? c.getString(6) : null;
                Uri base = volume != null ? MediaStore.Images.Media.getContentUri(volume) : collection;
                items.add(new Item(ContentUris.withAppendedId(base, c.getLong(0)),
                        takenMs > 0 ? takenMs / 1000 : imported, imported, c.getLong(3),
                        c.getString(4), c.getString(5)));
            }
        }
        items.sort(NEWEST_FIRST);
        return items;
    }
}
