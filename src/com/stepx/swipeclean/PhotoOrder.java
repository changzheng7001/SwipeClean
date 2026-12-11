package com.stepx.swipeclean;

/** Both the original deck and the replay use the same deterministic newest-first order. */
final class PhotoOrder {
    private PhotoOrder() {}

    static int newestFirst(long leftDate, String leftId, long rightDate, String rightId) {
        int byDate = Long.compare(rightDate, leftDate);
        return byDate == 0 ? leftId.compareTo(rightId) : byDate;
    }
}
