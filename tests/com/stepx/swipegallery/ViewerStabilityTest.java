package com.stepx.swipegallery;

public final class ViewerStabilityTest {
    private static int checks;
    private static void check(boolean result) {
        if (!result) throw new AssertionError("Failed stability check " + (checks + 1));
        checks++;
    }
    public static void main(String[] args) {
        check(ViewerMotion.verticalWeight(100f, 5f) == 0f);
        check(ViewerMotion.verticalWeight(5f, 100f) == 1f);
        check(ViewerMotion.verticalWeight(-100f, 100f) > 0f);
        check(ViewerMotion.verticalWeight(-100f, -100f) == ViewerMotion.verticalWeight(100f, 100f));
        float old = ViewerMotion.verticalWeight(100f, 0);
        for (int y = 1; y <= 150; y++) {
            float smooth = ViewerMotion.verticalWeight(100f, y);
            check(smooth >= old && smooth - old < .04f);
            old = smooth;
        }
        check(ViewerMotion.decodeScale(640, 360, 1920, 1_700_000) == 1f);
        check(ViewerMotion.decodeScale(0, 0, 1900, 1_700_000) == 0f);
        check(ViewerMotion.decodeScale(10000, 100, 1920, 1_700_000) <= .1921f);
        float big = ViewerMotion.decodeScale(9000, 9000, 1920, 1_700_000);
        check((long) (9000 * big) * (long) (9000 * big) <= 1_700_000L);
        float wide = ViewerMotion.decodeScale(8500, 5000, 1920, 1_700_000);
        check((int) (8500 * wide) <= 1920 && (long) (8500 * wide) * (long) (5000 * wide) <= 1_700_000L);
        float huge = ViewerMotion.decodeScale(Integer.MAX_VALUE, Integer.MAX_VALUE, 1920, 1_700_000);
        check(huge > 0 && (int) (Integer.MAX_VALUE * huge) <= 1920);
        check(ViewerMotion.boundedTileSample(1000, 500, 1, 625000) == 1);
        check(ViewerMotion.boundedTileSample(3000, 600, 1, 625000) == 2);
        check(ViewerMotion.boundedTileSample(4096, 1800, 2, 625000) == 4);
        check(ViewerMotion.boundedTileSample(1024, 500, 8, 625000) == 8);
        check(ViewerMotion.boundedTileSample(1000000, 1000000, 64, 625000) == 2048);
        System.out.println("ViewerStability: " + checks + " checks passed");
    }
}
