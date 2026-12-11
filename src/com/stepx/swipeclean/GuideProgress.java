package com.stepx.swipeclean;

/** Coach advances only on the next successful real action. */
final class GuideProgress {
    static final String CLEAN = "clean", UNDO = "undo", KEEP = "keep", LATER = "later",
            OVERVIEW = "overview", BACK = "back";
    private static final String[] ORDER = {CLEAN, UNDO, KEEP, LATER, OVERVIEW, BACK};
    private int index;

    boolean observe(String action) {
        if (complete() || !ORDER[index].equals(action)) return false;
        index++;
        return true;
    }

    int index() { return index; }
    int size() { return ORDER.length; }
    boolean complete() { return index >= ORDER.length; }
}
