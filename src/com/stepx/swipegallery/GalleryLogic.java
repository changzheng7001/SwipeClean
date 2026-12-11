package com.stepx.swipegallery;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

final class GalleryLogic {
    private GalleryLogic() {}
    static final class Row {
        final LocalDate day;
        final int first;
        final int count;
        Row(LocalDate day, int first, int count) {
            this.day = day;
            this.first = first;
            this.count = count;
        }
        boolean isHeader() { return count == 0; }
    }

    static LocalDate day(long millis, ZoneId zone) {
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate();
    }

    static List<Row> rows(List<LocalDate> sortedDates, int columns) {
        if (columns <= 0) throw new IllegalArgumentException("columns");
        List<Row> result = new ArrayList<>();
        for (int start = 0; start < sortedDates.size();) {
            LocalDate day = sortedDates.get(start);
            int end = start + 1;
            while (end < sortedDates.size() && day.equals(sortedDates.get(end))) end++;
            result.add(new Row(day, start, 0));
            for (int first = start; first < end;) {
                int count = Math.min(columns, end - first);
                result.add(new Row(day, first, count));
                first += count;
            }
            start = end;
        }
        return result;
    }

    // Exact day if present; otherwise select the next older group, or the oldest.
    static int jumpRow(List<Row> rows, LocalDate requested) {
        int last = -1;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.isHeader()) {
                last = i;
                if (!row.day.isAfter(requested)) return i;
            }
        }
        return last;
    }

    static int neighbor(int index, int step, int count) {
        int next = index + step;
        return index < 0 || index >= count || next < 0 || next >= count ? -1 : next;
    }

    static boolean pinchReturns(float scale) { return scale <= .83f; }

    static boolean horizontalCommit(float displacement, float velocity, int width,
                                    int slop, float minFling) {
        return width > 0 && (Math.abs(displacement) > width * .22f
                || (Math.signum(velocity) == Math.signum(displacement)
                && Math.abs(velocity) > minFling && Math.abs(displacement) > slop * 2));
    }

    static boolean trashCommit(float displacement, float velocity, int slop,
                               float dragThreshold, float flingThreshold) {
        return displacement < -dragThreshold || (velocity < -flingThreshold && displacement < -slop * 2);
    }

    static int nextAfterRemoval(int index, int newSize) {
        return newSize == 0 ? -1 : Math.max(0, Math.min(index, newSize - 1));
    }

    static int nextVisitCount(int count) {
        return count >= Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.max(0, count) + 1;
    }

    static String dayTitle(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "今天";
        if (day.equals(today.minusDays(1))) return "昨天";
        return (day.getYear() == today.getYear() ? "" : day.getYear() + "年")
                + day.getMonthValue() + "月" + day.getDayOfMonth() + "日";
    }

    static int greenAlpha(int count) {
        if (count <= 0) return 0;
        return 6 + (int) (62 * (1 - Math.exp(-.25 * count)));
    }
}
