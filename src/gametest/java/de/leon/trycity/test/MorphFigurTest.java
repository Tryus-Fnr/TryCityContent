package de.leon.trycity.test;

import de.leon.trycity.morph.RigSummon;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.server.packs.repository.PackRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Frostnacht-Gegner als Morph ({@code -Pnur=morphfigur}, 06.12.2026): die eigene Figur in F5
 * ({@code FigurLook}, Bild für Bild) und daneben zweimal, wie ein Zuschauer sie vom Server bekommt
 * (Ständer + ItemDisplays, {@link RigSummon#figur}) – links Stehen, rechts Laufen. Alle drei müssen
 * gleich groß sein und in dieselbe Richtung schauen. Danach Schleichen + F (Spezial-Animation) und
 * für den Größten das Inventar. Bilder: {@code screenshots/mf_*.png}.
 */
public class MorphFigurTest implements FabricClientGameTest {

    /** Figur, Spezial-Animation (wie MorphFigur auf dem Server). */
    private static final String[][] FIGUREN = {
            {"wichtel", "attack"}, {"nussknacker", "stampfen"}, {"rauschgoldengel", "heilen"},
            {"paeckchen", "zuenden"}, {"weihnachtsmann", "rufen"}};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"morphfigur".equals(System.getProperty("trycity.test"))) return;
        context.runOnClient(client -> {
            client.getWindow().setWindowed(1280, 720);
            client.options.cloudStatus().set(CloudStatus.OFF);
            PackRepository packs = client.getResourcePackRepository();
            packs.reload();
            List<String> selected = new ArrayList<>(packs.getSelectedIds());
            if (!selected.contains("file/Tryus")) selected.add("file/Tryus");
            packs.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone());

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamerule doDaylightCycle false");
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                IrisOutlineTest.hideGui(client, true);
            });

            for (String[] f : FIGUREN) {
                String id = f[0];
                float hoehe;
                String stehen, laufen;
                try {
                    hoehe = RigSummon.hoehe(id);
                    float abstand = Math.max(2.2f, hoehe * 1.1f);
                    stehen = RigSummon.figur(id, "idle", 0.0, -90f, "~ ~ ~" + fmt(abstand));
                    laufen = RigSummon.figur(id, "walk", 0.3, -90f, "~ ~ ~" + fmt(-abstand));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                world.getServer().runCommand("kill @e[type=!player]");
                // Wie der Server (MorphLook.figur): Spieler so groß wie die Figur
                world.getServer().runCommand("attribute @p minecraft:scale base set " + fmt(hoehe / 1.8f));
                world.getServer().runCommand("execute as @p at @s run tp @s ~ ~ ~ -90 0");
                IrisOutlineTest.morph(world, "{\"v\":1,\"active\":true,\"entity\":\"minecraft:armor_stand\",\"custom\":\"tryus:" + id + "\"}");
                world.getServer().runCommand("execute at @p run " + stehen);
                world.getServer().runCommand("execute at @p run " + laufen);
                context.waitTicks(30);
                IrisOutlineTest.shot(context, "mf_" + id + "_f5");
                // Schleichen + F vom Server – Bild etwa in der Mitte der Spezial-Animation
                IrisOutlineTest.event(world, "{\"v\":1,\"event\":\"special\",\"ms\":750}");
                context.waitTicks(12);
                IrisOutlineTest.shot(context, "mf_" + id + "_" + f[1]);
                context.waitTicks(40);
            }

            context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
            context.waitTicks(20);
            IrisOutlineTest.shot(context, "mf_weihnachtsmann_inventar");
            context.setScreen(() -> null);
        }
    }

    private static String fmt(float v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }
}
