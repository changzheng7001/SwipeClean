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

    static float peek(Direction direction, float x, float width) {
        if (direction != Direction.LEFT || x >= 0 || width <= 0) return 0;
        float f = Math.min(1f, -x / (width * .7f));
        return f * f * (3f - 2f * f);
    }
}
