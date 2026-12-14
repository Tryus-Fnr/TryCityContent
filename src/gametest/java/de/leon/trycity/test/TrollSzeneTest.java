package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Ferngesteuerter Client ({@code -Pnur=troll}): führt Zeilen aus {@code trollsteuer.txt} aus, eine nach der anderen. */
public class TrollSzeneTest implements FabricClientGameTest {

    private static final String P = "TROLL-TEST: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"troll".equals(System.getProperty("trycity.test"))) return;
        Path steuer = Path.of("trollsteuer.txt");
        context.runOnClient(client -> {
            client.getWindow().setWindowed(1280, 720);
            client.options.renderDistance().set(8);
        });
        context.waitTicks(10);
        String adresse = "127.0.0.1:25611";
        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("Troll", adresse, ServerData.Type.OTHER), false, null));
        context.waitFor(client -> client.level != null && client.player != null && client.screen == null, 20 * 120);
        System.out.println(P + "verbunden als " + context.computeOnClient(client -> client.player.getName().getString()));
        int gelesen = 0, serieRest = 0, serieAbstand = 1, serieNr = 0, warten = 0;
        String serie = "";
        long tick = 0, zeit = System.nanoTime();
        while (true) {
            context.waitTicks(1);
            tick++;
            if (tick % 200 == 0) {
                long jetzt = System.nanoTime();
                System.out.printf(Locale.ROOT, "%s200 Ticks in %d ms%n", P, (jetzt - zeit) / 1_000_000);
                zeit = jetzt;
            }
            if (serieRest > 0 && tick % serieAbstand == 0) {
                serieRest--;
                bild(context, serie + "_" + String.format(Locale.ROOT, "%03d", serieNr++));
            }
            if (warten > 0) {
                warten--;
                continue;
            }
            List<String> zeilen;
            try {
                zeilen = Files.exists(steuer) ? Files.readAllLines(steuer, StandardCharsets.UTF_8) : List.of();
            } catch (IOException e) {
                continue;
            }
            if (zeilen.size() <= gelesen) continue;
            String z = zeilen.get(gelesen++);
            String[] a = z.trim().split(" ");
            switch (a[0]) {
                case "ende" -> {
                    context.runOnClient(client -> client.disconnectFromWorld(Component.literal("fertig")));
                    context.waitFor(client -> client.level == null, 20 * 30);
                    context.runOnClient(client -> client.setScreen(new TitleScreen()));
                    context.waitTicks(5);
                    return;
                }
                // Nach einem Neustart des Servers (neues Plugin): raus und wieder rein
                case "neu" -> {
                    context.runOnClient(client -> {
                        if (client.level != null) client.disconnectFromWorld(Component.literal("neu"));
                        ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                                new ServerData("Troll", adresse, ServerData.Type.OTHER), false, null);
                    });
                    context.waitFor(client -> client.level != null && client.player != null && client.screen == null, 20 * 120);
                    System.out.println(P + "wieder da");
                }
                case "bild" -> bild(context, a[1]);
                case "warte" -> warten = Integer.parseInt(a[1]);
                case "serie" -> {
                    serie = a[1];
                    serieRest = Integer.parseInt(a[2]);
                    serieAbstand = Integer.parseInt(a[3]);
                    serieNr = 0;
                }
                case "klick" -> context.runOnClient(client -> client.player.respawn());
                case "blick" -> context.runOnClient(client -> {
                    client.player.setYRot(Float.parseFloat(a[1]));
                    client.player.setXRot(Float.parseFloat(a[2]));
                });
                case "maus" -> context.runOnClient(client -> client.player.turn(Double.parseDouble(a[1]), Double.parseDouble(a[2])));
                case "vor" -> context.runOnClient(client -> client.options.keyUp.setDown(a[1].equals("an")));
                case "shift" -> context.runOnClient(client -> client.options.keyShift.setDown(a[1].equals("an")));
                case "abbau" -> {
                    if (a[1].equals("an")) context.getInput().holdKey(o -> o.keyAttack);
                    else context.getInput().releaseKey(o -> o.keyAttack);
                }
                case "benutzen" -> context.getInput().pressKey(o -> o.keyUse);
                case "hau" -> context.getInput().pressKey(o -> o.keyAttack);
                case "slot" -> context.runOnClient(client -> client.player.getInventory().setSelectedSlot(Integer.parseInt(a[1])));
                case "sag" -> context.runOnClient(client -> client.player.connection.sendChat(z.trim().substring(4)));
                case "inventar" -> context.runOnClient(client -> client.setScreen(a[1].equals("auf")
                        ? new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player) : null));
                case "hotbar" -> System.out.println(P + "hotbar " + context.computeOnClient(client -> {
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i < 9; i++) b.append(client.player.getInventory().getItem(i)).append(" | ");
                    return b;
                }));
                case "schau" -> context.runOnClient(client -> schau(client, new Vec3(Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]))));
                // Zum nächsten Wesen dieser Art (z. B. interaction), etwas über dessen Füße
                case "folge" -> context.runOnClient(client -> {
                    Entity n = null;
                    for (Entity e : client.level.entitiesForRendering()) {
                        if (e.getType().toShortString().equals(a[1]) && (n == null || e.distanceTo(client.player) < n.distanceTo(client.player))) n = e;
                    }
                    if (n != null) schau(client, n.position().add(0, 0.6, 0));
                });
                case "orte" -> System.out.println(P + "orte " + context.computeOnClient(client -> {
                    StringBuilder b = new StringBuilder();
                    for (Entity e : client.level.entitiesForRendering()) {
                        if (e.getType().toShortString().equals(a[1])) b.append(String.format(Locale.ROOT, "[%.2f %.2f %.2f] ", e.getX(), e.getY(), e.getZ()));
                    }
                    return b + "schaut auf " + (client.hitResult instanceof net.minecraft.world.phys.BlockHitResult h
                            ? h.getBlockPos().toShortString() + " " + client.level.getBlockState(h.getBlockPos()) : String.valueOf(client.hitResult))
                            + " maus " + client.mouseHandler.isMouseGrabbed();
                }));
                case "hud" -> context.runOnClient(client -> IrisOutlineTest.hideGui(client, a[1].equals("aus")));
                case "zustand" -> System.out.println(P + context.computeOnClient(TrollSzeneTest::zustand));
                case "hash" -> System.out.println(P + "hash " + a[1] + " " + context.computeOnClient(client -> hash(client, a)));
                default -> System.out.println(P + "? " + z);
            }
            System.out.println(P + "erledigt " + gelesen);
        }
    }

    private static void schau(Minecraft client, Vec3 ziel) {
        client.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, ziel);
    }

    private static String zustand(Minecraft client) {
        var p = client.player;
        Map<String, Integer> n = new TreeMap<>();
        for (Entity e : client.level.entitiesForRendering()) n.merge(e.getType().toShortString(), 1, Integer::sum);
        return String.format(Locale.ROOT, "ort %.3f %.3f %.3f blick %.1f %.1f leben %.1f faehrt %s kamera %s schirm %s wesen %s", p.getX(), p.getY(),
                p.getZ(), p.getYRot(), p.getXRot(), p.getHealth(), p.isPassenger(), client.getCameraEntity() == p ? "selbst" : "fremd",
                client.screen == null ? "-" : client.screen.getClass().getSimpleName(), n);
    }

    private static String hash(Minecraft client, String[] a) {
        long h = 17;
        int n = 0, luft = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = Integer.parseInt(a[2]); x <= Integer.parseInt(a[5]); x++) {
            for (int y = Integer.parseInt(a[3]); y <= Integer.parseInt(a[6]); y++) {
                for (int z = Integer.parseInt(a[4]); z <= Integer.parseInt(a[7]); z++) {
                    var s = client.level.getBlockState(pos.set(x, y, z));
                    h = h * 31 + Block.getId(s);
                    n++;
                    if (s.isAir()) luft++;
                }
            }
        }
        return Long.toHexString(h) + " bloecke " + n + " luft " + luft;
    }

    private static void bild(ClientGameTestContext context, String n) {
        context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
    }
}
