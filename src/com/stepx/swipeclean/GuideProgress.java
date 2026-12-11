package com.stepx.swipeclean;

/** Action steps advance only on their matching App event. The last step is a quick reference. */
final class GuideProgress {
    static final String CLEAN = "clean", UNDO = "undo", KEEP = "keep", LATER = "later",
            OVERVIEW = "overview", REVIEW = "review", BACK = "back", FILTER = "filter",
            FRAME = "frame", LAYOUT = "layout", NOTES = "notes";
    private static final String[] ORDER = {CLEAN, UNDO, KEEP, LATER, OVERVIEW, REVIEW, BACK, FILTER, FRAME, LAYOUT, NOTES};
    private int index;

    boolean observe(String action) {
        if (complete() || !ORDER[index].equals(action)) return false;
        return skip();
    }

    boolean skip() {
        if (complete()) return false;
        index++;
        return true;
    }

    String step() { return complete() ? "" : ORDER[index]; }
    int index() { return index; }
    int size() { return ORDER.length; }
    boolean complete() { return index >= ORDER.length; }
}
