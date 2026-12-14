package com.stepx.swipegallery;

final class VideoFrameTimeline {
    private VideoFrameTimeline() {}

    // Player time may fall between frames. For backwards stepping, skip the frame
    // already covering that time; repeated steps use the exact decoded timestamp.
    static boolean skipsFloor(int direction, boolean exactAnchor) {
        return direction < 0 && !exactAnchor;
    }

    static boolean reachedBoundary(long pts, long anchor, int direction, boolean exactAnchor) {
        return direction > 0 || skipsFloor(direction, exactAnchor) ? pts > anchor : pts >= anchor;
    }
}
