package com.stepx.swipegallery;

public final class ViewerMotionTest {
    private static int checks;
    private static void eq(Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
    public static void main(String[] args) {
        ViewerMotion motion = new ViewerMotion(12f);
        eq(ViewerMotion.Direction.NONE, motion.update(11, 9));
        eq(ViewerMotion.Direction.NONE, motion.update(100, -99));
        eq(ViewerMotion.Direction.LEFT, motion.update(-100, -30));
        eq(ViewerMotion.Direction.LEFT, motion.update(-100, -112));
        eq(ViewerMotion.Direction.UP, motion.update(-100, -130));
        eq(ViewerMotion.Direction.UP, motion.update(-113, -100));
        eq(ViewerMotion.Direction.NONE, motion.release(-101, -100));
        eq(ViewerMotion.Direction.UP, motion.release(-65, -140));
        eq(ViewerMotion.Direction.RIGHT, motion.release(140, -55));
        motion.reset();
        eq(ViewerMotion.Direction.NONE, motion.update(100, -99));
        eq(0f, ViewerMotion.markPull(0, 90, 400, 800, 12));
        eq(true, ViewerMotion.markPull(0, -200, 400, 800, 12) > ViewerMotion.markPull(120, -200, 400, 800, 12));
        eq(1f, ViewerMotion.markPull(0, -4000, 400, 800, 12));
        eq(-15f, ViewerMotion.tilt(-1000, 300));
        eq(15f, ViewerMotion.tilt(1000, 300));
        eq(1f, ViewerMotion.softSettle(1));
        eq(true, Math.abs(ViewerMotion.softSettle(0)) < 1e-6);
        eq(true, ViewerMotion.softSettle(.85f) > 1f);
        eq(false, ViewerMotion.isLongPhoto(1080, 1920, 1080, 2100));
        eq(false, ViewerMotion.isLongPhoto(1000, 2400, 400, 1100));
        eq(true, ViewerMotion.isLongPhoto(1080, 6200, 1080, 2100));
        eq(false, ViewerMotion.isLongPhoto(0, 6000, 1080, 2100));
        eq(4100f, ViewerMotion.maxPan(1080, 6200, 1080, 2100));
        eq(0f, ViewerMotion.maxPan(1080, 1200, 1080, 2100));
        eq(0f, ViewerMotion.clamp(-200, 0, 4100));
        eq(4100f, ViewerMotion.clamp(4200, 0, 4100));
        eq(1, ViewerMotion.tileSample(800, 1080));
        eq(4, ViewerMotion.tileSample(6000, 1080));
        eq(true, ViewerMotion.hitFitCenter(200, 400, 400, 800, 1920, 1080));
        eq(false, ViewerMotion.hitFitCenter(200, 250, 400, 800, 1920, 1080));
        eq(false, ViewerMotion.hitFitCenter(3, 400, 400, 800, 100, 2000));
        eq(true, ViewerMotion.hitFitCenter(200, 1, 400, 800, 100, 2000));
        eq(false, ViewerMotion.hitFitCenter(400, 400, 400, 800, 400, 800));
        eq(false, ViewerMotion.hitFitCenter(1, 1, 400, 800, 0, 0));
        System.out.println("ViewerMotion: " + checks + " checks passed");
    }
}
