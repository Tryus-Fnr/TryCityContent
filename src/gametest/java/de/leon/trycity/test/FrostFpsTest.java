package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * FPS-Messung der Frostnacht im echten Client ({@code -Pnur=fps}, Leon 02.12.2026: „die meinen, bei denen laggt der
 * Modus, allein wenn sie nur im Startraum stehen“). Verbindet sich mit dem laufenden Frostnacht-Testserver
 * ({@code -Dtrycity.server}, Standard 127.0.0.1:25598 – gestartet von {@code TryusFrostnacht/tools/probelauf/fps_lauf.py}),
 * stellt das Fenster auf 1920 x 1080 und misst je Variante in vier Blickrichtungen Bildzeit (Wanduhr je Bild) und
 * GPU-Zeit (GPU-Auslastung x Bildzeit, wie {@link CameraLoadTest}). Varianten über kleine Überlagerungs-Packs über dem
 * Tryus-Pack: ohne Winter-Durchgang, ohne Frostnacht-Durchgang, ohne die ganze Kette; dazu ohne Display-Wesen
 * (Maschinen-Modelle, Schilder – im Client entfernt, die Daten-Marker bleiben).
 */
public class FrostFpsTest implements FabricClientGameTest {

    private static final String P = "FPS-TEST: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"fps".equals(System.getProperty("trycity.test"))) return;
        String adresse = System.getProperty("trycity.server", "127.0.0.1:25598");
        Path packs = Path.of("resourcepacks");
        try {
            ueberlagerungen(packs);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        waehlen(context, List.of());
        context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
        context.waitTicks(20);

        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("Frostnacht", adresse, ServerData.Type.OTHER), false, null));
        context.waitFor(client -> client.level != null && client.player != null && client.screen == null, 20 * 120);
        System.out.println(P + "verbunden als " + context.computeOnClient(client -> client.player.getName().getString()));
        // Chunks, Wesen, Daten-Marker – und der Server hält die Partie im Warteraum (fps_lauf.py: /fn halten)
        context.waitTicks(20 * 15);
        context.runOnClient(client -> IrisOutlineTest.hideGui(client, true));
        String size = context.computeOnClient(client -> client.getWindow().getWidth() + "x" + client.getWindow().getHeight());
        System.out.println(P + "Fenster " + size + ", Ort " + context.computeOnClient(client -> client.player.blockPosition().toShortString()));
        zaehlen(context);

        Map<String, double[]> erg = new java.util.LinkedHashMap<>();
        boolean alt = Files.isDirectory(packs.resolve("fps_alt"));
        // „vorher“ = die Shader aus dem letzten Commit des Packs (fps_alt, fps_lauf.py), sonst alles gleich. Die
        // Culling-Box ist seit dem 02.12. drin und läuft als eigene Variante mit (Breite/Höhe 0, im Client gesetzt).
        // zweimal im Wechsel, damit Ausreißer nicht eine Variante allein treffen
        for (int runde = 0; runde < 2; runde++) {
            erg.merge("Warteraum neu", messe(context, "Warteraum, neu"), FrostFpsTest::summe);
            if (alt) {
                waehlen(context, List.of("file/fps_alt"));
                erg.merge("Warteraum vorher", messe(context, "Warteraum, vorher (alte Shader)"), FrostFpsTest::summe);
                waehlen(context, List.of());
            }
            culling(context, false);
            erg.merge("  ohne Culling-Box", messe(context, "Warteraum, neu, ohne Culling-Box"), FrostFpsTest::summe);
            culling(context, true);
            waehlen(context, List.of("file/fps_ohne_kette"));
            erg.merge("  ohne Post-Kette", messe(context, "Warteraum, neu, ohne Post-Kette"), FrostFpsTest::summe);
            waehlen(context, List.of());
        }
        // Runde starten (Dunkelheit drinnen bis Strom an): der Lauf hat uns zum Operator gemacht
        String ich = context.computeOnClient(client -> client.player.getName().getString());
        context.runOnClient(client -> {
            client.player.connection.sendCommand("fn gott " + ich);
            client.player.connection.sendCommand("fn halten");
            client.player.connection.sendCommand("fn start");
        });
        context.waitTicks(20 * 6);
        bild(context, "fps_runde_dunkel_0");
        context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 180f));
        context.waitTicks(10);
        bild(context, "fps_runde_dunkel_180");
        for (int runde = 0; runde < 2; runde++) {
            erg.merge("Runde neu", messe(context, "Runde (Dunkelheit), neu"), FrostFpsTest::summe);
            if (alt) {
                waehlen(context, List.of("file/fps_alt"));
                erg.merge("Runde vorher", messe(context, "Runde, vorher (alte Shader)"), FrostFpsTest::summe);
                waehlen(context, List.of());
            }
        }
        int weg = context.computeOnClient(FrostFpsTest::displaysWeg);
        System.out.println(P + weg + " Display-Wesen im Client entfernt (Daten-Marker bleiben)");
        context.waitTicks(10);
        double[] ohne = messe(context, "Runde ohne Display-Wesen");
        erg.put("  ohne Displays", new double[]{ohne[0] * 2, ohne[1] * 2});

        System.out.println(P + "──────── Ergebnis (je Bild: CPU = Bildzeit des Clients ohne Present, GPU = GPU-Zeit; Mittel der 4 "
                + "Blickrichtungen) ────────");
        for (Map.Entry<String, double[]> e : erg.entrySet()) {
            double cpu = e.getValue()[0] / 2, gpu = e.getValue()[1] / 2;
            System.out.printf(java.util.Locale.ROOT, "%s%-20s CPU %6.2f ms  GPU %6.2f ms  -> höchstens %4.0f FPS%n", P,
                    e.getKey(), cpu, gpu, 1000.0 / Math.max(cpu, gpu));
        }
        context.runOnClient(client -> client.disconnectFromWorld(Component.literal("FPS-Test fertig")));
        context.waitFor(client -> client.level == null, 20 * 30);
        context.runOnClient(client -> client.setScreen(new TitleScreen()));
        context.waitTicks(5);
    }

    private static final java.util.Map<Integer, float[]> BOXEN = new java.util.HashMap<>();

    /**
     * Culling-Box der Displays (außer Daten-Markern) im Client aus- bzw. wieder einschalten. Aus = Breite/Höhe 0 wie vor
     * der Änderung (der Client zeichnet sie dann immer).
     */
    private static void culling(ClientGameTestContext context, boolean an) {
        int n = context.computeOnClient(client -> {
            try {
                var wf = Display.class.getDeclaredField("DATA_WIDTH_ID");
                var hf = Display.class.getDeclaredField("DATA_HEIGHT_ID");
                wf.setAccessible(true);
                hf.setAccessible(true);
                @SuppressWarnings("unchecked") var w = (net.minecraft.network.syncher.EntityDataAccessor<Float>) wf.get(null);
                @SuppressWarnings("unchecked") var h = (net.minecraft.network.syncher.EntityDataAccessor<Float>) hf.get(null);
                int k = 0;
                for (Entity e : client.level.entitiesForRendering()) {
                    if (!(e instanceof Display d) || marker(d)) continue;
                    if (!an) {
                        BOXEN.put(e.getId(), new float[]{d.getEntityData().get(w), d.getEntityData().get(h)});
                        d.getEntityData().set(w, 0f);
                        d.getEntityData().set(h, 0f);
                    } else {
                        float[] b = BOXEN.get(e.getId());
                        if (b == null) continue;
                        d.getEntityData().set(w, b[0]);
                        d.getEntityData().set(h, b[1]);
                    }
                    k++;
                }
                if (an) BOXEN.clear();
                return k;
            } catch (ReflectiveOperationException ex) {
                throw new RuntimeException(ex);
            }
        });
        System.out.println(P + "Culling-Box " + (an ? "wieder an" : "aus") + " bei " + n + " Displays");
        context.waitTicks(5);
    }

    private static boolean marker(Display d) {
        if (!(d instanceof Display.ItemDisplay i)) return false;
        Identifier m = i.getItemStack().get(DataComponents.ITEM_MODEL);
        return m != null && m.getPath().startsWith("claim_border/");
    }

    private static void bild(ClientGameTestContext context, String n) {
        context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
        context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
        context.waitTicks(5);
        System.out.println(P + "Bild screenshots/" + n + ".png");
    }

    private static double[] summe(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1]};
    }

    /** Was der Client am Startplatz hat: Wesen je Art. */
    private static void zaehlen(ClientGameTestContext context) {
        String s = context.computeOnClient(client -> {
            Map<String, Integer> n = new TreeMap<>();
            for (Entity e : client.level.entitiesForRendering()) {
                n.merge(e.getType().toShortString(), 1, Integer::sum);
            }
            return n.toString();
        });
        System.out.println(P + "Wesen im Client: " + s);
    }

    /** Alle Display-Wesen außer den Daten-Markern (Item-Modell smpglobal:claim_border/…) aus dem Client nehmen. */
    private static int displaysWeg(Minecraft client) {
        List<Entity> weg = new ArrayList<>();
        for (Entity e : client.level.entitiesForRendering()) {
            if (e instanceof Display.ItemDisplay d) {
                Identifier m = d.getItemStack().get(DataComponents.ITEM_MODEL);
                if (m != null && m.getPath().startsWith("claim_border/")) continue;
                weg.add(e);
            } else if (e instanceof Display) {
                weg.add(e);
            }
        }
        for (Entity e : weg) client.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
        return weg.size();
    }

    /** Tryus plus die genannten Überlagerungen (über Tryus) einschalten, neu laden. */
    private static void waehlen(ClientGameTestContext context, List<String> extra) {
        context.runOnClient(client -> {
            PackRepository repo = client.getResourcePackRepository();
            repo.reload();
            List<String> selected = new ArrayList<>();
            for (String id : repo.getSelectedIds()) if (!id.startsWith("file/fps_") && !id.equals("file/Tryus")) selected.add(id);
            selected.add("file/Tryus");
            selected.addAll(extra);
            repo.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone(), 20 * 120);
        context.waitTicks(40);
    }

    /**
     * Bildzeit und GPU-Zeit in vier Blickrichtungen (waagerecht, je 90°): je Richtung 15 Bilder Vorlauf, dann der
     * Median aus 50. @return {Bild ms, GPU ms}, gemittelt über die Richtungen
     */
    private static double[] messe(ClientGameTestContext context, String was) {
        context.runOnClient(client -> client.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.ALWAYS_ON));
        double cpuSumme = 0, gpuSumme = 0;
        StringBuilder je = new StringBuilder();
        for (int r = 0; r < 4; r++) {
            float yaw = r * 90f;
            context.runOnClient(client -> {
                client.player.setYRot(yaw);
                client.player.setXRot(5f);
            });
            context.waitTicks(15);
            double[] bild = new double[50], gpu = new double[50];
            for (int i = 0; i < bild.length; i++) {
                long t0 = System.nanoTime();
                context.waitTicks(1);
                double wand = (System.nanoTime() - t0) / 1e6;
                // CPU: Bildzeit des Clients (Update, Extract, Render ohne Present) - im Testbetrieb läuft der Takt
                // fest, die Wanduhr misst nur den Takt. GPU: Auslastung x Bildabstand.
                bild[i] = context.computeOnClient(Minecraft::getFrameTimeNs) / 1e6;
                gpu[i] = context.computeOnClient(Minecraft::getGpuUtilization) / 100.0 * wand;
            }
            Arrays.sort(bild);
            Arrays.sort(gpu);
            cpuSumme += bild[bild.length / 2];
            gpuSumme += gpu[gpu.length / 2];
            je.append(String.format(java.util.Locale.ROOT, " %d°: %.1f/%.1f", (int) yaw, bild[bild.length / 2], gpu[gpu.length / 2]));
        }
        System.out.printf(java.util.Locale.ROOT, "%s%-42s CPU %6.2f ms  GPU %6.2f ms  (je Richtung CPU/GPU:%s)%n", P, was,
                cpuSumme / 4, gpuSumme / 4, je);
        return new double[]{cpuSumme / 4, gpuSumme / 4};
    }

    // ── Überlagerungs-Packs ────────────────────────────────────────────────────────────────────────────

    private static void ueberlagerungen(Path packs) throws IOException {
        Path tryus = packs.resolve("Tryus/assets/minecraft");
        pack(packs.resolve("fps_ohne_winter"), "shaders/post/tryus_winter.fsh",
                verwerfen(Files.readString(tryus.resolve("shaders/post/tryus_winter.fsh"))));
        pack(packs.resolve("fps_ohne_frost"), "shaders/post/tryus_frostnacht.fsh",
                verwerfen(Files.readString(tryus.resolve("shaders/post/tryus_frostnacht.fsh"))));
        pack(packs.resolve("fps_ohne_kette"), "post_effect/entity_outline.json", VANILLA_KETTE);
    }

    /** Derselbe Shader, der aber sofort verwirft (wie ohne Effekt) – gleiche Eingänge, kein Bindungsärger. */
    private static String verwerfen(String fsh) {
        int i = fsh.indexOf("void main() {");
        if (i < 0) throw new IllegalStateException("main() nicht gefunden");
        int j = i + "void main() {".length();
        return fsh.substring(0, j) + "\n    if (GameTime > -1.0) { discard; }" + fsh.substring(j);
    }

    private static void pack(Path dir, String datei, String inhalt) throws IOException {
        Path f = dir.resolve("assets/minecraft/" + datei);
        Files.createDirectories(f.getParent());
        Files.writeString(f, inhalt, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":84,\"min_format\":84,\"max_format\":99,\"description\":\"FPS-Test\"}}", StandardCharsets.UTF_8);
    }

    private static final String VANILLA_KETTE = """
            {"targets":{"swap":{}},"passes":[
             {"vertex_shader":"minecraft:core/screenquad","fragment_shader":"minecraft:post/entity_sobel",
              "inputs":[{"sampler_name":"In","target":"minecraft:entity_outline"}],"output":"swap"},
             {"vertex_shader":"minecraft:core/screenquad","fragment_shader":"minecraft:post/entity_outline_box_blur",
              "inputs":[{"sampler_name":"In","target":"swap","bilinear":true}],"output":"minecraft:entity_outline",
              "uniforms":{"BlurConfig":[{"name":"BlurDir","type":"vec2","value":[1.0,0.0]},{"name":"Radius","type":"float","value":2.0}]}},
             {"vertex_shader":"minecraft:core/screenquad","fragment_shader":"minecraft:post/entity_outline_box_blur",
              "inputs":[{"sampler_name":"In","target":"minecraft:entity_outline","bilinear":true}],"output":"swap",
              "uniforms":{"BlurConfig":[{"name":"BlurDir","type":"vec2","value":[0.0,1.0]},{"name":"Radius","type":"float","value":2.0}]}},
             {"vertex_shader":"minecraft:core/screenquad","fragment_shader":"minecraft:post/blit",
              "inputs":[{"sampler_name":"In","target":"swap"}],"output":"minecraft:entity_outline",
              "uniforms":{"BlitConfig":[{"name":"ColorModulate","type":"vec4","value":[1.0,1.0,1.0,1.0]}]}}]}
            """;
}
