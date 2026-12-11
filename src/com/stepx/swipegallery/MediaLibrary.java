package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.provider.MediaStore;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

final class MediaLibrary extends SQLiteOpenHelper {
    static final class Item {
        final Uri uri;
        final long time;
        final long added;
        final long duration;
        final boolean video;
        final LocalDate day;
        final String key;

        Item(Uri uri, long time, long added, long duration, boolean video, ZoneId zone) {
            this.uri = uri;
            this.time = time;
            this.added = added;
            this.duration = duration;
            this.video = video;
            day = GalleryLogic.day(time, zone);
            key = uri + "@" + added;
        }
    }

    private static final String ID = MediaStore.MediaColumns._ID;
    private static final String TAKEN = MediaStore.MediaColumns.DATE_TAKEN;
    private static final String ADDED = MediaStore.MediaColumns.DATE_ADDED;
    private static final String MODIFIED = MediaStore.MediaColumns.DATE_MODIFIED;
    private static final String VOLUME = MediaStore.MediaColumns.VOLUME_NAME;
    private static final String DURATION = MediaStore.Video.Media.DURATION;
    private final ContentResolver resolver;

    MediaLibrary(Context context) {
        super(context.getApplicationContext(), "visits.db", null, 1);
        appContext = context.getApplicationContext();
        resolver = appContext.getContentResolver();
    }

    static final class Scan {
        final List<Item> items;
        final boolean complete;
        Scan(List<Item> items, boolean complete) { this.items = items; this.complete = complete; }
    }

    private final Context appContext;
    Set<String> availableVolumes() {
        try { return MediaStore.getExternalVolumeNames(appContext); }
        catch (RuntimeException e) { return Collections.emptySet(); }
    }

    List<Item> scan() {
        return scanState().items;
    }

    Scan scanState() {
        ArrayList<Item> result = new ArrayList<>();
        ZoneId zone = ZoneId.systemDefault();
        boolean photos = query(false, zone, result);
        boolean videos = query(true, zone, result);
        result.sort(Comparator.comparingLong((Item it) -> it.time).reversed()
                .thenComparing(Comparator.comparingLong((Item it) -> it.added).reversed())
                .thenComparing(it -> it.key));
        return new Scan(result, photos && videos);
    }

    private static Uri collection(boolean video, String volume) {
        return video ? MediaStore.Video.Media.getContentUri(volume)
                : MediaStore.Images.Media.getContentUri(volume);
    }

    private boolean query(boolean video, ZoneId zone, List<Item> output) {
        String[] columns = video ? new String[]{ID, TAKEN, ADDED, MODIFIED, VOLUME, DURATION}
                : new String[]{ID, TAKEN, ADDED, MODIFIED, VOLUME};
        Uri aggregate = collection(video, MediaStore.VOLUME_EXTERNAL);
        try (Cursor c = resolver.query(aggregate, columns, null, null, null)) {
            if (c == null) return false;
            while (c.moveToNext()) {
                long added = c.getLong(2);
                long time = c.getLong(1);
                if (time <= 0) time = 1000L * (added > 0 ? added : c.getLong(3));
                String volume = c.getString(4);
                if (volume == null || volume.isEmpty()) continue;
                Uri uri = ContentUris.withAppendedId(collection(video, volume), c.getLong(0));
                output.add(new Item(uri, time, added, video ? c.getLong(5) : 0L, video, zone));
            }
            return true;
        } catch (SecurityException ignored) {
            // Photos and videos may have been granted independently.
            return false;
        }
    }

    Map<String, Integer> visits() {
        HashMap<String, Integer> result = new HashMap<>();
        try (Cursor cursor = getReadableDatabase().query("visits", new String[]{"item", "opens"},
                null, null, null, null, null)) {
            while (cursor.moveToNext()) result.put(cursor.getString(0), cursor.getInt(1));
        }
        return result;
    }

    void clearVisits() {
        getWritableDatabase().delete("visits", null, null);
    }

    void record(String key) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("INSERT OR IGNORE INTO visits(item, opens) VALUES(?, 0)", new Object[]{key});
            db.execSQL("UPDATE visits SET opens = opens + 1 WHERE item = ? AND opens < 2147483647",
                    new Object[]{key});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE visits(item TEXT PRIMARY KEY NOT NULL, opens INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unknown database upgrade");
    }
}
