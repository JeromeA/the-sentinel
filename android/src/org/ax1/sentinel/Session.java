package org.ax1.sentinel;

import java.io.Serializable;

/** Saveable presentation state; lifecycle time is accumulated only while visible. */
public final class Session implements Serializable {
    private static final long serialVersionUID = 1;
    public Game game;
    public String screen = "welcome", message = "";
    public boolean paused, muted;
    public Quaternion camera = Quaternion.IDENTITY;
    public double titleMs, lossMs, visualMs, messageMs;
}
