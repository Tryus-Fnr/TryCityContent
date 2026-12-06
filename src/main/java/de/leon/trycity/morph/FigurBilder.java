package de.leon.trycity.morph;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Quaternionf;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Eine Frostnacht-Figur mit fertig gerechneten Bildern (20 je Sekunde) für {@link FigurLook} –
 * dasselbe Lesen wie im Server-Plugin (TryusCloudGlobalServer {@code figur/Rig#figur} und
 * {@code FigurMathe}), nur was die Mod braucht. Die Dateien unter
 * {@code /assets/trycity/morph/figuren/<id>.json} schreibt {@code tools/morph_figuren_holen.py}
 * im Server-Plugin, gleich mit denen des Servers.
 *
 * <p>Je Bild und Teil zehn Werte im Figur-Raum (Blöcke ab den Füßen, vorn +Z): Lage x y z,
 * Drehung x y z w, Größe x y z – fertig für die Transformation eines ItemDisplays.</p>
 */
final class FigurBilder {

    static final int W = 10;
    /** Die halbe Drehung um Y – die Datei schaut nach −Z, der Figur-Raum nach +Z. */
    private static final Quaternionf HALB = new Quaternionf(0, 1, 0, 0);

    record Anim(String name, boolean loop, float laenge, float[][][] bilder) {
    }

    /** {@code item_model} je Teil, z. B. {@code minecraft:frostnacht/wichtel_kopf}. */
    final String[] modelle;
    final float[][] ruhe;
    final Map<String, Anim> anims;
    /** Größe der Figur in Blöcken (wie die Hitbox in Frostnacht). */
    final float hoehe;

    private FigurBilder(String[] modelle, float[][] ruhe, Map<String, Anim> anims, float hoehe) {
        this.modelle = modelle;
        this.ruhe = ruhe;
        this.anims = anims;
        this.hoehe = hoehe;
    }

    static FigurBilder load(String resource) throws IOException {
        try (InputStream in = FigurBilder.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("Figur fehlt: " + resource);
            return parse(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        }
    }

    static FigurBilder parse(JsonObject o) {
        float scale = o.get("scale").getAsFloat();
        JsonArray parts = o.getAsJsonArray("parts");
        String[] modelle = new String[parts.size()];
        for (int i = 0; i < modelle.length; i++) {
            JsonObject p = parts.get(i).getAsJsonObject();
            if (!p.has("model")) throw new IllegalArgumentException("Teil ohne model: " + p);
            modelle[i] = p.get("model").getAsString();
        }
        float[][] ruhe = bild(o.getAsJsonArray("rest"), scale);
        Map<String, Anim> anims = new HashMap<>();
        JsonObject as = o.getAsJsonObject("animations");
        for (String key : as.keySet()) {
            JsonObject a = as.getAsJsonObject(key);
            JsonArray fr = a.getAsJsonArray("frames");
            float[][][] bilder = new float[fr.size()][][];
            for (int f = 0; f < bilder.length; f++) bilder[f] = bild(fr.get(f).getAsJsonArray(), scale);
            anims.put(key, new Anim(key, a.get("loop").getAsBoolean(), a.get("length").getAsFloat(), bilder));
        }
        return new FigurBilder(modelle, ruhe, anims, o.get("hoehe").getAsFloat());
    }

    /** Ein Bild aus der Datei (Pixel, vorn −Z) in den Figur-Raum. */
    private static float[][] bild(JsonArray zeile, float scale) {
        float k = scale / 16f;
        float[][] out = new float[zeile.size()][W];
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < out.length; i++) {
            JsonArray a = zeile.get(i).getAsJsonArray();
            float[] o = out[i];
            // rotY(π)·v = (−x, y, −z); Drehung HALB·q·HALB
            o[0] = -a.get(0).getAsFloat() * k;
            o[1] = a.get(1).getAsFloat() * k;
            o[2] = -a.get(2).getAsFloat() * k;
            q.set(HALB).mul(new Quaternionf(a.get(3).getAsFloat(), a.get(4).getAsFloat(), a.get(5).getAsFloat(),
                    a.get(6).getAsFloat())).mul(HALB);
            o[3] = q.x;
            o[4] = q.y;
            o[5] = q.z;
            o[6] = q.w;
            for (int s = 0; s < 3; s++) o[7 + s] = (a.size() > 7 + s ? a.get(7 + s).getAsFloat() : 1f) * scale;
        }
        return out;
    }

    Anim anim(String name) {
        return name == null ? null : anims.get(name);
    }

    /** Neue Pose-Ablage in Ruhe. */
    float[][] leer() {
        float[][] p = new float[ruhe.length][W];
        for (int i = 0; i < ruhe.length; i++) System.arraycopy(ruhe[i], 0, p[i], 0, W);
        return p;
    }

    /** Pose bei Bild {@code bild} (Kommazahl): zwischen zwei Bildern gemischt, Schleifen laufen rund. */
    static void pose(Anim a, double bild, float[][] out) {
        float[][][] b = a.bilder();
        int n = b.length;
        int i0, i1;
        float t;
        if (a.loop()) {
            double x = ((bild % n) + n) % n;
            i0 = (int) Math.floor(x);
            i1 = (i0 + 1) % n;
            t = (float) (x - i0);
        } else {
            double x = Math.max(0, Math.min(n - 1, bild));
            i0 = (int) Math.floor(x);
            i1 = Math.min(n - 1, i0 + 1);
            t = (float) (x - i0);
        }
        mischen(b[i0], b[i1], t, out);
    }

    /** out = von + (nach − von)·t; Drehungen auf dem kurzen Weg, danach normiert. {@code out} darf {@code von} sein. */
    static void mischen(float[][] von, float[][] nach, float t, float[][] out) {
        for (int p = 0; p < out.length; p++) {
            float[] a = von[p], b = nach[p], o = out[p];
            for (int k = 0; k < 3; k++) o[k] = a[k] + (b[k] - a[k]) * t;
            float dot = a[3] * b[3] + a[4] * b[4] + a[5] * b[5] + a[6] * b[6];
            float s = dot < 0 ? -1 : 1;
            float x = a[3] + (s * b[3] - a[3]) * t, y = a[4] + (s * b[4] - a[4]) * t;
            float z = a[5] + (s * b[5] - a[5]) * t, w = a[6] + (s * b[6] - a[6]) * t;
            float len = (float) Math.sqrt(x * x + y * y + z * z + w * w);
            if (len < 1e-6f) {
                x = 0;
                y = 0;
                z = 0;
                w = 1;
                len = 1;
            }
            o[3] = x / len;
            o[4] = y / len;
            o[5] = z / len;
            o[6] = w / len;
            for (int k = 7; k < W; k++) o[k] = a[k] + (b[k] - a[k]) * t;
        }
    }
}
