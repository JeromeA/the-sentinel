package org.ax1.sentinel;

import java.io.Serializable;

/** Immutable camera rotation: local right/up/back to scene coordinates. */
public final class Quaternion implements Serializable {
    private static final long serialVersionUID = 1;
    public final double x, y, z, w;
    public static final Quaternion IDENTITY = new Quaternion(0, 0, 0, 1);
    public Quaternion(double x, double y, double z, double w) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.w = w;
    }
    public Quaternion multiply(Quaternion q) {
        return new Quaternion(w * q.x + x * q.w + y * q.z - z * q.y, w * q.y - x * q.z + y * q.w + z * q.x,
            w * q.z + x * q.y - y * q.x + z * q.w, w * q.w - x * q.x - y * q.y - z * q.z);
    }
    public Quaternion inverse() {
        return new Quaternion(-x, -y, -z, w);
    }
    public Quaternion normalized() {
        double n = Math.sqrt(x * x + y * y + z * z + w * w);
        return n == 0 ? IDENTITY : new Quaternion(x / n, y / n, z / n, w / n);
    }
    public double[] rotate(double a, double b, double c) {
        Quaternion v = multiply(new Quaternion(a, b, c, 0)).multiply(inverse());
        return new double[] {v.x, v.y, v.z};
    }
    public static Quaternion axis(double x, double y, double z, double angle) {
        double s = Math.sin(angle / 2);
        return new Quaternion(x * s, y * s, z * s, Math.cos(angle / 2));
    }
    public static Quaternion view(double heading, double pitch, double roll) {
        return axis(0, 1, 0, -heading * Game.TAU)
            .multiply(axis(1, 0, 0, pitch))
            .multiply(axis(0, 0, 1, roll));
    }
    /** Camera orientation toward a world point; scene Z is the negative map Y axis. */
    public static Quaternion lookingAt(double x, double elevation, double z, double targetX,
        double targetElevation, double targetZ, double previousHeading) {
        double dx = targetX - x, dy = targetElevation - elevation, dz = targetZ - z;
        double horizontal = Math.hypot(dx, dz);
        if (horizontal < 1e-9 && Math.abs(dy) < 1e-9)
            return view(previousHeading, -.12, 0);
        double heading = horizontal < 1e-9 ? previousHeading : Math.atan2(dx, -dz) / Game.TAU;
        return view(heading, Math.atan2(dy, horizontal), 0);
    }
    public double heading(double previous) {
        double[] f = rotate(0, 0, -1);
        return Math.hypot(f[0], f[2]) < 1e-6 ? previous : Model.quantize(Math.atan2(f[0], -f[2]) / Game.TAU);
    }
    public float[] matrix() {
        double xx = x * x, yy = y * y, zz = z * z, xy = x * y, xz = x * z, yz = y * z, wx = w * x, wy = w * y,
               wz = w * z;
        return new float[] {(float) (1 - 2 * (yy + zz)), (float) (2 * (xy + wz)), (float) (2 * (xz - wy)), 0,
            (float) (2 * (xy - wz)), (float) (1 - 2 * (xx + zz)), (float) (2 * (yz + wx)), 0,
            (float) (2 * (xz + wy)), (float) (2 * (yz - wx)), (float) (1 - 2 * (xx + yy)), 0, 0, 0, 0, 1};
    }
    public static Quaternion fromMatrix(float[] m) {
        double x, y, z, w, t = m[0] + m[5] + m[10];
        if (t > 0) {
            double s = Math.sqrt(t + 1) * 2;
            w = s / 4;
            x = (m[6] - m[9]) / s;
            y = (m[8] - m[2]) / s;
            z = (m[1] - m[4]) / s;
        } else if (m[0] > m[5] && m[0] > m[10]) {
            double s = Math.sqrt(1 + m[0] - m[5] - m[10]) * 2;
            w = (m[6] - m[9]) / s;
            x = s / 4;
            y = (m[4] + m[1]) / s;
            z = (m[8] + m[2]) / s;
        } else if (m[5] > m[10]) {
            double s = Math.sqrt(1 + m[5] - m[0] - m[10]) * 2;
            w = (m[8] - m[2]) / s;
            x = (m[4] + m[1]) / s;
            y = s / 4;
            z = (m[9] + m[6]) / s;
        } else {
            double s = Math.sqrt(1 + m[10] - m[0] - m[5]) * 2;
            w = (m[1] - m[4]) / s;
            x = (m[8] + m[2]) / s;
            y = (m[9] + m[6]) / s;
            z = s / 4;
        }
        return new Quaternion(x, y, z, w).normalized();
    }
}
