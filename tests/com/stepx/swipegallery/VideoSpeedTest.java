package com.stepx.swipegallery;

public final class VideoSpeedTest {
    private static int count;
    private static void check(boolean expected) {
        if (!expected) throw new AssertionError("video speed check " + count);
        count++;
    }
    public static void main(String[] args) {
        check(VideoSpeed.drag(4, 3f, 48f) == 4);
        check(VideoSpeed.drag(4, -3f, 48f) == 4);
        check(VideoSpeed.drag(4, 48f, 48f) == 5);
        check(VideoSpeed.drag(4, -48f, 48f) == 3);
        check(VideoSpeed.drag(5, -48f, 48f) == 4);
        check(VideoSpeed.drag(4, 10_000f, 48f) == 8);
        check(VideoSpeed.drag(4, -10_000f, 48f) == 2);
        check(VideoSpeed.drag(6, Float.NaN, 48f) == 6);
        check(VideoSpeed.drag(6, 20f, 0f) == 6);
        check(VideoSpeed.factor(2) == .5f);
        check(VideoSpeed.factor(8) == 2f);
        check("1.75×".equals(VideoSpeed.label(7)));
        System.out.println("VideoSpeed: " + count + " checks passed");
    }
}
