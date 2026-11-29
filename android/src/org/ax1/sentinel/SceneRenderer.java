package org.ax1.sentinel;

import static android.opengl.GLES30.*;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.opengl.*;
import android.opengl.Matrix;
import java.nio.*;
import java.util.*;

/** Small game renderer: cached meshes, original palettes and CPU supporting-surface picking. */
public final class SceneRenderer {
    private final Context context;
    public final Assets assets;
    private int program, textureProgram, width = 1, height = 1, background;
    private final float[] projection = new float[16], view = new float[16], model = new float[16],
                          mv = new float[16], mvp = new float[16];
    private final Geometry[] models = new Geometry[7], titleModels = new Geometry[2];
    private Geometry terrain;
    private Game builtGame;
    private String backgroundKey = "";
    private long scatterState = 0x75843239L;
    private Bitmap stars;
    private final double[] shownYaw = new double[64], targetYaw = new double[64], turnFrom = new double[64],
                           turnDelta = new double[64], turnStarted = new double[64];
    private final int[] shownModel = new int[64];
    private final FloatBuffer quad = buffer(new float[] {-1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0});
    private static final int[] FIRST = {3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
    private static final int[][] FILLS = {{3, 3}, {0, 0}, {0, 2}, {2, 0}, {2, 0}, {2, 2}, {0, 2}, {2, 0},
        {1, 1}, {0, 0}, {2, 0}, {0, 2}, {0, 0}, {2, 2}, {2, 2}, {0, 2}};
    static final class Geometry {
        int vbo, count;
        float[] vertices;
        int[] first, second;
        boolean terrain;
        Geometry(float[] vertices, int[] first, int[] second, boolean terrain) {
            this.vertices = vertices;
            this.first = first;
            this.second = second;
            this.terrain = terrain;
        }
    }
    public SceneRenderer(Context context, Assets assets) {
        this.context = context;
        this.assets = assets;
        Arrays.fill(shownModel, -1);
    }
    private static FloatBuffer buffer(float[] data) {
        FloatBuffer b =
            ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(data).position(0);
        return b;
    }
    private static int shader(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        int[] ok = new int[1];
        glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0)
            throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }
    private static int program(String vertex, String fragment) {
        int p = glCreateProgram(), v = shader(GL_VERTEX_SHADER, vertex),
            f = shader(GL_FRAGMENT_SHADER, fragment);
        glAttachShader(p, v);
        glAttachShader(p, f);
        glLinkProgram(p);
        int[] ok = new int[1];
        glGetProgramiv(p, GL_LINK_STATUS, ok, 0);
        glDeleteShader(v);
        glDeleteShader(f);
        if (ok[0] == 0)
            throw new IllegalStateException(glGetProgramInfoLog(p));
        return p;
    }
    public void create() {
        program = program(
            "#version 300 es\nprecision highp float;layout(location=0)in vec3 p;layout(location=1)in vec3 "
            + "a;layout(location=2)in vec3 b;layout(location=3)in vec3 e;uniform mat4 mvp;uniform mat4 "
            + "mv;out vec3 first;out vec3 second;out vec3 boundary;out float range;void "
            + "main(){first=a;second=b;boundary=e;range=length((mv*vec4(p,1)).xyz);gl_Position=mvp*vec4(p,1);"
            + "}",
            "#version 300 es\nprecision highp float;in vec3 first;in vec3 second;in vec3 boundary;in float "
            + "range;uniform float terrain;uniform float shade;out vec4 outColor;vec3 encode(vec3 c){return "
            + "mix(12.92*c,1.055*pow(max(c,vec3(0)),vec3(1.0/2.4))-.055,step(vec3(.0031308),c));}void "
            + "main(){vec3 pixels=boundary/max(fwidth(boundary),vec3(.000001));float "
            + "blend=terrain>.5?1.0-clamp(.925-min(pixels.x,min(pixels.y,pixels.z)),0.0,1.0):.5;vec3 "
            + "c=mix(first,second,blend);c*=1.0-smoothstep(14.0,65.0,range)*.65*shade;outColor=vec4(encode(c)"
            + ",1);}");
        textureProgram = program("#version 300 es\nlayout(location=0)in vec2 p;layout(location=1)in vec2 "
                                 + "uv;out vec2 v;void main(){gl_Position=vec4(p,0,1);v=uv;}",
            "#version 300 es\nprecision mediump float;in vec2 v;uniform sampler2D image;out vec4 color;void "
            + "main(){color=texture(image,v);}");
        for (int i = 0; i < 7; i++)
            models[i] = modelGeometry(i, false);
        titleModels[0] = modelGeometry(Model.SENTINEL, true);
        titleModels[1] = modelGeometry(Model.PEDESTAL, true);
        builtGame = null;
        terrain = null;
        background = 0;
        backgroundKey = "";
        Arrays.fill(shownModel, -1);
    }
    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        backgroundKey = "";
    }
    private Geometry modelGeometry(int id, boolean title) {
        Assets.Mesh mesh = assets.models[id];
        List<Float> positions = new ArrayList<>();
        List<Integer> a = new ArrayList<>(), b = new ArrayList<>();
        for (int face = 0; face < mesh.faces.length; face++) {
            int first = mesh.pairs[face][0], second = mesh.pairs[face][1];
            if (title) {
                int color = second;
                if (id == Model.SENTINEL) {
                    if (color == 9)
                        color = 15;
                    if (face == 15)
                        color = 4;
                } else {
                    if (face == 2)
                        color = 3;
                    if (face == 6)
                        color = 2;
                    if (face == 7)
                        color = 8;
                }
                first = second = color;
            }
            int[] loop = mesh.faces[face];
            for (int k = 1; k + 1 < loop.length; k++)
                for (int index : new int[] {loop[0], loop[k], loop[k + 1]}) {
                    for (float n : mesh.vertices[index])
                        positions.add(n);
                    a.add(first);
                    b.add(second);
                }
        }
        return geometry(positions, a, b, false);
    }
    private static Geometry geometry(
        List<Float> positions, List<Integer> a, List<Integer> b, boolean terrain) {
        float[] data = new float[positions.size()];
        int[] first = new int[a.size()], second = new int[b.size()];
        for (int i = 0; i < data.length; i++)
            data[i] = positions.get(i);
        for (int i = 0; i < a.size(); i++) {
            first[i] = a.get(i);
            second[i] = b.get(i);
        }
        return new Geometry(data, first, second, terrain);
    }
    private void build(Game game) {
        if (terrain != null && terrain.vbo != 0)
            glDeleteBuffers(1, new int[] {terrain.vbo}, 0);
        List<Float> p = new ArrayList<>();
        List<Integer> a = new ArrayList<>(), b = new ArrayList<>();
        World w = game.world;
        for (int y = 0; y < World.CELLS; y++)
            for (int x = 0; x < World.CELLS; x++) {
                int shape = w.shape(x, y);
                float[][] points = {{x, w.height(x, y), -y}, {x + 1, w.height(x + 1, y), -y},
                    {x, w.height(x, y + 1), -y - 1}, {x + 1, w.height(x + 1, y + 1), -y - 1}};
                int[][] triangles = World.diagonalBC(shape) ? new int[][] {{0, 2, 1}, {1, 2, 3}}
                                                            : new int[][] {{0, 3, 1}, {0, 2, 3}};
                for (int t = 0; t < 2; t++)
                    for (int index : triangles[t]) {
                        for (float v : points[index])
                            p.add(v);
                        a.add(shape == 0 ? ((x ^ y) & 1) != 0 ? 1 : 3 : FIRST[shape]);
                        b.add(shape == 0 ? ((x ^ y) & 1) != 0 ? 1 : 3 : FILLS[shape][t]);
                    }
            }
        terrain = geometry(p, a, b, true);
        builtGame = game;
        Arrays.fill(shownModel, -1);
        if (stars != null)
            stars.recycle();
        stars = null;
        backgroundKey = "";
    }
    private void upload(Geometry geometry, int[] palette) {
        if (geometry.vbo != 0)
            glDeleteBuffers(1, new int[] {geometry.vbo}, 0);
        int n = geometry.vertices.length / 3;
        float[] data = new float[n * 12];
        for (int i = 0; i < n; i++) {
            int at = i * 12;
            System.arraycopy(geometry.vertices, i * 3, data, at, 3);
            float[] a = Palettes.color(palette[geometry.first[i]]),
                    b = Palettes.color(palette[geometry.second[i]]);
            System.arraycopy(a, 0, data, at + 3, 3);
            System.arraycopy(b, 0, data, at + 6, 3);
            if (geometry.terrain) {
                int cell = i / 6, triangle = (i / 3) % 2, corner = i % 3, x = cell % 31, y = cell / 31,
                    shape = builtGame.world.shape(x, y);
                int hidden = World.diagonalBC(shape) ? (triangle == 0 ? 0 : 2) : (triangle == 0 ? 2 : 1);
                for (int edge = 0; edge < 3; edge++)
                    data[at + 9 + edge] =
                        (World.singleQuad(shape) && edge == hidden) || edge == corner ? 1 : 0;
            }
        }
        int[] id = new int[1];
        glGenBuffers(1, id, 0);
        geometry.vbo = id[0];
        geometry.count = n;
        glBindBuffer(GL_ARRAY_BUFFER, geometry.vbo);
        glBufferData(GL_ARRAY_BUFFER, data.length * 4, buffer(data), GL_STATIC_DRAW);
    }
    private String paletteKey = "";
    private void palette(Session session) {
        boolean title = session.screen.equals("welcome");
        int variant = session.game == null ? 0 : Math.max(0, session.game.world.sentryCount - 1) & 7;
        String key = title + ":" + variant;
        if (key.equals(paletteKey) && models[0].vbo != 0 && (terrain == null || terrain.vbo != 0))
            return;
        int[] colors = Palettes.scene(title, variant);
        for (Geometry g : models)
            upload(g, colors);
        if (terrain != null)
            upload(terrain, colors);
        for (Geometry g : titleModels)
            upload(g, Palettes.scene(true, 0));
        paletteKey = key;
    }
    private void draw(Geometry geometry, boolean shaded) {
        glUseProgram(program);
        Matrix.multiplyMM(mv, 0, view, 0, model, 0);
        Matrix.multiplyMM(mvp, 0, projection, 0, mv, 0);
        glUniformMatrix4fv(glGetUniformLocation(program, "mv"), 1, false, mv, 0);
        glUniformMatrix4fv(glGetUniformLocation(program, "mvp"), 1, false, mvp, 0);
        glUniform1f(glGetUniformLocation(program, "terrain"), geometry.terrain ? 1 : 0);
        glUniform1f(glGetUniformLocation(program, "shade"), shaded ? 1 : 0);
        glBindBuffer(GL_ARRAY_BUFFER, geometry.vbo);
        for (int i = 0; i < 4; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i, 3, GL_FLOAT, false, 48, i * 12);
        }
        glDrawArrays(GL_TRIANGLES, 0, geometry.count);
        for (int i = 0; i < 4; i++)
            glDisableVertexAttribArray(i);
    }
    private Bitmap titleBitmap() {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint();
        int[] palette = Palettes.scene(true, 0);
        paint.setShader(new LinearGradient(0, 0, 0, height, palette[0], palette[7], Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);
        Drawable mountains = context.getDrawable(R.drawable.title_mountains);
        mountains.setBounds(0, 0, width, height);
        mountains.draw(canvas);
        boolean[] foreground = new boolean[64000], mask;
        for (int i = 0; i < 64000; i++)
            foreground[i] = i < 320 * 157 ? assets.title[i] != assets.sky[i]
                                          : assets.title[i] != 0 && assets.title[i] != 7;
        mask = foreground.clone();
        for (int y = 1; y < 199; y++)
            for (int x = 1; x < 319; x++) {
                int at = y * 320 + x;
                if (foreground[at])
                    continue;
                int neighbors = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++)
                        if (foreground[at + dy * 320 + dx])
                            neighbors++;
                if (neighbors >= 5)
                    mask[at] = true;
            }
        int[] pixels = new int[64000];
        for (int y = 0; y < 150; y++)
            for (int x = 0; x < 260; x++)
                if (mask[y * 320 + x])
                    pixels[y * 320 + x] = palette[assets.title[y * 320 + x]];
        Bitmap letters = Bitmap.createBitmap(pixels, 320, 200, Bitmap.Config.ARGB_8888);
        paint.setFilterBitmap(false);
        canvas.drawBitmap(letters, null, new Rect(0, 0, width, height), paint);
        letters.recycle();
        return bitmap;
    }
    private Bitmap starBitmap() {
        if (stars != null)
            return stars;
        int[] pixels = new int[64000];
        Arrays.fill(pixels, 0xff000000);
        int color = Palettes.scene(false, 0)[14];
        for (int i = 0; i < 150; i++) {
            scatterState = (scatterState * 5) & 0xffffffffL;
            int at = (int) (scatterState >>> 16);
            if (at < 64000)
                pixels[at] = color;
        }
        stars = Bitmap.createBitmap(pixels, 320, 200, Bitmap.Config.ARGB_8888);
        return stars;
    }
    private Bitmap skyBitmap(int variant) {
        int[] colors = Palettes.scene(false, variant), pixels = new int[200];
        for (int y = 0; y < 200; y++) {
            int rgb = 0xff000000;
            for (int shift : new int[] {16, 8, 0})
                rgb |= Math.round(((colors[0] >>> shift) & 255) * (1 - y / 199f)
                           + ((colors[7] >>> shift) & 255) * y / 199f)
                    << shift;
            pixels[y] = rgb;
        }
        return Bitmap.createBitmap(pixels, 1, 200, Bitmap.Config.ARGB_8888);
    }
    private void background(Session session) {
        int variant = session.game == null ? 0 : Math.max(0, session.game.world.sentryCount - 1) & 7;
        String mode = session.screen.equals("welcome")                          ? "title"
            : session.screen.equals("preview") || session.screen.equals("lost") ? "stars"
                                                                                : "sky";
        String key = mode + ":" + variant + ":" + width + ":" + height;
        if (!key.equals(backgroundKey)) {
            if (background != 0)
                glDeleteTextures(1, new int[] {background}, 0);
            int[] id = new int[1];
            glGenTextures(1, id, 0);
            background = id[0];
            glBindTexture(GL_TEXTURE_2D, background);
            Bitmap image = mode.equals("title") ? titleBitmap()
                : mode.equals("stars")          ? starBitmap()
                                                : skyBitmap(variant);
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, image, 0);
            int filter = mode.equals("sky") ? GL_LINEAR : GL_NEAREST;
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            if (image != stars)
                image.recycle();
            backgroundKey = key;
        }
        glDisable(GL_DEPTH_TEST);
        glUseProgram(textureProgram);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glBindTexture(GL_TEXTURE_2D, background);
        quad.position(0);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 16, quad);
        quad.position(2);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, 16, quad);
        glUniform1i(glGetUniformLocation(textureProgram, "image"), 0);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        glDisableVertexAttribArray(0);
        glDisableVertexAttribArray(1);
        glEnable(GL_DEPTH_TEST);
    }
    public void render(Session session) {
        glViewport(0, 0, width, height);
        glClearColor(0, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        glDisable(GL_CULL_FACE);
        glDisable(GL_BLEND);
        if (session.game != null && builtGame != session.game)
            build(session.game);
        palette(session);
        background(session);
        Matrix.perspectiveM(projection, 0, 62, (float) width / height, .015f, 150);
        if (session.screen.equals("welcome")) {
            float fov = (float) (2 * Math.atan(100 / (91.8 * 5.73)) * 180 / Math.PI);
            Matrix.perspectiveM(projection, 0, fov, (float) width / height, .015f, 150);
            projection[8] = -.8f;
            projection[9] = .565f;
            Matrix.setIdentityM(view, 0);
            double elapsed = Math.max(0, session.titleMs - 200), angle = 40.0 / 256 * Game.TAU, offset;
            if (elapsed < 400)
                offset = -angle * (1 - elapsed / 400);
            else if (elapsed < 700) {
                double t = (elapsed - 400) / 300;
                offset = .5 * angle * 300 / (400 * Game.TAU) * Math.exp(-2 * t) * Math.sin(t * Game.TAU)
                    * Math.pow(1 - t, 2);
            } else
                offset = 0;
            for (int i = 0; i < 2; i++) {
                Matrix.setIdentityM(model, 0);
                Matrix.translateM(model, 0, 0, i == 0 ? .875f : -.125f, -5.73f);
                Matrix.rotateM(model, 0, (float) ((i == 0 ? 2.806 + offset : -.35) * 180 / Math.PI), 0, 1, 0);
                draw(titleModels[i], false);
            }
            return;
        }
        if (session.game == null)
            return;
        Game game = session.game;
        if (session.screen.equals("lost")) {
            Matrix.setLookAtM(view, 0, 0, -.05f, 2.15f, 0, -.32f, 0, 0, 1, 0);
            Matrix.setIdentityM(model, 0);
            Matrix.rotateM(model, 0, 180, 0, 1, 0);
            draw(models[game.lossModel], false);
            return;
        }
        if (session.screen.equals("playing")) {
            System.arraycopy(session.camera.inverse().matrix(), 0, view, 0, 16);
            World.Entity p = game.player();
            Matrix.translateM(view, 0, -p.x - .5f, -(float) p.elevation, p.y + .5f);
        } else {
            double angle = session.screen.equals("overview") ? .4 : session.visualMs * .00007;
            Matrix.setLookAtM(view, 0, (float) (15.5 + Math.sin(angle) * 27), 29,
                (float) (-15.5 + Math.cos(angle) * 27), 15.5f, 4, -15.5f, 0, 1, 0);
        }
        Matrix.setIdentityM(model, 0);
        draw(terrain, true);
        for (World.Entity e : game.world.objects)
            if (e != null && (!session.screen.equals("playing") || e.id != game.playerId)) {
                double yaw = -e.headingTurns * Game.TAU;
                if (shownModel[e.id] != e.model) {
                    shownModel[e.id] = e.model;
                    shownYaw[e.id] = targetYaw[e.id] = yaw;
                    turnDelta[e.id] = 0;
                }
                if (yaw != targetYaw[e.id] && Model.enemy(e.model)) {
                    turnFrom[e.id] = shownYaw[e.id];
                    turnDelta[e.id] =
                        Math.atan2(Math.sin(yaw - shownYaw[e.id]), Math.cos(yaw - shownYaw[e.id]));
                    turnStarted[e.id] = session.visualMs;
                }
                targetYaw[e.id] = yaw;
                double t = Math.min(1, (session.visualMs - turnStarted[e.id]) / 256);
                shownYaw[e.id] =
                    Model.enemy(e.model) && turnDelta[e.id] != 0 ? turnFrom[e.id] + turnDelta[e.id] * t : yaw;
                Matrix.setIdentityM(model, 0);
                Matrix.translateM(model, 0, e.x + .5f, (float) e.elevation, -e.y - .5f);
                Matrix.rotateM(model, 0, (float) (shownYaw[e.id] * 180 / Math.PI), 0, 1, 0);
                draw(models[e.model], true);
            }
    }
    public Game.Contact pick(Game game, Quaternion pose) {
        if (game == null || terrain == null || builtGame != game)
            return null;
        World.Entity player = game.player();
        double[] o = {player.x + .5, player.elevation, -player.y - .5}, d = pose.rotate(0, 0, -1);
        double nearest = 100;
        int cellX = -1, cellY = -1, support = -1;
        float[] p = terrain.vertices;
        for (int at = 0; at < p.length; at += 9) {
            int cell = at / 18, x = cell % 31, y = cell / 31;
            if (x == player.x && y == player.y)
                continue;
            double distance = Raycast.triangle(o, d, p[at], p[at + 1], p[at + 2], p[at + 3], p[at + 4],
                p[at + 5], p[at + 6], p[at + 7], p[at + 8]);
            if (distance < nearest) {
                nearest = distance;
                cellX = x;
                cellY = y;
                support = -1;
            }
        }
        for (World.Entity e : game.world.objects)
            if (e != null && Model.support(e.model) && (e.x != player.x || e.y != player.y)) {
                Assets.Mesh mesh = assets.models[e.model];
                double yaw = -e.headingTurns * Game.TAU, c = Math.cos(yaw), s = Math.sin(yaw);
                for (int[] face : mesh.faces)
                    for (int k = 1; k + 1 < face.length; k++) {
                        float[] a = mesh.vertices[face[0]], b = mesh.vertices[face[k]],
                                v = mesh.vertices[face[k + 1]];
                        double distance = Raycast.triangle(o, d, c * a[0] + s * a[2] + e.x + .5,
                            a[1] + e.elevation, -s * a[0] + c * a[2] - e.y - .5,
                            c * b[0] + s * b[2] + e.x + .5, b[1] + e.elevation,
                            -s * b[0] + c * b[2] - e.y - .5, c * v[0] + s * v[2] + e.x + .5,
                            v[1] + e.elevation, -s * v[0] + c * v[2] - e.y - .5);
                        if (distance < nearest) {
                            nearest = distance;
                            cellX = e.x;
                            cellY = e.y;
                            support = e.id;
                        }
                    }
            }
        if (cellX < 0)
            return null;
        Game.Contact contact = new Game.Contact();
        contact.x = cellX;
        contact.y = cellY;
        contact.supportId = support;
        contact.downward = d[1] < 0;
        contact.kind = support < 0                               ? "ground"
            : game.world.objects[support].model == Model.BOULDER ? "boulder"
                                                                 : "pedestal";
        contact.point = new Game.Point(o[0] + d[0] * nearest, -o[2] - d[2] * nearest, o[1] + d[1] * nearest);
        return contact;
    }
}
