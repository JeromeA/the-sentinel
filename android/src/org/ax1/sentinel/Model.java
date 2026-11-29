package org.ax1.sentinel;

/** Game identities and geometry, in map-square units. */
public final class Model {
    private Model() {
    }
    public static final int ROBOT = 0, SENTRY = 1, TREE = 2, BOULDER = 3, MEANIE = 4, SENTINEL = 5,
                            PEDESTAL = 6;
    public static final String[] FILES = {
        "robot", "sentry", "tree", "boulder", "meanie", "sentinel", "sentinel_pedestal"};
    public static final String[] LABELS = {
        "ROBOT", "SENTRY", "TREE", "BOULDER", "MEANIE", "SENTINEL", "PEDESTAL"};
    public static final int[] ENERGY = {3, 3, 1, 2, 1, 4, 0};
    public static final double[] SIGHT_TOP = {.12, .25, .05, -.375, .1, .25, .125};
    public static final double ORIGIN_HEIGHT = 7.0 / 8;
    public static boolean enemy(int model) {
        return model == SENTRY || model == SENTINEL;
    }
    public static boolean support(int model) {
        return model == BOULDER || model == PEDESTAL;
    }
    public static double base(World.Entity e) {
        return e.elevation - ORIGIN_HEIGHT;
    }
    public static double top(World.Entity e) {
        return base(e) + (e.model == BOULDER ? .5 : 1);
    }
    public static double wrap(double turns) {
        return turns - Math.floor(turns);
    }
    public static double quantize(double turns) {
        return wrap(Math.floor(turns * 256 + .5) / 256);
    }
}
