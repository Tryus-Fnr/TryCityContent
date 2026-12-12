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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Beute aus dem Tresor ({@code -Pnur=tresor}): startet die Runde, stellt sich vor den Tresor und macht alle paar Ticks ein
 * Bild, während ihn der Testserver öffnet ({@code TryusFrostnacht/tools/probelauf/beute_bild.py}).
 */
public class TresorBeuteTest implements FabricClientGameTest {

    private static final String P = "TRESOR-TEST: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"tresor".equals(System.getProperty("trycity.test"))) return;
        String adresse = System.getProperty("trycity.server", "127.0.0.1:25598");
        waehlen(context, List.of());
        context.runOnClient(client -> client.getWindow().setWindowed(1280, 720));
        context.waitTicks(20);
        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("Frostnacht", adresse, ServerData.Type.OTHER), false, null));
        context.waitFor(client -> client.level != null && client.player != null && client.screen == null, 20 * 120);
        context.waitTicks(20 * 12);
        String ich = context.computeOnClient(client -> client.player.getName().getString());
        context.runOnClient(client -> {
            client.player.connection.sendCommand("fn gott " + ich);
            client.player.connection.sendCommand("fn start");
            client.player.connection.sendCommand("fn strom");
            client.player.connection.sendCommand("fn oeffnen alle");
        });
        context.waitTicks(20 * 5);
        context.runOnClient(client -> client.player.connection.sendCommand("tp @s 34.5 110 11 0 8"));
        context.waitTicks(40);
        System.out.println(P + "bereit");
        for (int i = 0; i < 36; i++) {
            String n = String.format("tresor_%02d", i);
            context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
            context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                    de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
            context.waitTicks(4);
        }
        context.waitTicks(20);
        System.out.println(P + "Bilder fertig");
        context.runOnClient(client -> client.disconnectFromWorld(Component.literal("Tresor-Test fertig")));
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
