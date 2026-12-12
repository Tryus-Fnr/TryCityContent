package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Text-Effekte des Packs ({@code tryus:fx/<bewegung>}) auf Namensschildern ({@code -Pnur=fxschild}): Rüstungsständer
 * mit Clan-Tag wie im Spiel (Name, „[“, Tag mit Effekt, „]“), die Kamera schaut aus 4 und 9 Blöcken von vorn, von
 * oben (25/45/65°) und von unten, ab 26.3 auch mit „Verbesserte Transparenz“. Bilder
 * {@code fxschild_p<neigung>_d<abstand>_<aus|oit>.png} in {@code screenshots/}.
 *
 * <p>Anlass 11.12.2026: Leon (26.3, Sodium, ImmediatelyFast) sah seinen Tag über dem Kopf verrauscht, beim Umschauen
 * schlimmer. Ursache: ab 26.2 liegen alle Welt-Vertices eines Bildes in einem Puffer ({@code StagedVertexBuffer}),
 * jeder Zeichenaufruf beginnt bei einem beliebigen Vertex - {@code gl_VertexID % 4} ist dann nicht mehr die Ecke des
 * Buchstabens. Der Shader liest die Ecke seitdem aus der UV. Auf 26.3 übersetzen einige ältere Tests nicht
 * (CupMenueTest u. a.); für diesen Lauf dann per Init-Skript weglassen.</p>
 *
 * <p>Kodierung wie {@code TextFx} im Plugin: Farb-Effekt/Design in den unteren 2 Bit je Kanal der Textfarbe,
 * Umrandung/Tiefe in der Schattenfarbe (R&amp;7 = 5, G&amp;7 = 2, B&amp;7 = Art), die Nummer des Buchstabens in Bit 2 je
 * Kanal der Textfarbe (Schatten: Bit 3).</p>
 */
public class TextFxSchildTest implements FabricClientGameTest {

    private static final String P = "FXSCHILD: ";

    /** {bewegung, farb-effekt-code + design-bits, schatten-art, Textfarbe} */
    private static final Object[][] TAGS = {
            {"still", 0, 0, 0x3BC8FF},
            {"welle", 8, 0, 0x3BC8FF},          // Schein
            {"welle", 1, 1, 0x3BC8FF},          // Regenbogen + Umrandung
            {"flippen", 0, 0, 0x3BC8FF},
            {"still", 8 | 16 | 32, 0, 0x3B7BFF}, // Schein, Funkeln, Glanz
            {"huepfen", 4, 2, 0x3BC8FF},        // Fließen + Tiefe
    };

