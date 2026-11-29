package org.ax1.sentinel;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Framework-only landscape activity. No compat, browser or native-library dependency. */
public final class MainActivity extends Activity implements SensorEventListener {
    private final PoseController poses = new PoseController();
    private SensorManager sensors;
    private Sensor orientation;
    private GameView game;
    private HudView hud;
    private AudioPlayer audio;
    private Progress progress;
    private LinearLayout right, toolbar;
    private Button absorb, transfer, pause, center, map, levels;
    private String controlsKey = "";
    private boolean resumed, failed;
    private final float[] sensorMatrix = new float[16], displayMatrix = new float[16],
                          columnMatrix = new float[16];
    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        progress = new Progress(this);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        orientation = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (orientation == null && sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null)
            orientation = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        try {
            Assets assets = new Assets(this);
            audio = new AudioPlayer(this);
            hud = new HudView(this, assets);
            FrameLayout root = new FrameLayout(this);
            root.setBackgroundColor(Color.BLACK);
            game = new GameView(this, assets, poses, audio, progress,
                state == null ? null : state.getByteArray("session"), new GameView.Listener() {
                    @Override
                    public void presentation(HudView.State value) {
                        runOnUiThread(() -> {
                            hud.publish(value);
                            controls(value);
                        });
                    }
                    @Override
                    public void failure(Throwable error) {
                        runOnUiThread(() -> showFailure(error));
                    }
                });
            audio.onFocusLost = () -> game.pauseGame();
            root.addView(game, new FrameLayout.LayoutParams(-1, -1));
            root.addView(hud, new FrameLayout.LayoutParams(-1, -1));
            absorb = action("ABSORB", "absorb");
            FrameLayout.LayoutParams lp =
                new FrameLayout.LayoutParams(dp(112), dp(48), Gravity.BOTTOM | Gravity.LEFT);
            lp.setMargins(dp(8), 0, 0, dp(8));
            root.addView(absorb, lp);
            transfer = action("TRANSFER", "transfer");
            FrameLayout.LayoutParams transferPosition =
                new FrameLayout.LayoutParams(dp(112), dp(48), Gravity.TOP | Gravity.LEFT);
            transferPosition.setMargins(dp(8), dp(36), 0, 0);
            root.addView(transfer, transferPosition);
            right = column();
            right.addView(iconAction(R.drawable.action_tree, "Create tree (1 energy)", "tree"));
            right.addView(iconAction(R.drawable.action_boulder, "Create boulder (2 energy)", "boulder"));
            right.addView(iconAction(R.drawable.action_robot, "Create robot (3 energy)", "robot"));
            right.addView(iconAction(R.drawable.action_hyperspace, "Hyperspace (3 energy)", "hyperspace"));
            FrameLayout.LayoutParams rp =
                new FrameLayout.LayoutParams(dp(56), -2, Gravity.CENTER_VERTICAL | Gravity.RIGHT);
            rp.setMargins(0, 0, dp(8), 0);
            root.addView(right, rp);
            toolbar = row();
            pause = button("PAUSE", () -> {
                if (hud.state().paused)
                    game.resumeGame();
                else
                    pauseMenu();
            });
            center = button("CENTER", () -> game.center());
            map = button("MAP", () -> game.overview());
            levels = button("LEVELS", this::levelMenu);
            toolbar.addView(pause);
            toolbar.addView(center);
            toolbar.addView(map);
            toolbar.addView(levels);
            FrameLayout.LayoutParams tp =
                new FrameLayout.LayoutParams(-2, dp(42), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            tp.topMargin = dp(36);
            root.addView(toolbar, tp);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                if (Build.VERSION.SDK_INT >= 28) {
                    android.view.DisplayCutout cutout = insets.getDisplayCutout();
                    if (cutout != null)
                        v.setPadding(cutout.getSafeInsetLeft(), cutout.getSafeInsetTop(),
                            cutout.getSafeInsetRight(), cutout.getSafeInsetBottom());
                }
                return insets;
            });
            setContentView(root);
            hideBars();
            if (Build.VERSION.SDK_INT >= 33)
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
            if (orientation == null)
                new AlertDialog.Builder(this)
                    .setTitle("Motion aiming unavailable")
                    .setMessage("This game needs a gyroscope and a rotation-vector sensor. You can view "
                        + "landscapes, but this device cannot provide motion aiming.")
                    .setPositiveButton("OK", null)
                    .show();
        } catch (Exception error) {
            showFailure(error);
        }
    }
    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private Button button(String name, Runnable click) {
        Button b = new Button(this);
        b.setText(name);
        b.setTextSize(11);
        b.setTextColor(0xff8cdddd);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(42));
        b.setPadding(dp(8), dp(5), dp(8), dp(5));
        b.setBackground(controlBackground());
        b.setOnClickListener(v -> click.run());
        return b;
    }
    private GradientDrawable controlBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xdc101e29);
        background.setStroke(dp(1), 0xff4a7d88);
        background.setCornerRadius(dp(5));
        return background;
    }
    private Button action(String name, String command) {
        Button b = button(name, () -> {});
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(48)));
        bindAction(b, command);
        return b;
    }
    private ImageButton iconAction(int icon, String description, String command) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setPadding(dp(10), dp(10), dp(10), dp(10));
        b.setBackground(controlBackground());
        b.setContentDescription(description);
        b.setTooltipText(description);
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(dp(56), dp(56));
        position.setMargins(0, dp(4), 0, dp(4));
        b.setLayoutParams(position);
        bindAction(b, command);
        return b;
    }
    private void bindAction(View b, String command) {
        b.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                game.action(command);
                v.setPressed(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL)
                v.setPressed(false);
            return true;
        });
        // Accessibility click sends the same single command.
        b.setOnClickListener(v -> game.action(command));
    }
    private void controls(HudView.State s) {
        String key = s.screen + ":" + s.paused;
        if (key.equals(controlsKey))
            return;
        controlsKey = key;
        boolean playing = s.screen.equals("playing"), overview = s.screen.equals("overview"),
                preview = s.screen.equals("preview");
        absorb.setVisibility(playing && !s.paused ? View.VISIBLE : View.GONE);
        transfer.setVisibility(playing && !s.paused ? View.VISIBLE : View.GONE);
        right.setVisibility(playing && !s.paused ? View.VISIBLE : View.GONE);
        pause.setVisibility(playing || overview ? View.VISIBLE : View.GONE);
        pause.setText(s.paused ? "RESUME" : "PAUSE");
        center.setVisibility(playing && !s.paused ? View.VISIBLE : View.GONE);
        map.setVisibility(playing || overview ? View.VISIBLE : View.GONE);
        map.setText(overview ? "RETURN" : "MAP");
        levels.setVisibility(preview ? View.VISIBLE : View.GONE);
        toolbar.setVisibility(playing || overview || preview ? View.VISIBLE : View.GONE);
    }
    private void pauseMenu() {
        if (game == null)
            return;
        game.pauseGame();
        new AlertDialog.Builder(this)
            .setTitle("Paused")
            .setItems(new String[] {"Resume", "Restart landscape", "Return to title", "Toggle sound"},
                (dialog, which) -> {
                    if (which == 0)
                        game.resumeGame();
                    else if (which == 1)
                        game.restart();
                    else if (which == 2)
                        game.title();
                    else {
                        game.mute();
                        game.resumeGame();
                    }
                })
            .setOnCancelListener(dialog -> {})
            .show();
    }
    private void levelMenu() {
        if (!hud.state().screen.equals("preview"))
            return;
        LinearLayout panel = column();
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = column();
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, dp(240)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                                 .setTitle("Known landscapes")
                                 .setView(panel)
                                 .setNegativeButton("Close", null)
                                 .create();
        Runnable populate = () -> {
            list.removeAllViews();
            View selected = null;
            for (int level : progress.levels()) {
                String result = progress.result(level),
                       marker = result.equals("won") ? "  ✓"
                    : result.equals("lost")          ? "  ✗"
                                                     : "";
                Button b = button(String.format(Locale.ROOT, "%04d", level) + marker, () -> {
                    game.preview(level);
                    dialog.dismiss();
                });
                if (level == hud.state().level) {
                    b.setTextColor(0xffffff55);
                    selected = b;
                }
                list.addView(b, new LinearLayout.LayoutParams(-1, dp(48)));
            }
            if (selected != null) {
                View chosen = selected;
                scroll.post(() -> scroll.smoothScrollTo(0, chosen.getTop()));
            }
        };
        panel.addView(button("RESET SAVED PROGRESS", () -> {
            progress.reset();
            populate.run();
        }));
        populate.run();
        dialog.show();
    }
    private void back() {
        if (hud == null) {
            finish();
            return;
        }
        String screen = hud.state().screen;
        if (screen.equals("playing") || screen.equals("overview")) {
            if (hud.state().paused)
                game.title();
            else
                pauseMenu();
        } else if (!screen.equals("welcome"))
            game.title();
        else
            finish();
    }
    @Override
    public void onBackPressed() {
        back();
    }
    private void hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (game != null)
            game.onResume();
        if (orientation != null)
            sensors.registerListener(this, orientation, 10000);
    }
    @Override
    protected void onPause() {
        resumed = false;
        if (sensors != null)
            sensors.unregisterListener(this);
        if (audio != null)
            audio.pause();
        if (game != null)
            game.onPause();
        super.onPause();
    }
    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (game != null)
            game.foreground(focused && resumed);
        if (focused)
            hideBars();
    }
    @Override
    protected void onSaveInstanceState(Bundle out) {
        if (game != null)
            out.putByteArray("session", game.save());
        super.onSaveInstanceState(out);
    }
    @Override
    protected void onDestroy() {
        if (audio != null)
            audio.release();
        super.onDestroy();
    }
    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
    @Override
    public void onSensorChanged(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(sensorMatrix, event.values);
        int x = SensorManager.AXIS_X, y = SensorManager.AXIS_Y;
        switch (getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90:
                x = SensorManager.AXIS_Y;
                y = SensorManager.AXIS_MINUS_X;
                break;
            case Surface.ROTATION_180:
                x = SensorManager.AXIS_MINUS_X;
                y = SensorManager.AXIS_MINUS_Y;
                break;
            case Surface.ROTATION_270:
                x = SensorManager.AXIS_MINUS_Y;
                y = SensorManager.AXIS_X;
                break;
        }
        SensorManager.remapCoordinateSystem(sensorMatrix, x, y, displayMatrix);
        for (int row = 0; row < 4; row++)
            for (int col = 0; col < 4; col++)
                columnMatrix[col * 4 + row] = displayMatrix[row * 4 + col];
        poses.publish(Quaternion.fromMatrix(columnMatrix));
    }
    private void showFailure(Throwable error) {
        if (failed)
            return;
        failed = true;
        android.util.Log.e("Sentinel", "Unable to run", error);
        if (audio != null)
            audio.pause();
        TextView message = new TextView(this);
        message.setText("Unable to run The Sentinel\n" + error.getMessage());
        message.setTextColor(Color.WHITE);
        message.setBackgroundColor(Color.BLACK);
        message.setPadding(dp(24), dp(24), dp(24), dp(24));
        setContentView(message);
    }
    // Instrumentation uses the same pose boundary as hardware; no production gesture fallback.
    void testPose(Quaternion pose) {
        sensors.unregisterListener(this);
        poses.publish(pose);
    }
    GameView testGameView() {
        return game;
    }
    AudioPlayer testAudio() {
        return audio;
    }
    HudView.State testPresentation() {
        return hud.state();
    }
}
