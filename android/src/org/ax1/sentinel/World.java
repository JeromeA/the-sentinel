package org.ax1.sentinel;

import java.io.Serializable;
import java.util.Arrays;

/** Deterministic landscape generation and object stacks. No Android dependencies. */
public final class World implements Serializable {
    private static final long serialVersionUID = 1;
    public static final int SAMPLES = 32, CELLS = 31;
    public final int number;
    public final int[] heights = new int[SAMPLES * SAMPLES], shapes = new int[CELLS * CELLS],
                       heads = new int[CELLS * CELLS];
    public final Entity[] objects = new Entity[64];
    public final Random random;
    public int sentryCount = 1, heightLimit, playerId, sentinelX, sentinelY;

    public static final class Entity implements Serializable {
        private static final long serialVersionUID = 1;
        public int id, model, x, y, support = -1, scanDelay, turnDelay, absorbDelay, target = -1, sight,
                                    replant, meanie = -1, meanieTarget = -1;
        public double elevation, headingTurns, turnStepTurns;
    }
    public static final class Random implements Serializable {
        private static final long serialVersionUID = 1;
        public long state;
        public Random(long seed) {
            state = seed;
        }
        public int next() {
            for (int i = 0; i < 8; i++)
                state = ((state << 1) | (((state >>> 19) ^ (state >>> 32)) & 1)) & 0xffffffffffL;
            return (int) (state >>> 32);
        }
        public int pair() {
            int n = 0;
            for (int i = 0; i < 4; i++)
                n = next();
            int low = n & 15, high = next() & 240;
            if (low >= 10)
                low -= 6;
            if (high >= 160)
                high -= 96;
            return high | low;
        }
        public int sum() {
            int n = next();
            return (n & 7) + ((n >>> 3) & 15);
        }
        public int coordinate() {
            int n;
            do {
                n = next() & 31;
            } while (n == 31);
            return n;
        }
        public int sentries(int highPair) {
            int base = (highPair >>> 4) + 2, count;
            do {
                int sample = next(), bits = sample & 127, magnitude = 0;
                if (bits == 0)
                    magnitude = 7;
                else
                    while ((bits & 64) == 0) {
                        magnitude++;
                        bits <<= 1;
                    }
                count = base + ((sample & 128) != 0 ? -1 - magnitude : magnitude);
            } while (count < 0 || count >= 8);
            return count + 1;
        }
    }
    public World(int number) {
        if (number < 0 || number > 9999)
            throw new IllegalArgumentException("Landscape must be 0000–9999");
        this.number = number;
        random = new Random(0x10000L + bcd(number));
        Arrays.fill(heads, -1);
        generate();
        placePrincipals();
        populate();
        for (int i = 0; i < 43; i++)
            random.pair();
    }
    private static int bcd(int n) {
        return Integer.parseInt(String.valueOf(n), 16);
    }
    public int height(int x, int y) {
        return heights[(y & 31) * SAMPLES + (x & 31)];
    }
    public int shape(int x, int y) {
        return shapes[y * CELLS + x];
    }
    public boolean inside(int x, int y) {
        return x >= 0 && y >= 0 && x < CELLS && y < CELLS;
    }
    public Entity get(int id) {
        return id >= 0 && id < objects.length ? objects[id] : null;
    }
    public Entity head(int x, int y) {
        return inside(x, y) ? get(heads[y * CELLS + x]) : null;
    }
    public boolean flat(int x, int y) {
        return inside(x, y) && shape(x, y) == 0;
    }
    public static int classify(int a, int b, int c, int d) {
        if (a == b && b == c && c == d)
            return 0;
        if (a == b && b == c)
            return a < d ? 10 : 3;
        if (b == c && c == d)
            return d < a ? 11 : 2;
        if (a == b && b == d)
            return d < c ? 6 : 15;
        if (a == c && c == d)
            return d < b ? 14 : 7;
        if (a == b && c == d)
            return d < b ? 1 : 9;
        if (a == c && b == d)
            return d < c ? 5 : 13;
        return d == b || a == c ? 4 : 12;
    }
    public static boolean diagonalBC(int shape) {
        return shape == 6 || shape == 7 || shape == 14 || shape == 15;
    }
    public static boolean singleQuad(int shape) {
        return shape == 0 || shape == 1 || shape == 5 || shape == 9 || shape == 13;
    }
    private void filterLine(int start, int stride, boolean average, int[] work) {
        for (int i = work.length - 1; i >= 0; i--)
            work[i] = heights[start + (i & 31) * stride];
        if (average)
            for (int i = 0; i < SAMPLES; i++)
                work[i] = (work[i] + work[i + 1] + work[i + 2] + work[i + 3]) >>> 2;
        else
            for (int i = 31; i >= 0; i--) {
                int before = work[i], n = work[i + 1], after = work[i + 2];
                if (n < before && n < after)
                    work[i + 1] = Math.min(before, after);
                else if (n > before && n > after)
                    work[i + 1] = Math.max(before, after);
            }
        for (int i = 31; i >= 0; i--)
            heights[start + i * stride] = work[i];
    }
    private void filter(boolean average, int[] work) {
        for (int pass = 0; pass < 2; pass++) {
            for (int row = 31; row >= 0; row--)
                filterLine(row * SAMPLES, 1, average, work);
            for (int col = 31; col >= 0; col--)
                filterLine(col, SAMPLES, average, work);
        }
    }
    private void generate() {
        for (int i = 0; i < 81; i++)
            random.next();
        int[] work = new int[SAMPLES + 3];
        int scale = number == 0 ? 24 : random.sum() + 14;
        for (int y = 31; y >= 0; y--)
            for (int x = 31; x >= 0; x--)
                heights[y * SAMPLES + x] = random.next();
        filter(true, work);
        for (int y = 31; y >= 0; y--)
            for (int x = 31; x >= 0; x--) {
                int scaled = (int) Math.floor((height(x, y) - 128) * scale / 256.0) + 6;
                heights[y * SAMPLES + x] = Math.max(1, Math.min(scaled + 1, 11));
            }
        filter(false, work);
        for (int y = 30; y >= 0; y--)
            for (int x = 30; x >= 0; x--)
                shapes[y * CELLS + x] =
                    classify(height(x, y), height(x + 1, y), height(x, y + 1), height(x + 1, y + 1));
    }
    public Entity allocate(int model) {
        int id = 63;
        while (id >= 0 && objects[id] != null)
            id--;
        return allocate(model, id);
    }
    public Entity allocate(int model, int id) {
        if (id < 0 || id > 63 || objects[id] != null)
            return null;
        Entity e = new Entity();
        e.id = id;
        e.model = model;
        objects[id] = e;
        return e;
    }
    public boolean attach(Entity e, int x, int y) {
        Entity support = head(x, y);
        if (!flat(x, y) || (support != null && !Model.support(support.model)))
            return false;
        e.x = x;
        e.y = y;
        e.support = support == null ? -1 : support.id;
        e.elevation = (support == null ? height(x, y) : Model.top(support)) + Model.ORIGIN_HEIGHT;
        e.headingTurns = Model.wrap((random.next() / 8) / 32.0 + 3.0 / 8);
        heads[y * CELLS + x] = e.id;
        return true;
    }
    public boolean detach(Entity e) {
        if (heads[e.y * CELLS + e.x] != e.id)
            return false;
        heads[e.y * CELLS + e.x] = e.support;
        objects[e.id] = null;
        return true;
    }
    public boolean placeFlat(Entity e, int limit) {
        for (int attempt = 1; attempt <= 40000; attempt++) {
            if (attempt % 256 == 0 && ++limit >= 12)
                return false;
            int x = random.coordinate(), y = random.coordinate();
            if (flat(x, y) && head(x, y) == null && height(x, y) < limit)
                return attach(e, x, y);
        }
        throw new IllegalStateException("Landscape placement did not terminate");
    }
    private void placePrincipals() {
        int difficulty = number >= 100 ? 8 : Math.min(8, number / 10 + 1);
        sentryCount = number == 0 ? 1 : Math.min(random.sentries(bcd(number) >>> 8), difficulty);
        int[][] regions = new int[64][3];
        int threshold = 0;
        for (int r = 0; r < 64; r++) {
            int x0 = (r & 7) * 4, y0 = (r >>> 3) * 4;
            for (int y = y0; y < Math.min(y0 + 4, CELLS); y++)
                for (int x = x0; x < Math.min(x0 + 4, CELLS); x++) {
                    int h = height(x, y);
                    if (!flat(x, y) || h < regions[r][2])
                        continue;
                    regions[r][0] = x;
                    regions[r][1] = y;
                    regions[r][2] = h;
                }
            threshold = Math.max(threshold, regions[r][2]);
        }
        int[] candidates = new int[64];
        for (int slot = 0; slot < sentryCount; slot++) {
            int count;
            do {
                count = 0;
                for (int r = 63; r >= 0; r--)
                    if (regions[r][2] == threshold)
                        candidates[count++] = r;
                if (count == 0)
                    threshold--;
            } while (count == 0 && threshold >= 0);
            if (count == 0)
                throw new IllegalStateException("No Sentinel placement");
            int mask = 1;
            while (mask < count)
                mask = mask * 2 + 1;
            int choice;
            do {
                choice = random.next() & mask;
            } while (choice >= count);
            int region = candidates[choice], x = regions[region][0], y = regions[region][1];
            for (int d : new int[] {-9, -8, -7, -1, 0, 1, 7, 8, 9})
                if (region + d >= 0 && region + d < 64)
                    regions[region + d][2] = 0;
            if (slot == 0) {
                sentinelX = x;
                sentinelY = y;
                Entity p = allocate(Model.PEDESTAL);
                attach(p, x, y);
                p.headingTurns = 0;
            }
            Entity s = allocate(slot == 0 ? Model.SENTINEL : Model.SENTRY, slot);
            attach(s, x, y);
            int n = random.next();
            s.scanDelay = ((n >>> 1) & 63) | 5;
            s.turnStepTurns = (n & 1) != 0 ? -5.0 / 64 : 5.0 / 64;
        }
        heightLimit = threshold;
    }
    private void populate() {
        Entity robot = allocate(Model.ROBOT);
        playerId = robot.id;
        if (number == 0)
            attach(robot, 8, 17);
        else if (!placeFlat(robot, Math.min(heightLimit, 6)))
            throw new IllegalStateException("No robot placement");
        int trees = Math.min(random.sum() + 10, 48 - sentryCount * 3);
        for (int i = 0; i < trees; i++) {
            Entity t = allocate(Model.TREE);
            if (t == null)
                break;
            if (!placeFlat(t, heightLimit)) {
                objects[t.id] = null;
                break;
            }
        }
    }
    public double surface(double x, double y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        if (!inside(ix, iy))
            return Double.NEGATIVE_INFINITY;
        double u = x - ix, v = y - iy, a = height(ix, iy), b = height(ix + 1, iy), c = height(ix, iy + 1),
               d = height(ix + 1, iy + 1);
        if (diagonalBC(shape(ix, iy)))
            return u + v < 1 ? a + (b - a) * u + (c - a) * v : d + (c - d) * (1 - u) + (b - d) * (1 - v);
        return u > v ? a + (b - a) * u + (d - b) * v : a + (d - c) * u + (c - a) * v;
    }
}
