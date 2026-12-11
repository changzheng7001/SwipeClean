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
        check(DeckMotion.peek(DeckMotion.Direction.LEFT, -80, 300) > 0f, "incoming card pulled from right");
        for (DeckMotion.Direction d : Arrays.asList(DeckMotion.Direction.UP, DeckMotion.Direction.DOWN,
                DeckMotion.Direction.RIGHT, DeckMotion.Direction.NONE)) {
            check(DeckMotion.peek(d, -80, 300) == 0f, "no side ghost for " + d);
        }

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
        System.out.println("Deck/Calendar: " + checked + " checks passed.");
    }

    private static void check(boolean success, String label) {
        if (!success) throw new AssertionError(label);
        checked++;
    }
}
