package com.stepx.swipegallery;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/** Local marks are not file operations. Remove submitted marks only on system success. */
final class TrashBatch {
    private static final int LIMIT = 500;
    private final Set<String> marks = new LinkedHashSet<>();

    int size() { return marks.size(); }
    boolean contains(String key) { return marks.contains(key); }
    boolean mark(String key) {
        if (key == null || key.isEmpty() || (!contains(key) && size() >= LIMIT)) return false;
        marks.add(key);
        return true;
    }
    void restore(Collection<String> stored) {
        marks.clear();
        for (String key : stored) mark(key);
    }
    Set<String> snapshot() { return new LinkedHashSet<>(marks); }
    void remove(Collection<String> keys) { marks.removeAll(keys); }

    /** Absence is authoritative only for covered volumes after a complete library scan. */
    boolean pruneMissing(Set<String> live, Set<String> coveredVolumes, Set<String> checked) {
        return marks.removeIf(key -> checked.contains(key) && !live.contains(key)
                && coveredVolumes.contains(mediaVolume(key)));
    }

    private static String mediaVolume(String key) {
        String prefix = "content://media/";
        if (!key.startsWith(prefix)) return "";
        int end = key.indexOf('/', prefix.length());
        if (end < 0) return "";
        if (!key.startsWith("/images/media/", end) && !key.startsWith("/video/media/", end)) return "";
        return key.substring(prefix.length(), end);
    }

    static boolean matches(Set<String> requested, Collection<String> found) {
        return !requested.isEmpty() && requested.size() == found.size()
                && requested.equals(new LinkedHashSet<>(found));
    }
}
