package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.PackRepository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Mondlicht-Kegel aus bestimmten Blickwinkeln ({@code -Pnur=fenster}, Leon 02.12.2026: „in manchen Winkeln werden
 * beide Fenster-Schein-Sachen ausgeblendet … 34.46 100.67 15.40 230.31 3.81 sehe ich beide nicht, 251.16 7.56 schon“).
 * Verbindet sich mit dem Frostnacht-Testserver (wie {@link FrostFpsTest}), startet die Runde, stellt sich an Leons Stelle
 * und macht Bilder: jetziger Stand, ohne Sichtbarkeits-Maske (alle Kegel), alte Shader.
 */
public class MondFensterTest implements FabricClientGameTest {

    private static final String P = "FENSTER-TEST: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"fenster".equals(System.getProperty("trycity.test"))) return;
        String adresse = System.getProperty("trycity.server", "127.0.0.1:25598");
        Path packs = Path.of("resourcepacks");
        try {
            String vsh = Files.readString(packs.resolve("Tryus/assets/minecraft/shaders/post/tryus_frostnacht.vsh"));
            if (!vsh.contains("fnMisc.w = float(mask);")) throw new IllegalStateException("Maske nicht gefunden");
            Path f = packs.resolve("fps_maske_aus/assets/minecraft/shaders/post/tryus_frostnacht.vsh");
            Files.createDirectories(f.getParent());
            Files.writeString(f, vsh.replace("fnMisc.w = float(mask);", "fnMisc.w = float(16777215u);"), StandardCharsets.UTF_8);
            Files.writeString(packs.resolve("fps_maske_aus/pack.mcmeta"),
                    "{\"pack\":{\"pack_format\":84,\"min_format\":84,\"max_format\":99,\"description\":\"Maske aus\"}}");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        waehlen(context, List.of());
        context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
        context.waitTicks(20);
        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("Frostnacht", adresse, ServerData.Type.OTHER), false, null));
        context.waitFor(client -> client.level != null && client.player != null && client.screen == null, 20 * 120);
        context.waitTicks(20 * 12);
        String ich = context.computeOnClient(client -> client.player.getName().getString());
        context.runOnClient(client -> {
            IrisOutlineTest.hideGui(client, true);
            client.player.connection.sendCommand("fn gott " + ich);
            client.player.connection.sendCommand("fn halten");
            client.player.connection.sendCommand("fn start");
        });
        context.waitTicks(20 * 4);
        // Leons Stellen (02.12.2026): Name, Ort, Gier, Neigung
        String[][] blicke = {{"labor230", "34.46 100.67 15.40", "230.31", "3.81"}, {"labor251", "34.46 100.67 15.40", "251.16", "7.56"},
                {"dach1", "14.83 100.67 -11.46", "-104.98", "-42.77"}, {"dach2", "19.40 100.00 -11.74", "609.18", "-46.13"},
                {"dach3", "13.30 100.00 -4.30", "597.03", "-37.43"}};
        String[][] varianten = {{"jetzt"}, {"maske_aus", "file/fps_maske_aus"}, {"alt", "file/fps_alt"}};
        for (String[] v : varianten) {
            List<String> extra = new ArrayList<>();
            for (int i = 1; i < v.length; i++) extra.add(v[i]);
            waehlen(context, extra);
            for (String[] b : blicke) {
                context.runOnClient(client -> client.player.connection.sendCommand(
                        "tp @s " + b[1] + " " + b[2] + " " + b[3]));
                context.waitTicks(30);
                String n = "fenster_" + v[0] + "_" + b[0];
                context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
                context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                        de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
                context.waitTicks(5);
                System.out.println(P + "Bild screenshots/" + n + ".png");
            }
        }
        context.runOnClient(client -> client.disconnectFromWorld(Component.literal("Fenster-Test fertig")));
        context.waitFor(client -> client.level == null, 20 * 30);
        context.runOnClient(client -> client.setScreen(new TitleScreen()));
        context.waitTicks(5);
    }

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
        context.waitTicks(30);
    }
}
