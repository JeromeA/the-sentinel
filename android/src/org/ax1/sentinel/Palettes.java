package org.ax1.sentinel;

public final class Palettes {
    private Palettes() {
    }
    private static final int[][] LAND = {{0, 0, 0}, {39, 39, 63}, {63, 63, 63}, {0, 63, 0}, {0, 31, 0},
        {23, 55, 23}, {63, 0, 0}, {0, 15, 39}, {0, 63, 0}, {63, 63, 0}, {39, 0, 39}, {23, 47, 47},
        {39, 39, 63}, {31, 15, 0}, {63, 63, 63}, {0, 0, 23}};
    private static final int[][] TITLE = {{0, 0, 0}, {0, 39, 23}, {23, 63, 63}, {31, 31, 55}, {39, 15, 15},
        {15, 15, 39}, {55, 31, 31}, {0, 0, 31}, {15, 15, 39}, {39, 39, 15}, {0, 0, 23}, {0, 0, 15},
        {15, 15, 55}, {0, 0, 15}, {47, 47, 47}, {55, 55, 23}};
    private static final int[][][] VARIANTS = {{{0, 39, 39}, {63, 63, 63}, {0, 63, 0}},
        {{39, 0, 39}, {39, 63, 63}, {63, 63, 39}}, {{0, 39, 39}, {63, 47, 47}, {39, 63, 63}},
        {{55, 23, 0}, {63, 63, 63}, {63, 63, 39}}, {{23, 23, 63}, {39, 63, 63}, {63, 63, 63}},
        {{63, 0, 0}, {63, 63, 39}, {63, 47, 47}}, {{39, 0, 39}, {63, 39, 63}, {63, 63, 63}},
        {{23, 23, 63}, {63, 0, 0}, {63, 63, 0}}};
    public static int[] scene(boolean title, int variant) {
        int[] out = new int[16];
        for (int i = 0; i < 16; i++) {
            int[] rgb = title ? TITLE[i] : i >= 1 && i <= 3 ? VARIANTS[variant & 7][i - 1] : LAND[i];
            int n = 0xff000000;
            for (int c = 0; c < 3; c++)
                n |= ((rgb[c] << 2) | (rgb[c] >>> 4)) << (16 - 8 * c);
            out[i] = n;
        }
        return out;
    }
    public static float linear(int value) {
        double c = value / 255.0;
        return (float) (c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4));
    }
    public static float[] color(int rgb) {
        return new float[] {linear((rgb >>> 16) & 255), linear((rgb >>> 8) & 255), linear(rgb & 255)};
    }
}
