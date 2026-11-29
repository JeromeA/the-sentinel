package org.ax1.sentinel;

/** Double-sided triangle hit; tolerate roundoff along shared mesh edges. */
public final class Raycast {
    private Raycast() {
    }
    public static double triangle(double[] o, double[] d, double ax, double ay, double az, double bx,
        double by, double bz, double cx, double cy, double cz) {
        double e1x = bx - ax, e1y = by - ay, e1z = bz - az, e2x = cx - ax, e2y = cy - ay, e2z = cz - az;
        double px = d[1] * e2z - d[2] * e2y, py = d[2] * e2x - d[0] * e2z, pz = d[0] * e2y - d[1] * e2x,
               det = e1x * px + e1y * py + e1z * pz;
        if (Math.abs(det) < 1e-9)
            return Double.POSITIVE_INFINITY;
        double inv = 1 / det, tx = o[0] - ax, ty = o[1] - ay, tz = o[2] - az,
               u = (tx * px + ty * py + tz * pz) * inv;
        if (u < -1e-8 || u > 1 + 1e-8)
            return Double.POSITIVE_INFINITY;
        double qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x,
               v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv;
        if (v < -1e-8 || u + v > 1 + 1e-8)
            return Double.POSITIVE_INFINITY;
        double distance = (e2x * qx + e2y * qy + e2z * qz) * inv;
        return distance > 1e-6 ? distance : Double.POSITIVE_INFINITY;
    }
}
