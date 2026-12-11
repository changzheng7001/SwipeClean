package com.stepx.swipeclean;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class DeckAndCalendarTest {
    private static int checked;

    public static void main(String[] args) {
        DeckMotion m = new DeckMotion(10);
        check(m.update(-90, 3) == DeckMotion.Direction.LEFT, "left starts incoming preview");
        check(m.update(-44, 48) == DeckMotion.Direction.LEFT, "axis hysteresis around diagonal");
        check(m.update(-15, -100) == DeckMotion.Direction.UP, "turn upwards");
        check(m.update(4, 115) == DeckMotion.Direction.DOWN, "turn downwards");
        check(m.update(100, 10) == DeckMotion.Direction.RIGHT, "right is undo");
        check(m.release(-9, 2, 45) == DeckMotion.Direction.NONE, "little movement canceled");
        check(m.release(-74, 77, 45) == DeckMotion.Direction.NONE, "diagonal release canceled");
        check(m.release(-100, 7, 45) == DeckMotion.Direction.LEFT, "left commits");
        check(m.release(7, -90, 45) == DeckMotion.Direction.UP, "up commits");
        check(m.release(5, 90, 45) == DeckMotion.Direction.DOWN, "down commits");
        check(DeckMotion.incomingPull(-85, 0, 300, 600, 10) > 0f, "left pulls the upcoming card");
        check(DeckMotion.incomingPull(0, -85, 300, 600, 10) > 0f, "up softly pulls the upcoming card");
        check(DeckMotion.incomingPull(0, 85, 300, 600, 10) > 0f, "down softly pulls the upcoming card");
        check(DeckMotion.incomingPull(85, 0, 300, 600, 10) == 0f, "right reveals no neighboring card");
        check(DeckMotion.incomingPull(4, 2, 300, 600, 10) == 0f, "micro-movement is stable");
        check(DeckMotion.incomingPull(30, 120, 300, 600, 10)
                < DeckMotion.incomingPull(0, 120, 300, 600, 10), "smoothly attenuate diagonal toward undo");
        check(DeckMotion.softSettle(0f) == 0f && DeckMotion.softSettle(1f) == 1f,
                "spring has stable endpoints");
        check(DeckMotion.softSettle(.86f) > 1f && DeckMotion.softSettle(.86f) < 1.05f,
                "small bounded overshoot");

        check(PhotoPresentation.shouldFill(false, 1080, 2400, 1080, 2340), "phone portraits bleed to edges");
        check(!PhotoPresentation.shouldFill(false, 1080, 2400, 1200, 1200), "square photo stays complete");
        check(!PhotoPresentation.shouldFill(false, 1080, 2400, 1600, 900), "landscape photo stays complete");
        check(!PhotoPresentation.shouldFill(true, 1080, 2400, 1080, 2400), "explicit complete mode always wins");
        check(!PhotoPresentation.shouldFill(false, 0, 2400, 1080, 2400), "defer aspect choice before layout");

        Set<Integer> dates = new HashSet<>(Arrays.asList(2, 8));
        SelectionStroke add = new SelectionStroke(dates, 3);
        check(add.visit(3), "add first date");
        check(!add.visit(3), "crossing date twice must not unselect");
        check(!add.visit(2), "adding stroke preserves existing selection");
        check(add.visit(4), "add adjacent date");
        check(dates.equals(new HashSet<>(Arrays.asList(2, 3, 4, 8))), "add stroke");
        SelectionStroke erase = new SelectionStroke(dates, 3);
        check(erase.visit(3) && erase.visit(2) && !erase.visit(9), "erase stroke stays in erase mode");
        erase.cancel();
        check(dates.equals(new HashSet<>(Arrays.asList(2, 3, 4, 8))), "interrupted stroke restores selection");

        long[] times = {100L, 200L, 100L, 300L};
        List<Integer> postponed = new ArrayList<>(Arrays.asList(0, 3, 1, 2));
        postponed.sort((a, b) -> PhotoOrder.newestFirst(times[a], String.valueOf(a), times[b], String.valueOf(b)));
        check(postponed.equals(Arrays.asList(3, 1, 0, 2)), "replay starts at the bottom, equal dates stable");
        check(DeckMotion.entryY(DeckMotion.Direction.UP, 100f) < 0f, "undo trash enters from above");
        check(DeckMotion.entryY(DeckMotion.Direction.DOWN, 100f) > 0f, "undo keep enters from below");
        check(DeckMotion.entryX(DeckMotion.Direction.LEFT, 100f) < 0f, "undo later enters from the left");
        check(DeckMotion.entryY(DeckMotion.Direction.LEFT, 100f) == 0f, "left undo stays on its axis");
        check(DeckMotion.entryX(DeckMotion.Direction.RIGHT, 100f) > 0f, "unseen cards still arrive from the right");
        for (int slot = 0; slot < BoardGeometry.SLOTS; slot++) {
            check(!BoardGeometry.isBlank(BoardGeometry.x(slot), BoardGeometry.y(slot)),
                    "tapping an occupied slot must not exit overview: " + slot);
        }
        check(BoardGeometry.isBlank(80, -110), "blank space exits overview");
        check(BoardGeometry.pixelToWorld(205, 105, 2) == 50f, "blank hit testing uses panned/zoomed coordinates");
        check(BoardGeometry.isInwardPinch(160, 128, 18), "actual inward pinch opens overview");
        check(!BoardGeometry.isInwardPinch(160, 150, 18), "small drift doesn't open overview");
        check(!BoardGeometry.isInwardPinch(160, 209, 18), "outward pinch doesn't open overview");
        check(BoardGeometry.clampZoom(.1f) == .62f && BoardGeometry.clampZoom(3f) == 1.8f,
                "zoom has bounded extent");
        System.out.println("Deck/Calendar: " + checked + " checks passed.");
    }

    private static void check(boolean success, String label) {
        if (!success) throw new AssertionError(label);
        checked++;
    }
}
