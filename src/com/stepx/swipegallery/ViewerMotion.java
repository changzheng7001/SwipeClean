package com.stepx.swipegallery;

/** View-independent adaptation of SwipeClean's DeckMotion and long-photo geometry. */
final class ViewerMotion {
    enum Direction { NONE, LEFT, RIGHT, UP, DOWN }
    private final float slop;
    private Direction direction = Direction.NONE;

    ViewerMotion(float slop) { this.slop = slop; }
    void reset() { direction = Direction.NONE; }

    Direction update(float x, float y) {
        float h = Math.abs(x), v = Math.abs(y);
        if (Math.max(h, v) < slop) return direction = Direction.NONE;
        boolean horizontal;
        if (direction == Direction.LEFT || direction == Direction.RIGHT) horizontal = h * 1.24f >= v;
        else if (direction == Direction.UP || direction == Direction.DOWN) horizontal = h >= v * 1.24f;
        else if (h > v * 1.12f) horizontal = true;
        else if (v > h * 1.12f) horizontal = false;
        else return Direction.NONE;
        return direction = horizontal ? (x < 0 ? Direction.LEFT : Direction.RIGHT)
                : (y < 0 ? Direction.UP : Direction.DOWN);
    }

    Direction release(float x, float y) {
        float h = Math.abs(x), v = Math.abs(y);
        if (h >= slop && h > v * 1.12f) return x < 0 ? Direction.LEFT : Direction.RIGHT;
        if (v >= slop && v > h * 1.12f) return y < 0 ? Direction.UP : Direction.DOWN;
        return Direction.NONE;
    }

    static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
    // Keep the card center continuous even when cue hysteresis changes at diagonals.
    static float verticalWeight(float x, float y) {
        double ratio = Math.abs((double) y) / Math.max(1d, Math.abs((double) x));
        float t = clamp((float) ((ratio - .80d) / .48d), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Full two-axis translation uses this same anchor even when the cue switches. */
    static float anchoredAxis(float atGrab, float rawAtGrab, float rawNow) {
        return atGrab + (rawNow - rawAtGrab);
    }

    static float fingerTilt(float dx, float tiltStepPx) {
        return tiltStepPx <= 0f ? 0f : clamp(dx / tiltStepPx, -10f, 10f);
    }

    static Direction commitDirection(float dx, float dy, float vx, float vy,
                                     float swipePx, float tinyPx, float velocityPx) {
        float h = Math.abs(dx), v = Math.abs(dy);
        if (h > v * 1.12f && committedAxis(dx, vx, vy, swipePx, tinyPx, velocityPx))
            return dx < 0f ? Direction.LEFT : Direction.RIGHT;
        if (v > h * 1.12f && committedAxis(dy, vy, vx, swipePx, tinyPx, velocityPx))
            return dy < 0f ? Direction.UP : Direction.DOWN;
        return Direction.NONE;
    }

    private static boolean committedAxis(float travel, float speed, float crossSpeed,
                                         float swipe, float tiny, float velocity) {
        return Math.abs(travel) >= swipe
                || (Math.abs(travel) >= tiny && Math.signum(travel) == Math.signum(speed)
                && Math.abs(speed) >= velocity && Math.abs(speed) >= Math.abs(crossSpeed) * .84f);
    }

    static float releaseVelocity(float sampled, float travel, long elapsedMs, boolean hasMove) {
        // A very fast stroke may arrive as only DOWN and UP: there is no MOVE sample
        // for the platform velocity tracker, so use those two timestamped positions.
        if (hasMove || Math.abs(sampled) > 1f || elapsedMs <= 0 || elapsedMs > 115L) return sampled;
        return travel * 1000f / Math.max(12L, elapsedMs);
    }

    static int flightDuration(float remainingPx, float dimensionPx, float speedPx, float density) {
        float fraction = clamp(remainingPx / Math.max(1f, dimensionPx), 0f, 1f);
        float fast = clamp(Math.abs(speedPx) / Math.max(1f, density * 2800f), 0f, 1f);
        return Math.round(90f + 135f * (float) Math.sqrt(fraction) - 48f * fast);
    }

    static float decodeScale(int w, int h, int longest, int pixels) {
        if (w <= 0 || h <= 0 || longest <= 0 || pixels <= 0) return 0f;
        return (float) Math.min(1d, Math.min(longest / (double) Math.max(w, h),
                Math.sqrt(pixels / ((double) w * h))));
    }

    static float markEntry(float width) { return width * .82f; }

    static float markPull(float x, float y, float w, float h, float slop) {
        float min = Math.min(w, h);
        if (min <= 0f || y >= 0f) return 0f;
        float up = -y;
        float push = up * .70f * (up / Math.max(1f, up + 2f * Math.abs(x)));
        float t = clamp((push - slop) / (min * .42f), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    static float tilt(float x, float width) {
        return width <= 0f ? 0f : clamp(x / width * 20f, -15f, 15f);
    }

    static float softSettle(float input) {
        float t = clamp(input, 0, 1) - 1f;
        return 1f + t * t * (1.62f * t + .62f);
    }

    /** The image is centered within its viewport; letterboxing is not part of the photo. */
    static boolean hitFitCenter(float x, float y, int width, int height, int imageWidth, int imageHeight) {
        if (width <= 0 || height <= 0 || imageWidth <= 0 || imageHeight <= 0) return false;
        float scale = Math.min(width / (float) imageWidth, height / (float) imageHeight);
        float w = imageWidth * scale, h = imageHeight * scale;
        float left = (width - w) / 2f, top = (height - h) / 2f;
        return x >= left && x < left + w && y >= top && y < top + h;
    }

    static boolean isLongPhoto(int imageWidth, int imageHeight, int viewWidth, int viewHeight) {
        return imageWidth > 0 && imageHeight > 0 && viewWidth > 0 && viewHeight > 0
                && imageHeight >= imageWidth * 2.15f
                && imageHeight * ((double) viewWidth / imageWidth) >= viewHeight * 1.18;
    }

    static float maxPan(int imageW, int imageH, int viewW, int viewH) {
        if (imageW <= 0 || imageH <= 0 || viewW <= 0 || viewH <= 0) return 0f;
        return (float) Math.max(0d, imageH * ((double) viewW / imageW) - viewH);
    }

    static int boundedTileSample(int w, int h, int start, int maxPixels) {
        int sample = Math.max(1, start);
        while (sample < (1 << 29) && ((w + (long) sample - 1) / sample)
                * ((h + (long) sample - 1) / sample) > Math.max(1, maxPixels)) sample *= 2;
        return sample;
    }

    static int tileSample(int imageWidth, int viewportWidth) {
        int sample = 1;
        while (imageWidth / (sample * 2) >= Math.min(viewportWidth, 1440) && sample < 64) sample *= 2;
        return sample;
    }
}
