package org.ax1.sentinel;

/** Sensors publish absolute orientation; only the render thread changes alignment. */
public final class PoseController {
    // Android sensor-world Z is up; the scene uses Y up.
    private static final Quaternion SENSOR_TO_SCENE = Quaternion.axis(1, 0, 0, -Math.PI / 2);
    private volatile Quaternion sensor = Quaternion.IDENTITY;
    private volatile boolean ready;
    private Quaternion worldAlignment = SENSOR_TO_SCENE;
    private Quaternion viewingOffset = Quaternion.IDENTITY;
    private Quaternion steadyPose;
    private double steadySeconds;
    public void publish(Quaternion pose) {
        sensor = pose.normalized();
        ready = true;
    }
    public boolean ready() {
        return ready;
    }
    public void resetCalibration() {
        steadyPose = null;
        steadySeconds = 0;
    }
    /** Require a level view and half a second without more than two degrees of movement. */
    public boolean settledForCalibration(double seconds) {
        Quaternion current = sensor;
        Quaternion scenePose = SENSOR_TO_SCENE.multiply(current);
        double[] forward = scenePose.rotate(0, 0, -1), right = scenePose.rotate(1, 0, 0),
                 up = scenePose.rotate(0, 1, 0);
        double tolerance = Math.sin(Math.toRadians(15));
        if (!ready || Math.abs(forward[1]) > tolerance || Math.abs(right[1]) > tolerance || up[1] < 0) {
            resetCalibration();
            return false;
        }
        double dot = steadyPose == null ? 0
                                        : Math.abs(current.x * steadyPose.x + current.y * steadyPose.y
                                              + current.z * steadyPose.z + current.w * steadyPose.w);
        if (dot < Math.cos(Math.toRadians(2) / 2)) {
            steadyPose = current;
            steadySeconds = 0;
        } else {
            steadySeconds += seconds;
        }
        return steadySeconds >= .5;
    }
    public void alignTo(Quaternion camera) {
        Quaternion current = sensor;
        Quaternion scenePose = SENSOR_TO_SCENE.multiply(current);
        double yaw = bearing(scenePose) - bearing(camera);
        // Calibrate the world frame only around gravity. Remove the initial holding
        // tilt on the device side, so it cannot turn physical yaw into a skyward arc.
        worldAlignment = Quaternion.axis(0, 1, 0, yaw).multiply(SENSOR_TO_SCENE);
        viewingOffset = worldAlignment.multiply(current).inverse().multiply(camera).normalized();
    }
    public void enter(double heading) {
        alignTo(Quaternion.view(heading, -.12, 0));
    }
    public Quaternion camera() {
        return worldAlignment.multiply(sensor).multiply(viewingOffset).normalized();
    }
    public void center() {
        alignTo(Quaternion.view(camera().heading(0), -.12, 0));
    }
    private static double bearing(Quaternion pose) {
        double[] forward = pose.rotate(0, 0, -1);
        if (Math.hypot(forward[0], forward[2]) > 1e-6) {
            return Math.atan2(forward[0], -forward[2]);
        }
        double[] right = pose.rotate(1, 0, 0);
        return Math.atan2(right[2], right[0]);
    }
}
