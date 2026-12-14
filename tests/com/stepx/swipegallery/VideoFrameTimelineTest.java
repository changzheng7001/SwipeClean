package com.stepx.swipegallery;

public final class VideoFrameTimelineTest {
    private static int count;
    private static void eq(long expected, long actual) {
        if (expected != actual) throw new AssertionError(expected + " != " + actual);
        count++;
    }

    private static long select(long[] frames, long anchor, int direction, boolean exact) {
        long last = -1, earlier = -1;
        for (long pts : frames) {
            if (pts == last) continue;
            if (VideoFrameTimeline.reachedBoundary(pts, anchor, direction, exact)) {
                if (direction > 0) return pts;
                return VideoFrameTimeline.skipsFloor(direction, exact) ? earlier : last;
            }
            earlier = last;
            last = pts;
        }
        if (direction > 0) return -1;
        return VideoFrameTimeline.skipsFloor(direction, exact) ? earlier : last;
    }

    public static void main(String[] args) {
        long[] variable = {0, 16667, 50000, 50000, 140000, 173333};
        eq(50000, select(variable, 20000, 1, false));
        eq(0, select(variable, 20000, -1, false));
        eq(16667, select(variable, 50000, -1, true));
        eq(140000, select(variable, 50000, 1, true));
        eq(140000, select(variable, 180000, -1, false));
        eq(-1, select(variable, 173333, 1, true));
        eq(-1, select(variable, 500, -1, false));
        eq(-1, select(variable, 0, -1, true));
        System.out.println("VideoFrameTimeline: " + count + " checks passed");
    }
}
