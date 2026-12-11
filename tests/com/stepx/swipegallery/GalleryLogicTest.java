package com.stepx.swipegallery;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class GalleryLogicTest {
    private static int checks;
    private static void eq(Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
    public static void main(String[] args) {
        LocalDate first = LocalDate.of(2026, 12, 11), second = first.minusDays(2), third = first.minusDays(8);
        List<GalleryLogic.Row> rows = GalleryLogic.rows(
                Arrays.asList(first, first, first, first, second, third, third), 3);
        eq(7, rows.size());
        eq(0, rows.get(0).first);
        eq(true, rows.get(0).isHeader());
        eq(3, rows.get(1).count);
        eq(3, rows.get(2).first);
        eq(1, rows.get(2).count);
        eq(second, rows.get(3).day);
        eq(4, rows.get(4).first);
        eq(2, rows.get(6).count);
        eq(0, GalleryLogic.jumpRow(rows, first.plusDays(20)));
        eq(0, GalleryLogic.jumpRow(rows, first));
        eq(3, GalleryLogic.jumpRow(rows, first.minusDays(1)));
        eq(3, GalleryLogic.jumpRow(rows, second));
        eq(5, GalleryLogic.jumpRow(rows, third.minusDays(50)));
        eq(-1, GalleryLogic.jumpRow(Collections.emptyList(), first));
        eq(0, GalleryLogic.rows(Collections.emptyList(), 3).size());
        long nearMidnight = Instant.parse("2026-12-10T23:58:00Z").toEpochMilli();
        eq(first, GalleryLogic.day(nearMidnight, ZoneId.of("Asia/Shanghai")));
        eq(first.minusDays(1), GalleryLogic.day(nearMidnight, ZoneId.of("UTC")));
        eq(-1, GalleryLogic.neighbor(0, -1, 3));
        eq(1, GalleryLogic.neighbor(0, 1, 3));
        eq(1, GalleryLogic.neighbor(2, -1, 3));
        eq(-1, GalleryLogic.neighbor(2, 1, 3));
        eq(-1, GalleryLogic.neighbor(-1, 1, 3));
        eq(false, GalleryLogic.pinchReturns(.94f));
        eq(true, GalleryLogic.pinchReturns(.82f));
        eq(true, GalleryLogic.horizontalCommit(-100, 0, 400, 8, 850));
        eq(false, GalleryLogic.horizontalCommit(32, -1000, 400, 8, 850));
        eq(true, GalleryLogic.horizontalCommit(32, 1000, 400, 8, 850));
        eq(false, GalleryLogic.horizontalCommit(10, 1000, 400, 8, 850));
        eq(false, GalleryLogic.trashCommit(95, 950, 8, 88, 900));
        eq(true, GalleryLogic.trashCommit(-95, 0, 8, 88, 900));
        eq(true, GalleryLogic.trashCommit(-24, -1000, 8, 88, 900));
        eq(false, GalleryLogic.trashCommit(-24, -500, 8, 88, 900));
        eq(1, GalleryLogic.nextAfterRemoval(1, 3));
        eq(1, GalleryLogic.nextAfterRemoval(2, 2));
        eq(-1, GalleryLogic.nextAfterRemoval(0, 0));
        eq(1, GalleryLogic.nextVisitCount(0));
        eq(3, GalleryLogic.nextVisitCount(2));
        eq(Integer.MAX_VALUE, GalleryLogic.nextVisitCount(Integer.MAX_VALUE));
        eq(0, GalleryLogic.greenAlpha(0));
        eq(true, GalleryLogic.greenAlpha(1) < GalleryLogic.greenAlpha(2));
        eq(true, GalleryLogic.greenAlpha(2) < GalleryLogic.greenAlpha(8));
        eq(true, GalleryLogic.greenAlpha(Integer.MAX_VALUE) < 69);
        eq("今天", GalleryLogic.dayTitle(first, first));
        eq("昨天", GalleryLogic.dayTitle(first.minusDays(1), first));
        eq("12月9日", GalleryLogic.dayTitle(second, first));
        eq("2025年12月11日", GalleryLogic.dayTitle(first.minusYears(1), first));
        TrashBatch batch = new TrashBatch();
        eq(true, batch.mark("photo-a"));
        eq(true, batch.mark("video-b"));
        eq(true, batch.mark("photo-a"));
        eq(2, batch.size());
        java.util.Set<String> pending = batch.snapshot();
        // Merely snapshotting/submitting must not consume marks if the user cancels.
        eq(true, batch.contains("photo-a"));
        eq(true, TrashBatch.matches(pending, Arrays.asList("video-b", "photo-a")));
        eq(false, TrashBatch.matches(pending, java.util.Collections.singletonList("photo-a")));
        eq(false, TrashBatch.matches(pending, Arrays.asList("photo-a", "photo-a")));
        eq(false, TrashBatch.matches(pending, Arrays.asList("photo-a", "different-photo")));
        TrashBatch restored = new TrashBatch();
        restored.restore(pending);
        eq(pending, restored.snapshot());
        restored.remove(Collections.singleton("photo-a"));
        eq(Collections.singleton("video-b"), restored.snapshot());
        eq(2, pending.size());
        restored.remove(pending);
        eq(0, restored.size());
        for (int i = 0; i < 500; i++) restored.mark("item-" + i);
        eq(500, restored.size());
        eq(false, restored.mark("one-too-many"));
        eq(true, restored.mark("item-1"));
        int[] starts = GalleryLogic.sectionStarts(rows);
        eq("[0, 3, 5]", Arrays.toString(starts));
        eq(0, GalleryLogic.startOfSection(starts, -1));
        eq(3, GalleryLogic.startOfSection(starts, 1));
        eq(5, GalleryLogic.startOfSection(starts, 10000));
        eq(0, GalleryLogic.startOfSection(new int[0], 5));
        eq(0, GalleryLogic.sectionAt(starts, 2));
        eq(1, GalleryLogic.sectionAt(starts, 3));
        eq(1, GalleryLogic.sectionAt(starts, 4));
        eq(2, GalleryLogic.sectionAt(starts, 6));
        eq(0, GalleryLogic.sectionAt(new int[0], 0));
        System.out.println("GalleryLogic: " + checks + " checks passed");
    }
}
