package com.cookandroid.photoviewer;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class FrameQualityTest {
    private static final int WIDTH = 160;
    private static final int HEIGHT = 120;

    private int[] checkerboard(int low, int high) {
        int[] pixels = new int[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int gray = ((x / 8 + y / 8) % 2 == 0) ? low : high;
                pixels[y * WIDTH + x] = 0xff000000 | gray << 16 | gray << 8 | gray;
            }
        }
        return pixels;
    }

    @Test
    public void darkFrameNeedsLightEvenWhenEdgesAreSharp() {
        assertEquals(FrameQuality.State.DARK,
                FrameQuality.analyze(checkerboard(5, 35), WIDTH, HEIGHT));
    }

    @Test
    public void wellLitSharpFrameDoesNotWarn() {
        assertEquals(FrameQuality.State.GOOD,
                FrameQuality.analyze(checkerboard(60, 220), WIDTH, HEIGHT));
    }

    @Test
    public void plainSurfaceIsLowDetailRatherThanDefinitelyBlurred() {
        assertEquals(FrameQuality.State.LOW_DETAIL,
                FrameQuality.analyze(checkerboard(150, 150), WIDTH, HEIGHT));
    }

    @Test
    public void smoothBrightGradientHasTooLittleEdgeDetail() {
        int[] pixels = new int[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int gray = 70 + x;
                pixels[y * WIDTH + x] = 0xff000000 | gray << 16 | gray << 8 | gray;
            }
        }
        assertEquals(FrameQuality.State.LOW_DETAIL,
                FrameQuality.analyze(pixels, WIDTH, HEIGHT));
    }
}
