package com.stepx.swipeclean;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Independent toolbar layout model, shared by touch drag, accessible moves and persistence. */
final class ChromeLayout {
    static final int TOP = 0, BOTTOM = 1, HIDDEN = 2;
    static final String UNDO = "undo", FILTER = "filter", FRAME = "frame", SETTINGS = "settings",
            BOARD = "board", REVIEW = "review";
    private static final List<String> KNOWN = Arrays.asList(UNDO, FILTER, FRAME, SETTINGS, BOARD, REVIEW);
    private final List<List<String>> zones = Arrays.asList(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());

    ChromeLayout(String saved) {
        if (saved == null || saved.isEmpty()) saved = "undo,filter,frame,settings::board,review";
        String[] parts = saved.split(":", -1);
        Set<String> used = new HashSet<>();
        for (int z = 0; z < Math.min(parts.length, zones.size()); z++) {
            for (String key : parts[z].split(",")) {
                if (KNOWN.contains(key) && (z != HIDDEN || !SETTINGS.equals(key)) && used.add(key)) zones.get(z).add(key);
            }
        }
        for (String key : KNOWN) {
            if (!used.contains(key)) zones.get(SETTINGS.equals(key) ? TOP : HIDDEN).add(key);
        }
    }

    List<String> row(int z) { return new ArrayList<>(zones.get(z)); }

    void move(String key, int zone, String before) {
        if (!KNOWN.contains(key) || zone < TOP || zone > HIDDEN
                || (zone == HIDDEN && SETTINGS.equals(key)) || key.equals(before)) return;
        for (List<String> keys : zones) keys.remove(key);
        List<String> target = zones.get(zone);
        int index = target.indexOf(before);
        target.add(index < 0 ? target.size() : index, key);
    }

    int zone(String key) {
        for (int i = 0; i < zones.size(); i++) if (zones.get(i).contains(key)) return i;
        return HIDDEN;
    }

    String save() {
        return String.join(",", zones.get(TOP)) + ":" + String.join(",", zones.get(BOTTOM))
                + ":" + String.join(",", zones.get(HIDDEN));
    }

    static String label(String key) {
        switch (key) {
            case UNDO: return "撤回";
            case FILTER: return "进度/筛选";
            case FRAME: return "取景框";
            case SETTINGS: return "设置";
            case BOARD: return "总览";
            case REVIEW: return "复核";
            default: return key;
        }
    }
}
