package com.stepx.swipeclean;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

final class ReviewStateTest {
    public static void main(String[] args) {
        ReviewState state = new ReviewState(Collections.emptySet());
        String first = "content://media/external_primary/images/media/7|17|25";
        String reusedId = "content://media/external_primary/images/media/7|31|49";
        state.set(first, ReviewState.Decision.MARKED);
        equal(null, state.get(reusedId), "reused media id must not inherit mark");
        state.set(first, ReviewState.Decision.LATER);
        state.set(reusedId, ReviewState.Decision.MARKED);
        equal(2, state.snapshot().size(), "only one current decision per photo");
        ReviewState restored = new ReviewState(state.snapshot());
        equal(ReviewState.Decision.LATER, restored.get(first), "restore later");
        equal(ReviewState.Decision.MARKED, restored.get(reusedId), "restore marked");
        restored.clear(reusedId);
        equal(null, restored.get(reusedId), "undo removes mark");
        equal(1, restored.snapshot().size(), "undo persists to storage");
        ReviewState corrupt = new ReviewState(new HashSet<>(Arrays.asList("!", "M:", "Q:key", "M:key")));
        equal(Collections.singleton("M:key"), corrupt.snapshot(), "ignore invalid entries");

        ZoneId zone = ZoneId.of("America/New_York");
        long spring = LocalDate.of(2026, 3, 8).atStartOfDay(zone).toEpochSecond();
        long fall = LocalDate.of(2026, 11, 1).atStartOfDay(zone).toEpochSecond();
        equal(23 * 3600L, ReviewState.daysAfter(spring, 1, zone) - spring, "23-hour day");
        equal(25 * 3600L, ReviewState.daysAfter(fall, 1, zone) - fall, "25-hour day");
        equal(169 * 3600L, ReviewState.daysAfter(fall, 7, zone) - fall, "week across fallback");
        ReviewState afterRefresh = new ReviewState(new HashSet<>(Arrays.asList(
                "L:visible-one", "L:inaccessible-one", "M:marked-one")));
        equal(2, afterRefresh.clearLater(), "manual refresh clears all later records");
        equal(Collections.singleton("M:marked-one"), afterRefresh.snapshot(), "manual refresh preserves marked cards");
        equal(0, afterRefresh.clearLater(), "manual refresh is idempotent");
        System.out.println("ReviewState: 13 checks passed.");
    }

    private static void equal(Object expected, Object actual, String label) {
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError(label + ": " + actual);
    }
}