    @Override
    public void runTest(ClientGameTestContext context) {
        if ("fxdreh".equals(System.getProperty("trycity.test"))) {
            drehung(context);
            return;
        }
        if ("fxfett".equals(System.getProperty("trycity.test"))) {
            fett(context);
            return;
        }
        if ("fxdisplay".equals(System.getProperty("trycity.test"))) {
            displays(context);
            return;
        }
        if (!"fxschild".equals(System.getProperty("trycity.test"))) return;
        context.runOnClient(client -> client.getWindow().setWindowed(1280, 720));
        pack(context, "file/Tryus");

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            option(context, "vignette", false);
            option(context, "chunkSectionFadeInTime", 0.0);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamerule show_death_messages false");
            world.getServer().runCommand("gamemode spectator @p");
            context.waitTicks(10);
            // Ständer übereinander (0,6 Abstand, keine Überlappung), die Kamera schaut aus 4 Blöcken auf die Mitte
            for (int i = 0; i < TAGS.length; i++) {
                world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                        "summon armor_stand 4.5 %.2f 0.5 {CustomName:%s,CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b}",
                        -60.0 + 0.6 * (TAGS.length - 1 - i), nameJson(TAGS[i], true)));
            }
            // Gegenprobe Text-Displays mit Hintergrund: zur Kamera (wie ein Namensschild) und fest um 35°/65° gedreht
            // (ausführlich: -Pnur=fxdisplay)
            String[] billboards = {"center", "fixed", "fixed"};
            float[] drehung = {0f, 35f, 65f};
            for (int i = 0; i < billboards.length; i++) {
                world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                        "summon text_display 4.5 %.2f -1.6 {billboard:\"%s\",Rotation:[%.1ff,0f],background:%d,text:%s}",
                        -58.4 + 0.9 * (billboards.length - 1 - i), billboards[i], 90f + drehung[i], 0x99000000,
                        nameJson(TAGS[1], false)));
            }
            context.waitTicks(20);
            world.getServer().runCommand("tick freeze");
            context.waitTicks(10);

            boolean oitDa = oit(context, false);
            // Mitte der Schilder (Namensschild 0,5 über dem Ständer); Blick nach +X, Neigung p (positiv = nach unten)
            double tx = 4.5, ty = -60.0 + 0.6 * (TAGS.length - 1) / 2.0 + 0.5, tz = 0.5;
            int[] neigungen = {0, 25, 45, 65, -35};
            for (int p : neigungen) {
                for (double dist : new double[]{4.0, 9.0}) {
                    double r = Math.toRadians(p);
                    double ex = tx - dist * Math.cos(r), ey = ty + dist * Math.sin(r);
                    world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f -90 %d",
                            ex, ey - 1.62, tz, p));
                    context.waitTicks(15);
                    String name = "fxschild_p" + (p < 0 ? "m" + (-p) : String.valueOf(p)) + "_d" + (int) dist;
                    IrisOutlineTest.shot(context, name + "_aus");
                    if (oitDa && dist < 5) {
                        oit(context, true);
                        context.waitTicks(20);
                        IrisOutlineTest.shot(context, name + "_oit");
                        oit(context, false);
                        context.waitTicks(10);
                    }
                }
            }
            System.out.println(P + "fertig, OIT " + (oitDa ? "mitgeprüft" : "gibt es in dieser Version nicht"));
        }
    }

    /**
     * Ruht der Effekt, wenn sich nur die Kamera bewegt ({@code -Pnur=fxdreh})? Die Zeit steht ({@code tick freeze}),
     * also darf sich das Muster nur durch die Kamera ändern. An drei Orten (nahe 0/0, knapp im Minus, weit im Plus)
     * je ein Schild mit Regenbogen-Welle wie vom Plugin (jeder Buchstabe mit seiner Nummer, {@code TextFx.nametag}),
     * darüber dasselbe ohne Nummern: Kamera kreist darum wie in F5 ({@code _kreis<gierwinkel>}, das Bild muss
     * gleich bleiben), dreht sich am Platz ({@code _dreh<grad>}) und geht seitlich
     * vorbei ({@code _seit<zehntel>}) - beides wie am Schild eines anderen Spielers, mit Nummern muss das Muster auf den
     * Buchstaben bleiben, ohne läuft es weiter - und geht an einem festen Text-Display
     * vorbei ({@code _fest<zehntel>}). Anlass 12.12.2026: Leons Tag lief beim Umschauen schneller oder langsamer, sobald
     * er im Minus stand - die Lage wurde ab einem Weltpunkt gemessen (Kamera modulo 2048 Blöcke), ein mitdrehendes
     * Schild lief dann um Abstand × Drehwinkel weiter.
     */
    private void drehung(ClientGameTestContext context) {
        context.runOnClient(client -> client.getWindow().setWindowed(1280, 720));
        pack(context, "file/Tryus");
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            option(context, "vignette", false);
            option(context, "chunkSectionFadeInTime", 0.0);
            option(context, "fovEffectScale", 0.0);
            option(context, "cloudStatus", net.minecraft.client.CloudStatus.OFF);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamemode spectator @p");
            Object[] tag = {"welle", 1, 0, 0x3BC8FF};   // Regenbogen-Welle: jede Verschiebung der Phase sichtbar
            double[][] orte = {{10.5, 10.5}, {-20.5, -20.5}, {700.5, 700.5}};
            String[] namen = {"nah", "minus", "weit"};
            for (int o = 0; o < orte.length; o++) {
                double x = orte[o][0], z = orte[o][1];
                world.getServer().runCommand("tick unfreeze");
                tp(world, x - 5, -55.5, z, -90, 0);
                context.waitTicks(60);
                world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                        "summon armor_stand %.2f -56 %.2f {CustomName:%s,CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b}",
                        x, z, nameJson(tag, true)));
                world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                        "summon armor_stand %.2f -55.65 %.2f {CustomName:%s,CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b}",
                        x, z, nameJson(tag, false)));
                world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                        "summon text_display %.2f -54 %.2f {billboard:\"fixed\",Rotation:[90f,0f],background:%d,text:%s}",
                        x, z + 20, 0x99000000, nameJson(tag, false)));
                context.waitTicks(20);
                world.getServer().runCommand("tick freeze");
                context.waitTicks(10);
                String n = "fxdreh_" + namen[o];
                // um das Schild kreisen wie die F5-Kamera um den eigenen Kopf (Abstand 4, leicht von unten: Himmel dahinter)
                double tx = x, ty = -55.45, tz = z;
                for (int yaw : new int[]{0, 40, 80, 120, 160, 0}) {
                    double[] e = vor(tx, ty, tz, yaw, -6, -4);
                    tp(world, e[0], e[1], e[2], yaw, -6);
                    context.waitTicks(5);
                    IrisOutlineTest.shot(context, n + "_kreis" + yaw);
                }
                IrisOutlineTest.shot(context, n + "_kreis0b");
                // am Platz umschauen: das Schild wandert über den Bildschirm (Schild eines anderen Spielers)
                double[] e = vor(tx, ty, tz, 0, -6, -6);
                for (int d : new int[]{0, 10, 20}) {
                    tp(world, e[0], e[1], e[2], d, -6);
                    context.waitTicks(5);
                    IrisOutlineTest.shot(context, n + "_dreh" + d);
                }
                // seitlich vorbeigehen, Blick geradeaus
                for (int dx : new int[]{-20, -10, 0, 10, 20}) {
                    tp(world, e[0] + dx / 10.0, e[1], e[2], 0, -6);
                    context.waitTicks(5);
                    IrisOutlineTest.shot(context, n + "_seit" + (dx < 0 ? "m" + -dx : String.valueOf(dx)));
                }
                // an fester Schrift vorbeigehen (Blick nicht genau senkrecht zur Schrift)
                for (int dz : new int[]{0, 5, 10}) {
                    tp(world, x - 5, -55.5, z + 20 + dz / 10.0, -88, -18);
                    context.waitTicks(5);
                    IrisOutlineTest.shot(context, n + "_fest" + dz);
                }
            }
            System.out.println(P + "Drehung fertig");
        }
    }

    /**
     * Effekt-Schrift in Text-Displays mit Hintergrund ({@code -Pnur=fxdisplay}): je Bild {@code _center} (zur
     * Kamera) oder {@code _fest<grad>} (fest um 0/35/65/-65/75° gedreht); Zeilen = Umrandung, Schein, Schein mit {@code text_opacity} 254. Fest gedreht verdeckte der Hintergrund
     * früher Teile der Buchstaben (Tiefe, {@code TX_DEPTH_WORLD}). Schein: ab 26.3 zeichnet der Client deckenden Text vor
     * dem Hintergrund, unter durchscheinenden Pixeln fehlt der dann - mit 254 statt 255 kommt der Text danach.
     */
    private void displays(ClientGameTestContext context) {
        context.runOnClient(client -> client.getWindow().setWindowed(1280, 720));
        pack(context, "file/Tryus");
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            option(context, "vignette", false);
            option(context, "chunkSectionFadeInTime", 0.0);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamemode spectator @p");
            context.waitTicks(10);
            Object[][] zeilen = {{"welle", 1, 1, 0x3BC8FF}, {"welle", 8, 0, 0x3BC8FF}, {"welle", 8, 0, 0x3BC8FF}};
            int[] drehung = {999, 0, 35, 65, -65, 75};   // 999 = „center“
            for (int s = 0; s < drehung.length; s++) {
                boolean center = drehung[s] == 999;
                double dz = 0.5 + 12 * s;
                for (int z = 0; z < zeilen.length; z++) {
                    world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                            "summon text_display 4.5 %.2f %.2f {billboard:\"%s\",Rotation:[%.1ff,0f],background:%d,text_opacity:%db,text:%s}",
                            -55.0 + 0.5 * (zeilen.length - 1 - z), dz, center ? "center" : "fixed",
                            center ? 90f : 90f + drehung[s], 0x99000000, z == 2 ? -2 : -1, nameJson(zeilen[z], false)));
                }
            }
            tp(world, 4.5 - 2.4, -54.35, 0.5, -90, 0);
            context.waitTicks(120);   // Chat-Zeilen ausblenden lassen
            world.getServer().runCommand("tick freeze");
            context.waitTicks(10);
            for (int s = 0; s < drehung.length; s++) {
                tp(world, 4.5 - 2.4, -54.35, 0.5 + 12 * s, -90, 0);
                context.waitTicks(10);
                IrisOutlineTest.shot(context, "fxdisplay_" + (drehung[s] == 999 ? "center" : "fest" + drehung[s]));
            }
            System.out.println(P + "Displays fertig");
        }
    }

    /** Augenpunkt in {@code abstand} Blöcken entlang der Blickrichtung (yaw/pitch wie Minecraft) ab dem Ziel. */
    private static double[] vor(double x, double y, double z, double yaw, double pitch, double abstand) {
        double cy = Math.toRadians(yaw), cp = Math.toRadians(pitch);
        return new double[]{x - Math.sin(cy) * Math.cos(cp) * abstand, y - Math.sin(cp) * abstand,
                z + Math.cos(cy) * Math.cos(cp) * abstand};
    }

    /** Fett wie Vanilla: zwei Bilder, 1 px versetzt ({@code bold}) - so war es bis 12.12.2026. */
    private static final int DOPPELT = 1;
    /** Fertig fette Schrift {@code tryus:fx/<bewegung>_fett} (ein Bild), wie das Plugin sie setzt. */
    private static final int SCHRIFT = 2;

    /** {Schrift oder null = Vanilla, Code, fett: 0/DOPPELT/SCHRIFT} - „Skibidi“ mit Verlauf wie in Leons Clan. */
    private static final Object[][] FETT = {
            {"still", 0, 0},
            {null, 0, DOPPELT},
            {"still", 0, SCHRIFT},
            {"welle", 0, DOPPELT},
            {"welle", 0, SCHRIFT},
            {"zittern", 8, DOPPELT},
            {"zittern", 8, SCHRIFT},
            {"kreisen", 1, DOPPELT},
            {"kreisen", 1, SCHRIFT},
    };

    /**
     * Fette Effekt-Schrift ({@code -Pnur=fxfett}): Namensschild aus 3/6 Blöcken, Chat bei GUI-Größe 2/3/4 und ein
     * Dialog. Je Zeile „Skibidi“ mit Verlauf (siehe {@link #FETT}): je Bewegung erst doppelt gezeichnet, darunter die
     * fette Schrift. Anlass 12.12.2026: Leon sah bei fettem Tag Lücken zwischen den Buchstaben (Schild) und zusammengeschobene
     * Buchstaben in den Vorschauen der Menüs.
     */
    private void fett(ClientGameTestContext context) {
        context.runOnClient(client -> client.getWindow().setWindowed(1280, 720));
        pack(context, "file/Tryus");
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            option(context, "vignette", false);
            option(context, "chunkSectionFadeInTime", 0.0);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamemode spectator @p");
            context.waitTicks(10);
            // Wolken (area_effect_cloud, Radius 0) statt Rüstungsständern: dasselbe Namensschild, aber der Zuschauer
            // sieht keinen durchscheinenden Körper dahinter
            for (int i = 0; i < FETT.length; i++) {
                world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                        "summon area_effect_cloud 4.5 %.2f 0.5 {CustomName:%s,CustomNameVisible:1b,Radius:0f,Duration:2000000,WaitTime:0}",
                        -59.5 + 0.3 * (FETT.length - 1 - i), skibidi(FETT[i], "")));
            }
            context.waitTicks(20);
            world.getServer().runCommand("tick freeze");
            context.waitTicks(10);
            double ty = -59.5 + 0.3 * (FETT.length - 1) / 2.0 + 1.0;
            for (double dist : new double[]{2.6, 6.0}) {
                tp(world, 4.5 - dist, ty, 0.5, -90, 0);
                context.waitTicks(15);
                IrisOutlineTest.shot(context, "fxfett_schild_d" + (int) dist);
            }
            // Chat: Schilder aus dem Bild
            tp(world, 4.5, ty, 30.5, 0, 0);
            context.waitTicks(10);
            for (int scale : new int[]{2, 3, 4}) {
                option(context, "guiScale", scale);
                for (Object[] f : FETT) {
                    world.getServer().runCommand("tellraw @p " + skibidi(f, ""));
                }
                context.waitTicks(5);
                IrisOutlineTest.shot(context, "fxfett_chat_g" + scale);
            }
            option(context, "guiScale", 3);
            StringBuilder body = new StringBuilder();
            for (Object[] f : FETT) {
                if (body.length() > 0) body.append(',');
                body.append("{type:\"minecraft:plain_message\",width:300,contents:").append(skibidi(f, "_u3")).append('}');
            }
            world.getServer().runCommand("dialog show @p {type:\"minecraft:notice\",title:\"Fett\",body:[" + body + "]}");
            context.waitTicks(10);
            IrisOutlineTest.shot(context, "fxfett_dialog_g3");
            System.out.println(P + "fett fertig");
        }
    }

    /** „Skibidi“ mit Verlauf #2EC4C4 → #3346E0, je Buchstabe ein Teil (wie translateHexColorCodes). */
    private static String skibidi(Object[] f, String suffix) {
        String font = (String) f[0];
        int code = (Integer) f[1];
        int fett = (Integer) f[2];
        String w = "Skibidi";
        StringBuilder sb = new StringBuilder("[\"\"");
        for (int i = 0; i < w.length(); i++) {
            float a = i / (float) (w.length() - 1);
            int r = Math.round(0x2E + (0x33 - 0x2E) * a), g = Math.round(0xC4 + (0x46 - 0xC4) * a),
                    b = Math.round(0xC4 + (0xE0 - 0xC4) * a);
            int rgb = r << 16 | g << 8 | b;
            sb.append(",{text:\"").append(w.charAt(i)).append('"');
            if (font != null) {
                rgb = encodeMain(rgb, code, i + 1);
                sb.append(",font:\"tryus:fx/").append(font).append(fett == SCHRIFT ? "_fett" : "")
                        .append(suffix).append('"');
            }
            sb.append(",color:\"#").append(String.format("%06X", rgb)).append('"');
            if (fett == DOPPELT) sb.append(",bold:true");
            sb.append('}');
        }
        return sb.append(']').toString();
    }

    /** Kamera (Augen) nach x/y/z mit Blick yaw/pitch. */
    private static void tp(TestSingleplayerContext world, double x, double y, double z, double yaw, double pitch) {
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @p %.4f %.4f %.4f %.2f %.2f",
                x, y - 1.62, z, yaw, pitch));
    }

    /** CustomName als SNBT: „Leon_lp9 [TAG]“, der Tag in der Effekt-Schrift. */
    private static String nameJson(Object[] t, boolean nummern) {
        String move = (String) t[0];
        int code = (Integer) t[1];
        int mode = (Integer) t[2];
        StringBuilder tag = new StringBuilder();
        String text = "SLAMALI";
        for (int i = 0; i < (nummern ? text.length() : 1); i++) {
            int nr = nummern ? i + 1 : 0;
            tag.append(",{text:\"").append(nummern ? text.substring(i, i + 1) : text).append("\",font:\"tryus:fx/")
                    .append(move).append("\",color:\"#")
                    .append(String.format("%06X", encodeMain((Integer) t[3], code, nr))).append('"');
            if (mode != 0) {
                int rand = mode == 1 ? 0x1E2A5A : scale(encodeMain((Integer) t[3], code, 0), 0.45f);
                tag.append(",shadow_color:")
                        .append(0xFF000000 | encodeShadow(rand, mode | ((code & 7) == 7 ? 4 : 0), nr));
            }
            tag.append('}');
        }
        return "[{text:\"Leon_lp9 \",color:\"aqua\"},{text:\"[\",color:\"gray\"}" + tag + ",{text:\"]\",color:\"gray\"}]";
    }

    static int encodeMain(int rgb, int code, int nr) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        int max = Math.max(r, Math.max(g, b));
        if (max < 68) {
            float f = max == 0 ? 0 : 68f / max;
            r = max == 0 ? 68 : Math.min(255, Math.round(r * f));
            g = max == 0 ? 68 : Math.min(255, Math.round(g * f));
            b = max == 0 ? 68 : Math.min(255, Math.round(b * f));
        }
        r = (code & 15) == 9 ? (r & ~15) | (nr & 1) << 3 | 1 : (r & ~7) | (nr & 1) << 2 | (code & 3);
        g = (g & ~7) | ((nr >> 1) & 1) << 2 | ((code >> 2) & 3);
        b = (b & ~7) | ((nr >> 2) & 1) << 2 | ((code >> 4) & 3);
        return r << 16 | g << 8 | b;
    }

    static int encodeShadow(int rgb, int mode, int nr) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        return ((r & ~15) | (nr & 1) << 3 | 5) << 16 | ((g & ~15) | ((nr >> 1) & 1) << 3 | 2) << 8
                | ((b & ~15) | ((nr >> 2) & 1) << 3 | mode);
    }

    static int scale(int rgb, float f) {
        return (int) (((rgb >> 16) & 255) * f) << 16 | (int) (((rgb >> 8) & 255) * f) << 8 | (int) ((rgb & 255) * f);
    }

    private static void pack(ClientGameTestContext context, String id) {
        context.runOnClient(client -> {
            PackRepository packs = client.getResourcePackRepository();
            packs.reload();
            if (!packs.getAvailableIds().contains(id)) {
                throw new IllegalStateException(P + "Pack " + id + " fehlt im Testordner (resourcepacks/)");
            }
            List<String> selected = new ArrayList<>(packs.getSelectedIds());
            selected.remove(id);
            selected.add(id);
            packs.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone());
        //? if <26.2 {
        context.waitFor(client -> client.getOverlay() == null);
        //?} else
        /*context.waitFor(client -> client.gui.overlay() == null);*/
        context.waitTicks(20);
        System.out.println(P + "Pack " + id + " geladen");
    }

    private static boolean oit(ClientGameTestContext context, boolean an) {
        return option(context, "improvedTransparency", an);
    }

    private static boolean option(ClientGameTestContext context, String name, Object wert) {
        return context.computeOnClient(client -> {
            try {
                Object option = client.options.getClass().getMethod(name).invoke(client.options);
                option.getClass().getMethod("set", Object.class).invoke(option, wert);
                return true;
            } catch (NoSuchMethodException e) {
                return false;
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
