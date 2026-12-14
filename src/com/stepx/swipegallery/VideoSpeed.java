package com.stepx.swipegallery;

final class VideoSpeed {
    static final int NORMAL = 4;
    private VideoSpeed() {}

    static int drag(int initial, float upwardPx, float stepPx) {
        if (!Float.isFinite(upwardPx) || !Float.isFinite(stepPx) || stepPx <= 0) return initial;
        int offset = Math.round(Math.max(-6f, Math.min(6f, upwardPx / stepPx)));
        return Math.max(2, Math.min(8, initial + offset));
    }

    static float factor(int quarterSteps) { return quarterSteps * .25f; }

    static String label(int quarterSteps) {
        switch (quarterSteps) {
            case 2: return "0.5×";
            case 3: return "0.75×";
            case 5: return "1.25×";
            case 6: return "1.5×";
            case 7: return "1.75×";
            case 8: return "2×";
            default: return "1×";
        }
    }
}
