package com.stepx.swipeclean;

/** Fill only when the image is close enough to the display aspect ratio. */
final class PhotoPresentation {
    private PhotoPresentation() {}

    static int frameRadius(boolean inset) { return inset ? 30 : 0; }

    static boolean shouldFill(boolean inset, int width, int height, int photoWidth, int photoHeight) {
        // The deck itself is full screen, not a CSS-like cover crop. Only exactly matched ratios may crop.
        return !inset && width > 0 && height > 0 && photoWidth > 0 && photoHeight > 0
                && (long) width * photoHeight == (long) height * photoWidth;
    }
}
