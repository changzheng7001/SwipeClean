package com.stepx.swipeclean;

/** Fixed visual coordinates shared by the tutorial and live overview. */
final class BoardGeometry {
    static final int CENTER = 0, TRASH = 1, KEEP = 2, LATER = 3, INCOMING = 4;
    static final int SLOTS = 5;
    private static final float[] X = {0f, 0f, 0f, -137f, 137f};
    private static final float[] Y = {0f, -145f, 145f, 0f, 0f};

    static float x(int slot) { return X[slot]; }
    static float y(int slot) { return Y[slot]; }
    static float width(int slot) { return slot == CENTER ? 104f : 86f; }
    static float height(int slot) { return slot == CENTER ? 110f : 84f; }

    static boolean isBlank(float x, float y) { return hit(x, y) < 0; }

    static int hit(float x, float y) {
        for (int slot = 0; slot < SLOTS; slot++) {
            float w = width(slot) / 2f, h = height(slot) / 2f;
            if (x >= x(slot) - w - 9f && x <= x(slot) + w + 16f
                    && y >= y(slot) - h - 8f && y <= y(slot) + h + 32f) return slot;
        }
        return -1;
    }

    static double pinchScale(float initial, float current) {
        if (initial <= 0) return 1;
        return Math.max(.72, Math.min(1.0, current / initial));
    }

    static boolean isInwardPinch(float startingSpan, float span, float minimumTravel) {
        return startingSpan > 0f && startingSpan - span >= minimumTravel && span < startingSpan * .86f;
    }

    static float clampZoom(float zoom) { return Math.max(.62f, Math.min(1.8f, zoom)); }

    static float pixelToWorld(float pixel, float origin, float factor) {
        return (pixel - origin) / Math.max(.01f, factor);
    }

    private BoardGeometry() {}
}
