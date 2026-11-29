package org.ax1.sentinel;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.util.*;

/** Named native playback. No sequencer and no access to the game's random stream. */
public final class AudioPlayer {
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SoundPool effects;
    private final Map<String, Integer> sounds = new HashMap<>();
    private final Set<Integer> loaded = new HashSet<>(), streams = new LinkedHashSet<>();
    private final AudioManager manager;
    private final AudioFocusRequest focus;
    private MediaPlayer music;
    private boolean paused, muted, warning, released;
    private volatile int warningStream;
    int testWarningStream() {
        return warningStream;
    }
    MediaPlayer testMusic() {
        return music;
    }
    public Runnable onFocusLost;
    public AudioPlayer(Context context) {
        this.context = context;
        AudioAttributes attributes = new AudioAttributes.Builder()
                                         .setUsage(AudioAttributes.USAGE_GAME)
                                         .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                         .build();
        effects = new SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attributes).build();
        effects.setOnLoadCompleteListener((pool, id, status) -> {
            if (status == 0) {
                loaded.add(id);
                updateWarning();
            }
        });
        for (String name : new String[] {"sentry_rotation", "meanie_rotation", "action_success", "warning",
                 "energy_drain", "invalid_action"})
            sounds.put(name, effects.load(context, resource(name), 1));
        manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attributes)
                    .setOnAudioFocusChangeListener(
                        change
                        -> {
                            if (change < 0) {
                                pause();
                                if (onFocusLost != null)
                                    onFocusLost.run();
                            }
                        },
                        handler)
                    .build();
    }
    private int resource(String name) {
        return context.getResources().getIdentifier(name, "raw", context.getPackageName());
    }
    private void run(Runnable command) {
        if (Looper.myLooper() == Looper.getMainLooper())
            command.run();
        else
            handler.post(command);
    }
    private float volume() {
        return muted ? 0 : 1;
    }
    public void effect(String name) {
        run(() -> {
            if (released || paused)
                return;
            Integer id = sounds.get(name);
            if (id == null || !loaded.contains(id))
                return;
            int stream = effects.play(id, volume(), volume(), 1, 0, 1);
            if (stream != 0)
                streams.add(stream);
            // SoundPool has no completion callback; older IDs cannot still be among its eight live streams.
            while (streams.size() > 32)
                streams.remove(streams.iterator().next());
        });
    }
    public void melody(String name) {
        run(() -> {
            if (released)
                return;
            stopMusic();
            stopWarning();
            manager.requestAudioFocus(focus);
            music = MediaPlayer.create(context, resource(name));
            if (music == null)
                return;
            music.setVolume(volume(), volume());
            music.setOnCompletionListener(player -> {
                if (player == music) {
                    stopMusic();
                    updateWarning();
                }
            });
            if (!paused)
                music.start();
        });
    }
    private void stopMusic() {
        if (music != null) {
            music.release();
            music = null;
        }
    }
    private void stopWarning() {
        if (warningStream != 0) {
            effects.stop(warningStream);
            streams.remove(warningStream);
            warningStream = 0;
        }
    }
    private void updateWarning() {
        if (released)
            return;
        Integer id = sounds.get("warning");
        if (!warning || music != null) {
            stopWarning();
            return;
        }
        if (paused)
            return; // SoundPool owns the paused stream position.
        if (warningStream == 0 && id != null && loaded.contains(id))
            warningStream = effects.play(id, volume(), volume(), 2, -1, 1);
    }
    public void warning(boolean active) {
        run(() -> {
            warning = active;
            updateWarning();
        });
    }
    public void mute(boolean value) {
        run(() -> {
            muted = value;
            if (music != null)
                music.setVolume(volume(), volume());
            for (int stream : streams)
                effects.setVolume(stream, volume(), volume());
            if (warningStream != 0)
                effects.setVolume(warningStream, volume(), volume());
        });
    }
    public void pause() {
        run(() -> {
            if (released || paused)
                return;
            paused = true;
            effects.autoPause();
            if (music != null && music.isPlaying())
                music.pause();
            manager.abandonAudioFocusRequest(focus);
        });
    }
    public void resume() {
        run(() -> {
            if (released)
                return;
            manager.requestAudioFocus(focus);
            paused = false;
            effects.autoResume();
            if (music != null && !music.isPlaying())
                music.start();
            updateWarning();
        });
    }
    public void stop() {
        run(() -> {
            if (released)
                return;
            stopMusic();
            stopWarning();
            for (int stream : streams)
                effects.stop(stream);
            streams.clear();
            warning = false;
        });
    }
    public void release() {
        run(() -> {
            if (released)
                return;
            stopMusic();
            effects.release();
            manager.abandonAudioFocusRequest(focus);
            released = true;
        });
    }
}
