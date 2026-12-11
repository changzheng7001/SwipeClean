package com.stepx.swipeclean;

/** Fill only when the image is close enough to the display aspect ratio. */
final class PhotoPresentation {
    private PhotoPresentation() {}

    static boolean shouldFill(boolean showAll, int width, int height, int photoWidth, int photoHeight) {
        if (showAll || Math.min(width, height) <= 0 || Math.min(photoWidth, photoHeight) <= 0) return false;
        double viewport = width / (double) height;
        double picture = photoWidth / (double) photoHeight;
        return Math.min(viewport / picture, picture / viewport) >= .82;
    }
}
