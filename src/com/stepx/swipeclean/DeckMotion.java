package com.stepx.swipeclean;

/** Hysteresis for the visual cue, a fresh decision on release. No previous-card geometry. */
final class DeckMotion {
    enum Direction { NONE, LEFT, RIGHT, UP, DOWN }

    private final float slop;
    private Direction direction = Direction.NONE;

    DeckMotion(float slop) { this.slop = slop; }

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

    Direction release(float x, float y, float minimum) {
        float h = Math.abs(x), v = Math.abs(y);
        if (h >= minimum && h > v * 1.12f) return x < 0 ? Direction.LEFT : Direction.RIGHT;
        if (v >= minimum && v > h * 1.12f) return y < 0 ? Direction.UP : Direction.DOWN;
        return Direction.NONE;
    }

    static float entryX(Direction side, float width) {
        return side == Direction.LEFT ? -width * .82f : side == Direction.RIGHT ? width * .82f : 0f;
    }

    static float entryY(Direction side, float height) {
        return side == Direction.UP ? -height * .78f : side == Direction.DOWN ? height * .78f : 0f;
    }

    /** Continuous pull from the only legal neighboring card: the next one on the right. */
    static float incomingPull(float x, float y, float width, float height, float slop) {
        float dimension = Math.min(width, height);
        if (dimension <= 0f) return 0f;
        float left = Math.max(0f, -x);
        float vertical = Math.abs(y);
        float right = Math.max(0f, x);
        // Ease vertical pull to zero when a right/undo gesture takes over.
        float push = vertical * .70f * (vertical / Math.max(1f, vertical + 2f * right));
        float travel = (float) Math.hypot(left, push);
        float t = Math.max(0f, Math.min(1f, (travel - slop) / (dimension * .42f)));
        return t * t * (3f - 2f * t);
    }

    static float undoPull(float x, float y, float width, float slop) {
        if (width <= 0f || x <= slop || x < Math.abs(y) * .95f) return 0f;
        float t = Math.max(0f, Math.min(1f, (x - slop) / (width * .56f)));
        return t * t * (3f - 2f * t);
    }

    static float softSettle(float input) {
        // A small, bounded overshoot instead of a hard stop.
        float t = Math.max(0f, Math.min(1f, input)) - 1f;
        return 1f + t * t * (1.62f * t + .62f);
    }
}
