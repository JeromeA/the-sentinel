package org.ax1.sentinel;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Native decoders for the shared editable source artwork. */
public final class Assets {
    public final Mesh[] models = new Mesh[7];
    public final Bitmap font, icons;
    public final JSONObject fontLayout, iconLayout;
    public final int[] title, sky;
    public static final class Mesh {
        public float[][] vertices;
        public int[][] faces, pairs;
    }
    public Assets(Context context) throws Exception {
        for (int i = 0; i < 7; i++) {
            JSONObject meta = json(context, "models/" + Model.FILES[i] + ".json");
            Mesh mesh = ply(bytes(context, "models/" + meta.getString("mesh")));
            JSONArray faces = meta.getJSONArray("faces");
            mesh.pairs = new int[faces.length()][2];
            for (int j = 0; j < faces.length(); j++) {
                JSONArray pair = faces.getJSONObject(j).getJSONArray("palette_pair");
                mesh.pairs[j][0] = pair.getInt(0);
                mesh.pairs[j][1] = pair.getInt(1);
            }
            if (mesh.faces.length != faces.length())
                throw new IOException("Model face metadata mismatch");
            models[i] = mesh;
        }
        fontLayout = json(context, "images/font.json");
        iconLayout = json(context, "images/icons.json");
        Bitmap source = bitmap(context, "images/" + fontLayout.getString("file"));
        int[] data = new int[source.getWidth() * source.getHeight()];
        source.getPixels(data, 0, source.getWidth(), 0, 0, source.getWidth(), source.getHeight());
        for (int i = 0; i < data.length; i++)
            data[i] = ((data[i] >>> 16) & 255) > 127 ? 0xffffffff : 0x00ffffff;
        font = Bitmap.createBitmap(data, source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        source.recycle();
        JSONArray banks = iconLayout.getJSONArray("banks");
        JSONObject bank = null;
        for (int i = 0; i < banks.length(); i++)
            if (banks.getJSONObject(i).getString("layout").equals("packed"))
                bank = banks.getJSONObject(i);
        if (bank == null)
            throw new IOException("No packed icon bank");
        source = bitmap(context, "images/" + bank.getString("file"));
        data = new int[source.getWidth() * source.getHeight()];
        source.getPixels(data, 0, source.getWidth(), 0, 0, source.getWidth(), source.getHeight());
        JSONArray swatches = bank.getJSONArray("palette");
        int[] palette = Palettes.scene(false, 0);
        for (int i = 0; i < data.length; i++)
            for (int j = 0; j < swatches.length(); j++) {
                JSONArray rgb = swatches.getJSONArray(j);
                int color = 0xff000000 | (rgb.getInt(0) << 16) | (rgb.getInt(1) << 8) | rgb.getInt(2);
                if (data[i] == color) {
                    data[i] = palette[j];
                    break;
                }
            }
        icons = Bitmap.createBitmap(data, source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        source.recycle();
        title = resource(bytes(context, "original/Tfinal.bin"));
        sky = resource(bytes(context, "original/Skybox.bin"));
    }
    private static byte[] bytes(Context c, String name) throws IOException {
        try (InputStream in = c.getAssets().open(name);
            ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) >= 0)
                out.write(b, 0, n);
            return out.toByteArray();
        }
    }
    private static JSONObject json(Context c, String name) throws Exception {
        return new JSONObject(new String(bytes(c, name), StandardCharsets.UTF_8));
    }
    private static Bitmap bitmap(Context c, String name) throws IOException {
        try (InputStream in = c.getAssets().open(name)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            Bitmap b = BitmapFactory.decodeStream(in, null, options);
            if (b == null)
                throw new IOException("Invalid PNG " + name);
            return b;
        }
    }
    static int[] resource(byte[] raw) throws IOException {
        if (raw.length != 32000)
            throw new IOException("Invalid planar resource");
        int[] pixels = new int[64000];
        for (int group = 0; group < 4000; group++) {
            int at = group * 8, p0 = ((raw[at] & 255) << 8) | (raw[at + 1] & 255),
                p1 = ((raw[at + 2] & 255) << 8) | (raw[at + 3] & 255),
                p2 = ((raw[at + 4] & 255) << 8) | (raw[at + 5] & 255),
                p3 = ((raw[at + 6] & 255) << 8) | (raw[at + 7] & 255);
            for (int bit = 0; bit < 16; bit++) {
                int shift = 15 - bit;
                pixels[group * 16 + bit] = ((p0 >>> shift) & 1) | (((p1 >>> shift) & 1) << 1)
                    | (((p2 >>> shift) & 1) << 2) | (((p3 >>> shift) & 1) << 3);
            }
        }
        return pixels;
    }
    private static double scalar(ByteBuffer b, String type) throws IOException {
        switch (type) {
            case "char":
            case "int8":
                return b.get();
            case "uchar":
            case "uint8":
                return b.get() & 255;
            case "short":
            case "int16":
                return b.getShort();
            case "ushort":
            case "uint16":
                return b.getShort() & 65535;
            case "int":
            case "int32":
                return b.getInt();
            case "uint":
            case "uint32":
                return Integer.toUnsignedLong(b.getInt());
            case "float":
            case "float32":
                return b.getFloat();
            case "double":
            case "float64":
                return b.getDouble();
            default:
                throw new IOException("Unsupported PLY scalar " + type);
        }
    }
    private static final class Element {
        String name;
        int count;
        List<String[]> properties = new ArrayList<>();
    }
    private static Mesh ply(byte[] raw) throws IOException {
        String start = new String(raw, 0, Math.min(raw.length, 8192), StandardCharsets.ISO_8859_1);
        int end = start.indexOf("end_header\n"), extra = 11;
        if (end < 0) {
            end = start.indexOf("end_header\r\n");
            extra = 12;
        }
        if (end < 0 || !start.contains("format binary_little_endian 1.0"))
            throw new IOException("Invalid PLY header");
        List<Element> elements = new ArrayList<>();
        Element current = null;
        for (String line : start.substring(0, end).split("\n")) {
            String[] p = line.trim().split("\\s+");
            if (p[0].equals("element")) {
                current = new Element();
                current.name = p[1];
                current.count = Integer.parseInt(p[2]);
                elements.add(current);
            } else if (p[0].equals("property"))
                current.properties.add(Arrays.copyOfRange(p, 1, p.length));
        }
        ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        b.position(end + extra);
        Mesh m = new Mesh();
        for (Element e : elements) {
            if (e.name.equals("vertex"))
                m.vertices = new float[e.count][];
            if (e.name.equals("face"))
                m.faces = new int[e.count][];
            for (int i = 0; i < e.count; i++) {
                int id = i;
                float x = 0, y = 0, z = 0;
                int[] indices = null;
                for (String[] p : e.properties) {
                    if (p[0].equals("list")) {
                        int n = (int) scalar(b, p[1]);
                        int[] a = new int[n];
                        for (int j = 0; j < n; j++)
                            a[j] = (int) scalar(b, p[2]);
                        if (p[3].equals("vertex_indices"))
                            indices = a;
                    } else {
                        double value = scalar(b, p[0]);
                        switch (p[1]) {
                            case "x":
                                x = (float) value;
                                break;
                            case "y":
                                y = (float) value;
                                break;
                            case "z":
                                z = (float) value;
                                break;
                            case "sentinel_vertex_id":
                            case "sentinel_face_id":
                                id = (int) value;
                                break;
                        }
                    }
                }
                if (e.name.equals("vertex"))
                    m.vertices[id] = new float[] {x, z, -y};
                if (e.name.equals("face"))
                    m.faces[id] = indices;
            }
        }
        return m;
    }
}
