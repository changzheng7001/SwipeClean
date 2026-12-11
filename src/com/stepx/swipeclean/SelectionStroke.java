package com.stepx.swipeclean;

import java.util.HashSet;
import java.util.Set;

/** A drag is one paint operation: add or remove, never toggle twice over the same cell. */
final class SelectionStroke {
    private final Set<Integer> selected;
    private final Set<Integer> touched = new HashSet<>();
    private final Set<Integer> before;
    private final boolean adding;

    SelectionStroke(Set<Integer> selected, int first) {
        this.selected = selected;
        before = new HashSet<>(selected);
        adding = !selected.contains(first);
    }

    boolean visit(int date) {
        if (!touched.add(date)) return false;
        return adding ? selected.add(date) : selected.remove(date);
    }

    void cancel() {
        selected.clear();
        selected.addAll(before);
    }
}
