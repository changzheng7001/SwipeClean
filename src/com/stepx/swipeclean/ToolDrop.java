package com.stepx.swipeclean;

import java.util.List;

/** Maps a finger to a visual row and insertion boundary, excluding the button being moved. */
final class ToolDrop {
    static final class Row {
        final float top, bottom, right;
        final List<String> keys;
        final float[] lefts, centers;
        Row(float top, float bottom, float right, List<String> keys, float[] lefts, float[] centers) {
            this.top = top; this.bottom = bottom; this.right = right;
            this.keys = keys; this.lefts = lefts; this.centers = centers;
        }
    }

    static final class Slot {
        final String before;
        final float x, top, bottom;
        Slot(String before, float x, float top, float bottom) {
            this.before = before; this.x = x; this.top = top; this.bottom = bottom;
        }
    }

    static Slot at(List<Row> rows, String moving, float x, float y) {
        int at = 0;
        while (at + 1 < rows.size() && y >= (rows.get(at).bottom + rows.get(at + 1).top) / 2f) at++;
        Row row = rows.get(at);
        for (int i = 0; i < row.keys.size(); i++) {
            String key = row.keys.get(i);
            if (!key.equals(moving) && x < row.centers[i]) {
                return new Slot(key, row.lefts[i], row.top, row.bottom);
            }
        }
        for (int r = at + 1; r < rows.size(); r++) {
            for (String key : rows.get(r).keys) {
                if (!key.equals(moving)) return new Slot(key, row.right, row.top, row.bottom);
            }
        }
        return new Slot(null, row.right, row.top, row.bottom);
    }
}
