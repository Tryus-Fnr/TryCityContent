package de.leon.trycity.test;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Waffen der Frostnacht in der Leiste ({@code -Pnur=slot}): Bildzeit und „ist das Symbol in jedem Bild da?“.
 *
 * <p>Anlass 12.12.2026, Leon: in Frostnacht 80 statt 400 FPS und „unten in meinem Inv flackert nur diese eine Waffe“.
 * Der Korkenknaller (3209) ist im Slot 16,67 px breit. {@code items/paper.json} hat {@code oversized_in_gui}, also
 * zeichnet der Client ihn nicht über den Item-Atlas, sondern über eine eigene Textur ({@code OversizedItemRenderer}),
 * die nach jedem GUI-Durchgang ohne dieses Item geschlossen wird.</p>
 *
 * <p>Mit den NoRisk-Teilen (nur Darstellung, kein Login) über {@code -Dfabric.addMods=…} läuft dieselbe Messung mit
 * und ohne deren HUD-Puffer (Schalter {@code FramePerf.hudCache} per Reflexion). Nur {@code nrc-abstraction} und
 * {@code nrc-owolib} laden, nie {@code nrc-compat}: das meldet sich mit dem echten Konto aus dem Launcher an. Dazu
 * {@code -PohneAudit}, sonst bricht unsere Mixin-Prüfung an NoRisk ab.</p>
 */
public class SlotFlackernTest implements FabricClientGameTest {

    private static final String P = "SLOT: ";
    private static final int BILDER = 120;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"slot".equals(System.getProperty("trycity.test"))) return;
        context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
        pack(context);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamemode adventure @p");
            context.runOnClient(client -> {
                client.options.guiScale().set(3);
                client.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.ALWAYS_ON);
            });
            context.waitTicks(60);

            List<String> schalter = new ArrayList<>(List.of(""));
            if (perf("hudCache") != null) {
                schalter = new ArrayList<>(List.of("alles an", "hudCache", "texParameterSkip", "combinedFboBind"));
            }
            for (String aus : schalter) {
                boolean stellen = !aus.isEmpty() && !aus.equals("alles an");
                if (stellen) context.runOnClient(client -> perfSetzen(aus, false));
                String kopf = aus.isEmpty() ? "ohne NoRisk" : stellen ? "NoRisk ohne " + aus : "NoRisk alles an";
                for (boolean leiste : new boolean[]{false, true}) {
                    String k = kopf + (leiste ? ", Aktionsleiste" : "");
                    messe(context, world, k + ": Nagelpistole + Bonbonkanone", leiste, 3202, 3207, 0);
                    messe(context, world, k + ": + Leimpistole (16,3)", leiste, 3202, 3207, 3204);
                    messe(context, world, k + ": + Korkenknaller (16,7)", leiste, 3202, 3207, 3209);
                }
                if (stellen) context.runOnClient(client -> perfSetzen(aus, true));
            }
            System.out.println(P + "fertig");
        }
    }

    /** Waffen in Slot 2–4 legen, {@value #BILDER} Bilder lang Zeit messen und den vierten Slot ansehen. */
    private static void messe(ClientGameTestContext context, TestSingleplayerContext world, String was, boolean leiste, int... cmd) {
        for (int i = 0; i < cmd.length; i++) {
            world.getServer().runCommand("item replace entity @p hotbar." + (i + 1) + " with "
                    + (cmd[i] == 0 ? "air" : "paper[custom_model_data={floats:[" + cmd[i] + "f]}] " + (i + 2)));
        }
        context.waitTicks(70);
        double[] cpu = new double[BILDER], gpu = new double[BILDER];
        for (int i = 0; i < BILDER; i++) {
            // wie FrostHud: alle 20 Ticks neu
            if (leiste && i % 20 == 0) world.getServer().runCommand("title @p actionbar \"Gold 100\"");
            long t0 = System.nanoTime();
            context.waitTicks(1);
            double wand = (System.nanoTime() - t0) / 1e6;
            cpu[i] = context.computeOnClient(Minecraft::getFrameTimeNs) / 1e6;
            gpu[i] = context.computeOnClient(Minecraft::getGpuUtilization) / 100.0 * wand;
        }
        // Symbol je Bild: wie viele Pixel des Slots unterscheiden sich vom leeren Nachbarslot (Slot 6)?
        int[] voll = new int[BILDER];
        for (int i = 0; i < BILDER; i++) {
            if (leiste && i % 20 == 0) world.getServer().runCommand("title @p actionbar \"Gold 100\"");
            int n = i;
            CompletableFuture<Integer> bild = new CompletableFuture<>();
            context.runOnClient(client -> Screenshot.takeScreenshot(de.leon.trycity.compat.Mc.mainTarget(), b -> {
                try (b) {
                    bild.complete(pixel(b));
                }
            }));
            context.waitFor(client -> bild.isDone(), 200);
            voll[n] = bild.join();
        }
        int max = Arrays.stream(voll).max().orElse(0);
        long weg = max < 40 ? 0 : Arrays.stream(voll).filter(v -> v < max / 2).count();
        Arrays.sort(cpu);
        Arrays.sort(gpu);
        System.out.printf(Locale.ROOT, "%s%-62s CPU %5.2f ms  GPU %5.2f ms  Symbol fehlt in %3d von %d Bildern (Pixel max %d)%n",
                P, was, cpu[BILDER / 2], gpu[BILDER / 2], weg, BILDER, max);
        String name = was.replaceAll("[^A-Za-z0-9]+", "_");
        context.runOnClient(client -> Screenshot.grab(client.gameDirectory, "slot_" + name + ".png",
                de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
        context.waitTicks(3);
    }

    /** Pixel im vierten Slot der Leiste, die nicht wie der (leere) sechste Slot aussehen. Ohne Zahl unten rechts. */
    private static int pixel(NativeImage b) {
        int s = 3, mitte = b.getWidth() / 2 / s, unten = b.getHeight() / s;
        int x4 = mitte - 90 + 3 * 20 + 2, x6 = mitte - 90 + 5 * 20 + 2, y = unten - 19;
        int n = 0;
        for (int dy = 0; dy < 9 * s; dy++) {
            for (int dx = 0; dx < 16 * s; dx++) {
                int a = b.getPixel(x4 * s + dx, y * s + dy), c = b.getPixel(x6 * s + dx, y * s + dy);
                int d = Math.abs((a & 255) - (c & 255)) + Math.abs((a >> 8 & 255) - (c >> 8 & 255)) + Math.abs((a >> 16 & 255) - (c >> 16 & 255));
                if (d > 90) n++;
            }
        }
        return n;
    }

    private static java.lang.reflect.Field perf(String name) {
        try {
            return Class.forName("gg.norisk.abstraction.perf.FramePerf").getField(name);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void perfSetzen(String name, boolean an) {
        try {
            perf(name).setBoolean(null, an);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static void pack(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PackRepository packs = client.getResourcePackRepository();
            packs.reload();
            List<String> selected = new ArrayList<>(packs.getSelectedIds());
            selected.remove("file/Tryus");
            selected.add("file/Tryus");
            packs.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone(), 20 * 120);
        context.waitTicks(60);
        System.out.println(P + "Pack geladen");
    }
}
