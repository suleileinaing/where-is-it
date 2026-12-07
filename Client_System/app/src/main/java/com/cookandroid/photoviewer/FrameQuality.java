package com.cookandroid.photoviewer;

final class FrameQuality {
    enum State { GOOD, DARK, LOW_DETAIL }

    private FrameQuality() { }

    // Heuristics for a frame downscaled to a longest side of 160 pixels.
    // Low edge detail can mean blur or a plain surface, not necessarily bad focus.
    static State analyze(int[] pixels, int width, int height) {
        int[] gray = new int[pixels.length];
        long brightness = 0;
        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            gray[i] = (77 * ((pixel >> 16) & 255)
                    + 150 * ((pixel >> 8) & 255) + 29 * (pixel & 255)) >> 8;
            brightness += gray[i];
        }
        if ((double) brightness / pixels.length < 45) return State.DARK;

        double sum = 0;
        double squared = 0;
        int count = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int i = y * width + x;
                int edge = gray[i - 1] + gray[i + 1]
                        + gray[i - width] + gray[i + width] - 4 * gray[i];
                sum += edge;
                squared += (double) edge * edge;
                count++;
            }
        }
        double mean = sum / count;
        double variance = squared / count - mean * mean;
        return variance < 60 ? State.LOW_DETAIL : State.GOOD;
    }
}
