package com.stepx.swipegallery;

public final class ViewerFingerTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("ViewerFinger check " + checks);
        checks++;
    }
    private static ViewerMotion.Direction commit(float dx, float dy, float vx, float vy) {
        return ViewerMotion.commitDirection(dx, dy, vx, vy, 52, 11, 720);
    }
    public static void main(String[] args) {
        ViewerMotion directions = new ViewerMotion(12f);
        float screenX = 218f, screenY = 560f, grabX = 17, grabY = -9;
        for (int angle = 0; angle <= 360; angle += 15) {
            float x = (float) Math.cos(Math.toRadians(angle)) * 110f - 110f;
            float y = (float) Math.sin(Math.toRadians(angle)) * 110f;
            directions.update(x, y); // Deliberately cross every direction and every hysteresis boundary.
            check(Math.abs(ViewerMotion.anchoredAxis(grabX, screenX, screenX + x) - (grabX + x)) < .001f);
            check(Math.abs(ViewerMotion.anchoredAxis(grabY, screenY, screenY + y) - (grabY + y)) < .001f);
        }
        check(ViewerMotion.fingerTilt(75, 15) == 5f);
        check(ViewerMotion.fingerTilt(-200, 15) == -10f);
        check(ViewerMotion.fingerTilt(300, 15) == 10f);
        check(commit(53, 10, 0, 0) == ViewerMotion.Direction.RIGHT);
        check(commit(-53, 10, 0, 0) == ViewerMotion.Direction.LEFT);
        check(commit(10, -53, 0, 0) == ViewerMotion.Direction.UP);
        check(commit(0, 60, 0, 0) == ViewerMotion.Direction.DOWN);
        check(commit(15, 2, 850, 0) == ViewerMotion.Direction.RIGHT);
        check(commit(-18, 2, -980, 0) == ViewerMotion.Direction.LEFT);
        check(commit(1, -16, 0, -820) == ViewerMotion.Direction.UP);
        check(commit(15, 2, -850, 0) == ViewerMotion.Direction.NONE);
        check(commit(15, 14, 900, 900) == ViewerMotion.Direction.NONE);
        check(commit(8, 0, 1600, 0) == ViewerMotion.Direction.NONE);
        check(commit(0, -9, 0, -2400) == ViewerMotion.Direction.NONE);
        check(commit(16, 2, 800, 1500) == ViewerMotion.Direction.NONE);
        float missedMove = ViewerMotion.releaseVelocity(0f, -28f, 31L, false);
        check(missedMove < -850f);
        check(commit(0, -28, 0, missedMove) == ViewerMotion.Direction.UP);
        check(ViewerMotion.releaseVelocity(0f, 40f, 200L, false) == 0f);
        check(ViewerMotion.releaseVelocity(-241f, -30f, 32L, true) == -241f);
        check(ViewerMotion.flightDuration(900, 900, 0, 1) <= 225);
        check(ViewerMotion.flightDuration(450, 900, 1600, 1) < ViewerMotion.flightDuration(450, 900, 0, 1));
        check(ViewerMotion.flightDuration(100, 900, 0, 1) < ViewerMotion.flightDuration(450, 900, 0, 1));
        System.out.println("ViewerFinger: " + checks + " checks passed");
    }
}
