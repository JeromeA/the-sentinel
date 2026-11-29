package org.ax1.sentinel;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.view.MotionEvent;
import java.io.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Rendering thread owns the complete session. UI and sensors publish commands/poses. */
public final class GameView extends GLSurfaceView implements GLSurfaceView.Renderer {
    public interface Listener {
        void presentation(HudView.State state);
        void failure(Throwable error);
    }
    private final PoseController poses;
    private final SceneRenderer scene;
    private final AudioPlayer audio;
    private final Progress progress;
    private final Listener listener;
    private Session session;
    private boolean calibrating;
    private volatile boolean foreground = true, glPaused;
    private volatile Quaternion displayedPose = Quaternion.IDENTITY;
    private volatile byte[] saved;
    Quaternion displayedPose() {
        return displayedPose;
    }
    void testScene(Game game, Quaternion camera) {
        queueEvent(() -> {
            session.game = game;
            session.screen = "playing";
            session.paused = true;
            session.camera = camera;
            audio.stop();
        });
    }
    Game.Contact testPick() {
        Game.Contact[] contact = new Game.Contact[1];
        CountDownLatch done = new CountDownLatch(1);
        queueEvent(() -> {
            try {
                scene.render(session);
                contact[0] = scene.pick(session.game, session.camera);
            } finally {
                done.countDown();
            }
        });
        try {
            if (!done.await(5, TimeUnit.SECONDS))
                throw new IllegalStateException("Ray test timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return contact[0];
    }
    private long lastNanos;
    private double accumulator;
    public GameView(Context context, Assets assets, PoseController poses, AudioPlayer audio,
        Progress progress, byte[] restored, Listener listener) {
        super(context);
        this.poses = poses;
        this.audio = audio;
        this.progress = progress;
        this.listener = listener;
        scene = new SceneRenderer(context, assets);
        session = restore(restored);
        audio.mute(session.muted);
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 8, 24, 0);
        setRenderer(this);
        setPreserveEGLContextOnPause(true);
        setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                primary();
                return true;
            }
            return true;
        });
    }
    private static Session restore(byte[] data) {
        if (data != null)
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(data))) {
                Session s = (Session) in.readObject();
                if (s.screen.equals("playing") || s.screen.equals("overview"))
                    s.paused = true;
                return s;
            } catch (Exception ignored) {
            }
        return new Session();
    }
    public void preview(int number) {
        queueEvent(() -> enterPreview(number));
    }
    private void enterPreview(int number) {
        calibrating = false;
        session.game = new Game(number);
        session.screen = "preview";
        session.paused = false;
        session.message = "";
        session.messageMs = 0;
        session.visualMs = 0;
        accumulator = 0;
        lastNanos = 0;
    }
    public void primary() {
        queueEvent(() -> {
            if (session.screen.equals("welcome")) {
                audio.resume();
                audio.melody("intro");
                enterPreview(progress.highest());
            } else if (session.screen.equals("preview") && poses.ready()) {
                if (!calibrating) {
                    poses.resetCalibration();
                    calibrating = true;
                }
            } else if (session.screen.equals("lost")) {
                audio.stop();
                enterPreview(session.game.number);
            }
        });
    }
    public void action(String action) {
        final Quaternion aim = displayedPose;
        queueEvent(() -> {
            if (!session.screen.equals("playing") || session.paused || !foreground)
                return;
            World.Entity previous = session.game.player();
            Quaternion nextAim = aim;
            session.game.player().headingTurns = aim.heading(session.game.player().headingTurns);
            session.game.action(action, scene.pick(session.game, aim));
            if (action.equals("transfer") && session.game.playerId != previous.id) {
                World.Entity destination = session.game.player();
                nextAim = Quaternion.lookingAt(destination.x + .5, destination.elevation, -destination.y - .5,
                    previous.x + .5, previous.elevation, -previous.y - .5, destination.headingTurns);
                poses.alignTo(nextAim);
                session.camera = nextAim;
                displayedPose = nextAim;
            }
            if (session.game != null && session.game.player() != null)
                session.game.player().headingTurns = nextAim.heading(session.game.player().headingTurns);
            processEvents();
        });
    }
    public void pauseGame() {
        audio.pause();
        queueEvent(() -> {
            if (session.screen.equals("playing") || session.screen.equals("overview"))
                session.paused = true;
            accumulator = 0;
            lastNanos = 0;
            saveNow();
        });
    }
    public void resumeGame() {
        queueEvent(() -> {
            if (session.screen.equals("playing") || session.screen.equals("overview")) {
                session.screen = "playing";
                session.paused = false;
                poses.alignTo(session.camera);
                audio.resume();
                accumulator = 0;
                lastNanos = 0;
            }
        });
    }
    public void center() {
        queueEvent(() -> {
            if (session.screen.equals("playing")) {
                poses.center();
                session.camera = poses.camera();
            }
        });
    }
    public void overview() {
        queueEvent(() -> {
            if (session.screen.equals("overview")) {
                session.screen = "playing";
                session.paused = false;
                poses.alignTo(session.camera);
                audio.resume();
            } else if (session.screen.equals("playing")) {
                session.screen = "overview";
                session.paused = false;
                audio.pause();
            }
            accumulator = 0;
            lastNanos = 0;
        });
    }
    public void restart() {
        queueEvent(() -> {
            if (session.game != null) {
                audio.stop();
                enterPreview(session.game.number);
            }
        });
    }
    public void title() {
        queueEvent(() -> {
            calibrating = false;
            session.screen = "welcome";
            session.paused = false;
            session.titleMs = 0;
            session.message = "";
            audio.stop();
            accumulator = 0;
            lastNanos = 0;
        });
    }
    public void mute() {
        queueEvent(() -> {
            session.muted = !session.muted;
            audio.mute(session.muted);
        });
    }
    public void foreground(boolean value) {
        foreground = value;
        if (!value)
            pauseGame();
        else
            queueEvent(() -> {
                lastNanos = 0;
                accumulator = 0;
                if (!session.paused && !session.screen.equals("overview"))
                    audio.resume();
            });
    }
    private void processEvents() {
        java.util.List<Game.Event> batch = session.game.takeEvents();
        boolean terminal = false;
        for (Game.Event event : batch)
            if (event.type.equals("win") || event.type.equals("loss"))
                terminal = true;
        for (Game.Event event : batch)
            switch (event.type) {
                case "error":
                    session.message = event.message;
                    session.messageMs = 2800;
                    audio.effect("invalid_action");
                    break;
                case "message":
                    session.message = event.message;
                    session.messageMs = 6500;
                    break;
                case "create":
                case "absorb":
                    audio.effect("action_success");
                    break;
                case "transfer":
                case "hyperspace":
                    if (!terminal)
                        audio.melody("transfer");
                    break;
                case "drain":
                    audio.effect("energy_drain");
                    break;
                case "sentryTurn":
                    audio.effect("sentry_rotation");
                    break;
                case "meanieTurn":
                    audio.effect("meanie_rotation");
                    break;
                case "meanie":
                    session.message = "A TREE HAS BECOME A MEANIE";
                    session.messageMs = 2800;
                    audio.effect("warning");
                    break;
                case "forcedHyperspace":
                    session.message = "THE MEANIE FORCES YOU INTO HYPERSPACE";
                    session.messageMs = 2800;
                    break;
                case "loss":
                    progress.outcome(session.game.number, false, 0);
                    session.screen = "lost";
                    session.paused = false;
                    session.lossMs = 0;
                    session.message = "";
                    audio.stop();
                    audio.melody("loss");
                    break;
                case "win":
                    progress.outcome(session.game.number, true, event.number);
                    audio.stop();
                    enterPreview(event.number);
                    audio.melody("victory");
                    break;
            }
    }
    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        try {
            scene.create();
        } catch (Throwable error) {
            listener.failure(error);
        }
        lastNanos = 0;
    }
    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        scene.resize(width, height);
    }
    @Override
    public void onDrawFrame(GL10 gl) {
        try {
            long now = System.nanoTime();
            double dt = lastNanos == 0 ? 0 : Math.min(.25, (now - lastNanos) / 1e9);
            lastNanos = now;
            if (foreground && !session.paused) {
                if (calibrating && poses.settledForCalibration(dt)) {
                    calibrating = false;
                    session.game.start();
                    session.screen = "playing";
                    poses.enter(session.game.player().headingTurns);
                    session.camera = poses.camera();
                    accumulator = 0;
                    dt = 0;
                    audio.resume();
                }
                session.titleMs += dt * 1000;
                session.lossMs += dt * 1000;
                session.messageMs = Math.max(0, session.messageMs - dt * 1000);
                if (!session.screen.equals("overview"))
                    session.visualMs += dt * 1000;
                if (session.screen.equals("playing")) {
                    session.camera = poses.camera();
                    session.game.player().headingTurns =
                        session.camera.heading(session.game.player().headingTurns);
                    accumulator += dt;
                    double step = 1 / Game.TICK_HZ;
                    while (accumulator >= step) {
                        session.game.tick();
                        processEvents();
                        accumulator -= step;
                        if (!session.screen.equals("playing"))
                            break;
                    }
                }
            } else if (calibrating) {
                poses.resetCalibration();
            }
            audio.warning((session.screen.equals("playing") || session.screen.equals("overview"))
                && session.game.warning > 0);
            scene.render(session);
            displayedPose = session.camera;
            publish();
        } catch (Throwable error) {
            audio.pause();
            session.paused = true;
            listener.failure(error);
        }
    }
    private void publish() {
        HudView.State state = new HudView.State();
        state.screen = session.screen;
        state.paused = session.paused;
        state.motionReady = poses.ready();
        state.calibrating = calibrating;
        state.lossMs = session.lossMs;
        state.message = session.messageMs > 0 ? session.message : "";
        if (session.game != null) {
            Game g = session.game;
            state.energy = g.energy;
            state.level = g.number;
            state.sentries = g.world.sentryCount;
            state.warning = g.warning;
            state.tick = g.ticks;
            state.lossReason = g.lossReason;
            if (session.screen.equals("playing")) {
                Game.Contact contact = scene.pick(g, session.camera);
                state.valid = g.canUseContact(contact);
                if (contact != null) {
                    World.Entity e = g.world.head(contact.x, contact.y);
                    state.target = e != null                 ? Model.LABELS[e.model]
                        : g.world.flat(contact.x, contact.y) ? "EMPTY SQUARE"
                                                             : "SLOPE";
                }
            }
        }
        listener.presentation(state);
    }
    private void saveNow() {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(session);
            out.flush();
            saved = bytes.toByteArray();
        } catch (IOException ignored) {
        }
    }
    public byte[] save() {
        if (!glPaused) {
            CountDownLatch latch = new CountDownLatch(1);
            queueEvent(() -> {
                saveNow();
                latch.countDown();
            });
            try {
                latch.await(700, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return saved;
    }
    @Override
    public void onPause() {
        foreground(false);
        save();
        super.onPause();
        glPaused = true;
    }
    @Override
    public void onResume() {
        glPaused = false;
        super.onResume();
    }
}
