package org.ax1.sentinel;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import org.json.*;

/** Transparent native canvas HUD; input is handled by the surrounding framework buttons. */
public final class HudView extends View {
    public static final class State {
        public String screen = "welcome", message = "", target = "", lossReason = "";
        public int energy, level, sentries, tick;
        public double warning, lossMs;
        public boolean paused, valid, motionReady, calibrating;
    }
    private final Assets assets;
    private final Paint paint = new Paint();
    private volatile State state = new State();
    private final int first, count, columns, glyphWidth, glyphHeight, tileWidth, tileHeight;
    public HudView(Context context, Assets assets) throws JSONException {
        super(context);
        this.assets = assets;
        setWillNotDraw(false);
        setClickable(false);
        first = assets.fontLayout.getInt("first_character");
        count = assets.fontLayout.getInt("glyph_count");
        columns = assets.fontLayout.getInt("columns");
        glyphWidth = assets.fontLayout.getInt("glyph_width");
        glyphHeight = assets.fontLayout.getInt("glyph_height");
        tileWidth = assets.iconLayout.getInt("tile_width");
        tileHeight = assets.iconLayout.getInt("tile_height");
    }
    public State state() {
        return state;
    }
    public void publish(State value) {
        state = value;
        postInvalidateOnAnimation();
    }
    private void rect(Canvas c, float x, float y, float w, float h, int color) {
        paint.setColor(color);
        paint.setColorFilter(null);
        c.drawRect(x, y, x + w, y + h, paint);
    }
    private void text(Canvas c, String value, float x, float y, int color, float size, boolean centered) {
        String text = value.toUpperCase(java.util.Locale.ROOT);
        if (centered)
            x -= text.length() * size / 2;
        paint.setColor(Color.WHITE);
        paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        paint.setFilterBitmap(false);
        for (int i = 0; i < text.length(); i++) {
            int n = text.charAt(i) - first;
            if (n < 0 || n >= count)
                n = '?' - first;
            int left = n % columns * glyphWidth, top = n / columns * glyphHeight;
            c.drawBitmap(assets.font, new Rect(left, top, left + glyphWidth, top + glyphHeight),
                new RectF(x + i * size, y, x + (i + 1) * size, y + size), paint);
        }
        paint.setColorFilter(null);
    }
    private void tile(Canvas c, String name, float x, float y) {
        JSONArray names = assets.iconLayout.optJSONArray("tiles");
        int index = 0;
        for (int i = 0; i < names.length(); i++)
            if (name.equals(names.optJSONObject(i).optString("name")))
                index = i;
        paint.setColorFilter(null);
        paint.setColor(Color.WHITE);
        paint.setFilterBitmap(false);
        c.drawBitmap(assets.icons, new Rect(index * tileWidth, 0, (index + 1) * tileWidth, tileHeight),
            new RectF(x, y, x + 16, y + 16), paint);
    }
    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        State s = state;
        float scale = Math.min(getWidth() / 640f, getHeight() / 400f);
        float w = getWidth() / scale, h = getHeight() / scale;
        c.save();
        c.scale(scale, scale);
        if (s.screen.equals("welcome")) {
            text(c, "THE SENTINEL REMASTER", w / 2, h - 52, 0xff55ffff, 14, true);
            text(c, "TAP TO BEGIN", w / 2, h - 26, Color.WHITE, 11, true);
        } else if (s.screen.equals("preview")) {
            rect(c, 0, 0, w, 34, 0xe6000013);
            text(c, String.format(java.util.Locale.ROOT, "LANDSCAPE %04d", s.level), 12, 11, Color.WHITE, 11,
                false);
            text(c, s.sentries == 1 ? "ONE SENTINEL" : "SENTINEL + " + (s.sentries - 1) + " SENTRIES",
                w - 150, 12, 0xff55ffff, 8, false);
            rect(c, w / 2 - 220, h - 53, 440, 40, 0xe6000013);
            text(c,
                s.calibrating       ? "HOLD THE PHONE HORIZONTALLY"
                    : s.motionReady ? "TAP TO ENTER YOUR ROBOT"
                                    : "WAITING FOR MOTION SENSOR",
                w / 2, h - 43, 0xffffff55, 11, true);
            text(c, s.calibrating ? "POINT STRAIGHT AHEAD AND HOLD STEADY" : "MOVE THE PHONE TO LOOK AND AIM",
                w / 2, h - 24, Color.WHITE, 8, true);
        } else if (s.screen.equals("lost")) {
            double p = Math.max(0, Math.min(1, (s.lossMs - 1000) / 2000));
            p = p * p * (3 - 2 * p);
            if (p > 0)
                rect(c, 0, 0, w, h, ((int) (p * 255)) << 24);
            text(c, s.lossReason, w / 2, h - 70, 0xffdddddd, Math.min(11, w / (s.lossReason.length() + 3)),
                true);
            text(c, "TAP TO RETRY - BACK FOR TITLE", w / 2, h - 28, Color.WHITE, 9, true);
        } else {
            rect(c, 0, 0, w, 32, Color.BLACK);
            int energy = s.energy;
            float x = 8;
            int[] value = {15, 3, 2, 1};
            String[][] tiles = {
                {"golden_robot"}, {"robot"}, {"boulder_left", "boulder_right"}, {"tree_left", "tree_right"}};
            for (int i = 0; i < value.length; i++)
                while (energy >= value[i]) {
                    for (int part = 0; part < tiles[i].length; part++)
                        tile(c, tiles[i][part], x + part * 16, 8);
                    x += 24;
                    energy -= value[i];
                }
            text(c, String.valueOf(s.energy), 150, 10, 0xffffff55, 11, false);
            text(c, "SEEN", w - 184, 12, 0xffaaaaaa, 8, false);
            rect(c, w - 144, 8, 136, 16, 0xff444444);
            rect(c, w - 142, 10, 132, 12, 0xff111111);
            if (s.warning > 0) {
                int blocks = s.warning > .5 ? 4 : 2;
                long noise = (s.tick + 1) * 0x75843239L;
                for (int block = 0; block < blocks; block++)
                    for (int row = 0; row < 4; row++)
                        for (int half = 0; half < 2; half++) {
                            noise = (noise * 5) & 0xffffffffL;
                            float px = w - 142 + block * 33 + half * 16 + ((noise >>> 16) & 3) * 3;
                            rect(c, px, 10 + row * 3, 3, 2, 0xffffff55);
                        }
            }
            if (s.screen.equals("playing")) {
                int color = s.valid ? 0xff55ffff : Color.WHITE;
                paint.setColor(color);
                paint.setColorFilter(null);
                for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    float cx = w / 2, cy = h / 2, bx = cx + d[0] * 8, by = cy + d[1] * 8;
                    Path p = new Path();
                    p.moveTo(cx + d[0] * 2, cy + d[1] * 2);
                    p.lineTo(bx - d[1] * 2, by + d[0] * 2);
                    p.lineTo(bx + d[1] * 2, by - d[0] * 2);
                    p.close();
                    c.drawPath(p, paint);
                }
                if (!s.target.isEmpty())
                    text(c, s.target, w / 2, h / 2 + 28, s.valid ? 0xff55ffff : 0xffaaaaaa, 9, true);
            } else
                text(c, "OVERVIEW - TAP MAP TO RETURN", w / 2, h - 26, 0xffffff55, 10, true);
            if (s.paused) {
                rect(c, 0, 0, w, h, 0x99000000);
                text(c, "PAUSED", w / 2, h / 2 - 15, 0xff55ffff, 22, true);
            }
        }
        if (!s.message.isEmpty()) {
            rect(c, w / 2 - 270, 42, 540, 26, 0xdd000000);
            text(c, s.message, w / 2, 50, 0xffffff55, Math.min(10, 520f / Math.max(1, s.message.length())),
                true);
        }
        c.restore();
    }
}
