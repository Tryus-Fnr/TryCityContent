package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Shader-Effekte der Frostnacht im echten Client ({@code -Pnur=fx}, Leon 02.12.2026: Heilstrahl des Rauschgoldengels
 * als Shader statt Partikeln, Kampfrausch-Schein bündig am Umriss der Gegner, die der Trommelzeppelin anfeuert –
 * Glow-Farbe 0xFF6A14 an den Teilen, Pack: include/tryus/frostnacht_glow.glsl). Verbindet sich mit
 * dem Frostnacht-Testserver ({@code TryusFrostnacht/tools/probelauf/fps_lauf.py} mit {@code FPS_NUR=fx}), spawnt
 * verwundete Wichtel + Engel und danach Wichtel + Zeppelin bei sich, schaut auf Strahl und Schein und macht Bilder.
 * Gibt die Strahl-Displays aus (Schrift ui:frostnacht_fx: Farbe, Deckkraft, das Alter, das der Shader daraus liest)
 * und die angefeuerten Teile (leuchtend mit der Kennfarbe).
 */
public class FrostFxTest implements FabricClientGameTest {

    private static final String P = "FPS-TEST: ";
    private static final char STRAHL = '';

    /** Ein Effekt-Display im Client. */
    record Fx(char art, Vec3 ort, int farbe, int deckkraft, int alter, String stil) {
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"fx".equals(System.getProperty("trycity.test"))) return;
        String adresse = System.getProperty("trycity.server", "127.0.0.1:25598");
        waehlen(context, null);
        context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
        context.waitTicks(20);
        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("Frostnacht", adresse, ServerData.Type.OTHER), false, null));
        context.waitFor(client -> client.level != null && client.player != null && client.screen == null, 20 * 120);
        String ich = context.computeOnClient(client -> client.player.getName().getString());
        System.out.println(P + "verbunden als " + ich);
        context.waitTicks(20 * 12);
        context.runOnClient(client -> IrisOutlineTest.hideGui(client, true));
        // Runde los (fps_lauf.py hält den Warteraum und macht uns zum Operator), Licht an, unverwundbar
        befehl(context, "fn gott " + ich);
        befehl(context, "fn halten");
        befehl(context, "fn start");
        context.waitTicks(20 * 6);
        // ── 0. Dunkelheit vor dem Strom (Leon 02.12.2026: „da soll nix funkeln … keine punkte … einfach nur dunkel“):
        // Bilder neu und mit den Shadern aus dem letzten Commit des Packs (fps_alt, legt fps_lauf.py an)
        boolean alt = java.nio.file.Files.isDirectory(java.nio.file.Path.of("resourcepacks", "fps_alt"));
        // Die Pünktchen saßen nur im dichten Nebel (ab ~12 Blöcken): darum quer durch die Montagehalle (Fabrik 2:
        // x 13..37, z -28..-4) schauen, aus der Ecke bei der Anlieferung
        befehl(context, "tp @s 14.5 100 -4.5");
        context.waitTicks(40);
        dunkelBilder(context, "neu", -110f, -135f, -160f);
        if (alt) {
            waehlen(context, "file/fps_alt");
            dunkelBilder(context, "vorher", -110f, -135f, -160f);
            waehlen(context, null);
        }
        befehl(context, "fn strom");
        befehl(context, "effect give @s minecraft:night_vision infinite 0 true");
        context.waitTicks(20 * 2);

        // ── 1. Heilstrahl: verwundete Wichtel, ein Engel dazu
        befehl(context, "fn spawn wichtel 3 hier");
        context.waitTicks(40);
        befehl(context, "fn bossschaden 60 wichtel");
        befehl(context, "fn spawn rauschgoldengel 1 hier");
        int bilder = 0;
        int pulse = 0;
        // Gegenprobe über ein Überlagerungs-Pack (resourcepacks/fx_dbg, legt fps_lauf.py an): Strahl magenta, Alter fest
        boolean dbg = java.nio.file.Files.isDirectory(java.nio.file.Path.of("resourcepacks", "fx_dbg"));
        for (int t = 0; t < 20 * 60 && bilder < (dbg ? 4 : 3); t++) {
            if (dbg && bilder == 2) {
                waehlen(context, "file/fx_dbg");
                System.out.println(P + "Überlagerung fx_dbg an (Strahl magenta, Alter fest 5)");
                bilder = 3;
            }
            List<Fx> fx = context.computeOnClient(FrostFxTest::effekte);
            Fx neu = null;
            int n = 0;
            for (Fx f : fx) {
                if (f.art() != STRAHL) continue;
                n++;
                if (f.alter() <= 1 && neu == null) neu = f;
            }
            if (neu == null) {
                context.waitTicks(1);
                continue;
            }
            pulse++;
            Vec3 ziel = neu.ort().add(((neu.farbe() >> 16 & 255) - 128) / 16.0, ((neu.farbe() >> 8 & 255) - 128) / 16.0,
                    ((neu.farbe() & 255) - 128) / 16.0);
            long zeit = context.computeOnClient(client -> client.level.getGameTime());
            long shaderAlter = Math.floorMod(zeit - (neu.deckkraft() - 26), 200);
            System.out.println(P + String.format(Locale.ROOT, "Strahl-Puls %d: %d Strahlen, Stern %s -> Ziel %s (%.1f m), "
                            + "Farbe #%06X, Deckkraft %d, Alter laut Shader %d Ticks, Stil %s", pulse, n, kurz(neu.ort()), kurz(ziel),
                    neu.ort().distanceTo(ziel), neu.farbe(), neu.deckkraft(), shaderAlter, neu.stil()));
            Vec3 mitte = neu.ort().add(ziel).scale(0.5);
            context.runOnClient(client -> schaue(client, mitte));
            context.waitTicks(2);
            bild(context, "fx_strahl_" + bilder + "_a");
            // Gegenprobe: Deckkraft im Client so setzen, dass der Shader „Alter 5“ liest (Zeit ausgeschlossen)
            for (int i = 0; i < 3; i++) {
                context.runOnClient(client -> festhalten(client, 5));
                context.waitTicks(1);
            }
            bild(context, "fx_strahl_" + bilder + "_fest");
            if (bilder == 0) {
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                context.waitTicks(1);
                bild(context, "fx_strahl_" + bilder + "_hinten");
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            } else {
                bild(context, "fx_strahl_" + bilder + "_b");
            }
            bilder++;
            // nach 1 s müssen alle Strahlen wieder weg sein (der Server nimmt sie nach 16 Ticks)
            context.waitTicks(20);
            long rest = context.computeOnClient(client -> effekte(client).stream().filter(f -> f.art() == STRAHL && f.alter() > 18).count());
            System.out.println(P + "nach 1 s noch " + rest + " alte Strahlen");
            befehl(context, "fn bossschaden 60 wichtel");
            t += 30;
        }
        System.out.println(P + "Strahl-Pulse gesehen: " + pulse);

        // ── 2. Kampfrausch: Wichtel beim Zeppelin – ihre Teile leuchten mit der Kennfarbe, der Shader macht den Schein.
        // Weitere Wichtel woanders, damit die hier nicht die letzten der Runde sind (dann käme der rote Umriss dazu)
        befehl(context, "fn spawn wichtel 8");
        befehl(context, "fn spawn wichtel 2 hier");
        befehl(context, "fn spawn trommelzeppelin 1 hier");
        List<Vec3> rausch = List.of();
        for (int t = 0; t < 20 * 15 && rausch.isEmpty(); t++) {
            context.waitTicks(1);
            rausch = context.computeOnClient(FrostFxTest::angefeuert);
        }
        System.out.println(P + "Angefeuerte Figuren: " + rausch.size());
        for (int i = 0; i < 3; i++) {
            List<Vec3> jetzt = context.computeOnClient(FrostFxTest::angefeuert);
            if (jetzt.isEmpty()) break;
            Vec3 ziel = jetzt.get(i % jetzt.size());
            System.out.println(P + String.format(Locale.ROOT, "Angefeuert %s, %.1f m entfernt", kurz(ziel),
                    context.computeOnClient(client -> ziel.distanceTo(client.player.position()))));
            context.runOnClient(client -> schaue(client, ziel));
            context.waitTicks(3);
            bild(context, "fx_rausch_" + i);
            if (i == 0) {
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                context.waitTicks(1);
                bild(context, "fx_rausch_" + i + "_hinten");
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            }
            context.waitTicks(20);
        }

        // ── 3. GPU-Zeit des Kampfrauschs (Leon 02.12.2026: „die feuer animation frisst sehr die FPS“): je Bild getrennt,
        // ob gerade einer angefeuert ist (dann läuft die Kette) oder keiner; neu gegen die Shader aus dem letzten Commit.
        // Zweimal im Wechsel, damit Ausreißer nicht eine Variante allein treffen.
        Map<String, List<double[]>> mess = new java.util.LinkedHashMap<>();
        for (int runde = 0; runde < 2; runde++) {
            rauschMessen(context, "neu", mess);
            if (alt) {
                waehlen(context, "file/fps_alt");
                rauschMessen(context, "vorher", mess);
                waehlen(context, null);
            }
        }
        System.out.println(P + "──────── Kampfrausch (Median je Bild; CPU = Bildzeit ohne Present, GPU = Auslastung x Bildabstand) ────────");
        for (Map.Entry<String, List<double[]>> e : mess.entrySet()) {
            List<double[]> l = e.getValue();
            System.out.printf(Locale.ROOT, "%s%-20s %4d Bilder  CPU %6.2f ms  GPU %6.2f ms%n", P, e.getKey(), l.size(),
                    median(l, 0), median(l, 1));
        }

        context.runOnClient(client -> client.disconnectFromWorld(Component.literal("FX-Test fertig")));
        context.waitFor(client -> client.level == null, 20 * 30);
        context.runOnClient(client -> client.setScreen(new TitleScreen()));
        context.waitTicks(5);
    }

    /** Je Blickrichtung ein Bild, leicht nach unten, wie im Dunkel vor dem Strom. */
    private static void dunkelBilder(ClientGameTestContext context, String was, float... richtungen) {
        for (float yaw : richtungen) {
            context.runOnClient(client -> {
                client.player.setYRot(yaw);
                client.player.setXRot(15f);
                client.player.yRotO = yaw;
                client.player.xRotO = 15f;
            });
            context.waitTicks(4);
            bild(context, "fx_dunkel_" + was + "_" + (int) yaw);
        }
    }

    /**
     * Bildzeit und GPU-Zeit Bild für Bild, Blick auf den nächsten Angefeuerten, bis 80 Bilder mit Angefeuerten da sind
     * (höchstens 45 s). Die Angefeuerten wechseln: 6 s Wirkung, danach Pause.
     */
    private static void rauschMessen(ClientGameTestContext context, String was, Map<String, List<double[]>> mess) {
        context.runOnClient(client -> client.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.ALWAYS_ON));
        context.waitTicks(20);
        List<double[]> an = mess.computeIfAbsent(was + ", angefeuert", k -> new ArrayList<>());
        List<double[]> aus = mess.computeIfAbsent(was + ", keiner", k -> new ArrayList<>());
        int schon = an.size();
        Vec3 blick = null;
        for (int t = 0; t < 20 * 45 && an.size() - schon < 80; t++) {
            List<Vec3> jetzt = context.computeOnClient(FrostFxTest::angefeuert);
            if (!jetzt.isEmpty()) {
                Vec3 ich = context.computeOnClient(client -> client.player.position());
                blick = jetzt.stream().min(java.util.Comparator.comparingDouble(v -> v.distanceToSqr(ich))).orElseThrow();
            }
            if (blick != null) {
                Vec3 z = blick;
                context.runOnClient(client -> schaue(client, z));
            }
            long t0 = System.nanoTime();
            context.waitTicks(1);
            double wand = (System.nanoTime() - t0) / 1e6;
            double cpu = context.computeOnClient(Minecraft::getFrameTimeNs) / 1e6;
            double gpu = context.computeOnClient(Minecraft::getGpuUtilization) / 100.0 * wand;
            (jetzt.isEmpty() ? aus : an).add(new double[]{cpu, gpu});
        }
        System.out.println(P + was + ": " + (an.size() - schon) + " Bilder mit Angefeuerten gemessen");
    }

    private static double median(List<double[]> l, int i) {
        if (l.isEmpty()) return Double.NaN;
        double[] w = l.stream().mapToDouble(a -> a[i]).sorted().toArray();
        return w[w.length / 2];
    }

    private static void befehl(ClientGameTestContext context, String c) {
        context.runOnClient(client -> client.player.connection.sendCommand(c));
        context.waitTicks(4);
    }

    private static String kurz(Vec3 v) {
        return String.format(Locale.ROOT, "(%.1f %.1f %.1f)", v.x, v.y, v.z);
    }

    private static void schaue(Minecraft client, Vec3 ziel) {
        Vec3 d = ziel.subtract(client.player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        client.player.setYRot(yaw);
        client.player.setXRot(pitch);
        client.player.setYHeadRot(yaw);
        client.player.yRotO = yaw;
        client.player.xRotO = pitch;
    }

    /** Alle Strahlen im Client auf ein festes Alter (Deckkraft = 26 + (Spielzeit − Alter) mod 200). */
    @SuppressWarnings("unchecked")
    private static void festhalten(Minecraft client, int alter) {
        try {
            var of = Display.TextDisplay.class.getDeclaredField("DATA_TEXT_OPACITY_ID");
            of.setAccessible(true);
            var deck = (EntityDataAccessor<Byte>) of.get(null);
            byte d = (byte) (26 + Math.floorMod(client.level.getGameTime() - alter, 200));
            int n = 0;
            for (Entity e : client.level.entitiesForRendering()) {
                if (e instanceof Display.TextDisplay t && t.getEntityData().get(deck) != -1) {
                    for (Fx f : effekte(client)) {
                        if (f.art() == STRAHL && f.ort().equals(e.position())) {
                            t.getEntityData().set(deck, d);
                            n++;
                            break;
                        }
                    }
                }
            }
            System.out.println(P + "festgehalten: " + n + " Strahlen auf Deckkraft " + (d & 255));
        } catch (ReflectiveOperationException ex) {
            throw new RuntimeException(ex);
        }
    }

    /** Alle Strahl-Displays (eine Glyphe U+E000, Schrift ui:frostnacht_fx) im Client. */
    @SuppressWarnings("unchecked")
    private static List<Fx> effekte(Minecraft client) {
        List<Fx> l = new ArrayList<>();
        try {
            var tf = Display.TextDisplay.class.getDeclaredField("DATA_TEXT_ID");
            var of = Display.TextDisplay.class.getDeclaredField("DATA_TEXT_OPACITY_ID");
            tf.setAccessible(true);
            of.setAccessible(true);
            var text = (EntityDataAccessor<Component>) tf.get(null);
            var deck = (EntityDataAccessor<Byte>) of.get(null);
            for (Entity e : client.level.entitiesForRendering()) {
                if (!(e instanceof Display.TextDisplay d)) continue;
                Component c = d.getEntityData().get(text);
                String s = c.getString();
                if (s.length() != 1 || s.charAt(0) != STRAHL) continue;
                Component k = c.getStyle().getColor() == null && !c.getSiblings().isEmpty() ? c.getSiblings().getFirst() : c;
                String stil = String.valueOf(k.getStyle());
                if (!stil.contains("frostnacht_fx")) continue;
                int farbe = k.getStyle().getColor() == null ? -1 : k.getStyle().getColor().getValue();
                l.add(new Fx(s.charAt(0), e.position(), farbe, d.getEntityData().get(deck) & 255, e.tickCount, stil));
            }
        } catch (ReflectiveOperationException ex) {
            throw new RuntimeException(ex);
        }
        return l;
    }

    /** Mitten der angefeuerten Figuren: leuchtende Teile mit der Kennfarbe, nach Nähe zu Figuren gruppiert. */
    private static List<Vec3> angefeuert(Minecraft client) {
        List<Vec3> teile = new ArrayList<>();
        for (Entity e : client.level.entitiesForRendering()) {
            if (e instanceof Display.ItemDisplay && e.isCurrentlyGlowing()) {
                int f = e.getTeamColor() & 0xFFFFFF;
                if (f == 0xFF6A14 || f == 0xFF6A15) teile.add(e.position());
            }
        }
        List<Vec3> mitten = new ArrayList<>();
        List<Integer> anzahl = new ArrayList<>();
        for (Vec3 p : teile) {
            int k = -1;
            for (int j = 0; j < mitten.size(); j++) if (mitten.get(j).distanceTo(p) < 1.2) k = j;
            if (k < 0) {
                mitten.add(p);
                anzahl.add(1);
            } else {
                int n = anzahl.get(k);
                mitten.set(k, mitten.get(k).scale(n).add(p).scale(1.0 / (n + 1)));
                anzahl.set(k, n + 1);
            }
        }
        // etwa auf Brusthöhe schauen
        mitten.replaceAll(m -> m.add(0, 0.5, 0));
        return mitten;
    }

    private static void bild(ClientGameTestContext context, String n) {
        context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
        context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
        context.waitTicks(3);
        System.out.println(P + "Bild screenshots/" + n + ".png");
    }

    /** Nur Tryus (ohne die Überlagerungen anderer Tests) plus ggf. eine Überlagerung darüber, neu laden. */
    private static void waehlen(ClientGameTestContext context, String extra) {
        context.runOnClient(client -> {
            PackRepository repo = client.getResourcePackRepository();
            repo.reload();
            List<String> selected = new ArrayList<>();
            for (String id : repo.getSelectedIds()) if (!id.startsWith("file/")) selected.add(id);
            selected.add("file/Tryus");
            if (extra != null) selected.add(extra);
            repo.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone(), 20 * 120);
        context.waitTicks(40);
    }
}
