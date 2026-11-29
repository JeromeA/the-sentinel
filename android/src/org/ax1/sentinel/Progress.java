package org.ax1.sentinel;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

public final class Progress {
    private final SharedPreferences preferences;
    private final TreeSet<Integer> levels = new TreeSet<>();
    public Progress(Context context) {
        this(context, "sentinel.progress.v1");
    }
    Progress(Context context, String name) {
        preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE);
        for (String value : preferences.getStringSet("unlocked", Collections.singleton("0")))
            try {
                int n = Integer.parseInt(value);
                if (n >= 0 && n <= 9999)
                    levels.add(n);
            } catch (NumberFormatException ignored) {
            }
        levels.add(0);
    }
    public synchronized int highest() {
        return levels.last();
    }
    public synchronized List<Integer> levels() {
        return new ArrayList<>(levels);
    }
    public synchronized String result(int level) {
        return preferences.getString("result." + level, "");
    }
    public synchronized void outcome(int level, boolean won, int next) {
        if (won)
            levels.add(next);
        Set<String> saved = new HashSet<>();
        for (int n : levels)
            saved.add(String.valueOf(n));
        preferences.edit()
            .putString("result." + level, won ? "won" : "lost")
            .putStringSet("unlocked", saved)
            .apply();
    }
    public synchronized void reset() {
        levels.clear();
        levels.add(0);
        preferences.edit().clear().putStringSet("unlocked", Collections.singleton("0")).apply();
    }
}
