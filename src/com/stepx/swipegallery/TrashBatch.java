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

    static boolean matches(Set<String> requested, Collection<String> found) {
        return !requested.isEmpty() && requested.size() == found.size()
                && requested.equals(new LinkedHashSet<>(found));
    }
}
