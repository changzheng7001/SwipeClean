package com.stepx.swipeclean;

/** Small on-demand audio waveforms shared by the native feedback and source tests. */
final class SwipePulse {
    static final int RATE = 22050;
    static short[] make(DeckMotion.Direction direction) {
        short[] result = new short[(int) (RATE * .082)];
        double from, to;
        switch (direction) {
            case UP: from = 435; to = 290; break;
            case DOWN: from = 595; to = 830; break;
            case LEFT: from = 540; to = 410; break;
            default: from = 480; to = 700;
        }
        double phase = 0;
        for (int i = 0; i < result.length; i++) {
            double t = i / (double) result.length;
            phase += 2 * Math.PI * (from + (to - from) * t) / RATE;
            double envelope = Math.min(1, t * 65) * Math.pow(1 - t, 3);
            result[i] = (short) (8800 * envelope * (.81 * Math.sin(phase) + .19 * Math.sin(phase * 1.99)));
        }
        return result;
    }

    private SwipePulse() {}
}
