package de.leon.trycity.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.FocusableTextWidget;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.Holder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.packs.repository.PackRepository;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import java.util.zip.Deflater;

/**
 * Hover-Ebene der Dialoge ({@code -Pnur=dialoghover}): zeigt fertige Dialoge aus dem Plugin, fährt mit der Maus auf die
 * Klickflächen und macht Bilder. Server-Teil: TryusCloudGlobalServer {@code ui/HoverCanvas}, Pack:
 * {@code include/tryus/dialog_hover.glsl}.
 *
 * <p>Umgebung {@code TRYCITY_DIALOGE} = Ordner mit {@code <name>.json}: {@code {"dialog": <Vanilla-Dialog>, "breite",
 * "zeilen", "punkte": [{"name", "x", "y"}]}} (Punkte in Leinwand-Pixeln). Die schreibt SMPGlobal
 * {@code tools/dialog_hover_test.py} aus der Dialog-Vorschau. Dort werden die Bilder auch nachgemessen; hier steht je Bild
 * nur, wo der Client die Leinwand wirklich hingelegt hat (Zeilen „HOVER:“).</p>
 */
public class DialogHoverTest implements FabricClientGameTest {

    private static final String P = "HOVER: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"dialoghover".equals(System.getProperty("trycity.test"))) return;
        Path ordner = Path.of(System.getenv("TRYCITY_DIALOGE"));
        // Fenster@GUI-Skala: 480x270, 640x360, 960x540 und das kleinste, ungerade Maß 427x240 (Inhalt rutscht dort nach oben)
        String[] ansichten = System.getenv().getOrDefault("TRYCITY_ANSICHTEN",
                "1920x1080@4,1920x1080@3,1920x1080@2,1708x960@4").split(",");
        pack(context);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getServer().runCommand("time set noon");
            // ein früherer Test lässt die GPU-Anzeige an, sie ändert sich in jedem Bild
            context.runOnClient(client -> client.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.NEVER));
            context.waitTicks(60);
            List<Path> dateien;
            try (Stream<Path> s = Files.list(ordner)) {
                dateien = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            for (Path datei : dateien) {
                String name = datei.getFileName().toString().replace(".json", "");
                JsonObject o;
                try {
                    o = JsonParser.parseString(Files.readString(datei)).getAsJsonObject();
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                JsonElement roh = o.get("dialog");
                int groesse = world.getServer().computeOnServer(server -> {
                    var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
                    Holder<Dialog> dialog = Holder.direct(Dialog.DIRECT_CODEC.parse(ops, roh).getOrThrow());
                    server.getPlayerList().getPlayers().getFirst().openDialog(dialog);
                    RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
                    ClientboundShowDialogPacket.STREAM_CODEC.encode(buf, new ClientboundShowDialogPacket(dialog));
                    byte[] bytes = new byte[buf.readableBytes()];
                    buf.readBytes(bytes);
                    System.out.println(P + name + " Paket " + bytes.length + " Bytes, gepackt " + gepackt(bytes));
                    return bytes.length;
                });
                context.waitTicks(10);
                for (String ansicht : ansichten) {
                    String[] a = ansicht.split("[x@]");
                    // Größe nur bei Bedarf ändern: mit Vulkan darf das Fenster im Lauf nicht wachsen (--width/--height beim Start)
                    boolean passt = context.computeOnClient(client -> client.getWindow().getWidth() == Integer.parseInt(a[0])
                            && client.getWindow().getHeight() == Integer.parseInt(a[1]));
                    if (!passt) {
                        context.runOnClient(client -> client.getWindow().setWindowed(Integer.parseInt(a[0]), Integer.parseInt(a[1])));
                        context.waitTicks(5);
                    }
                    context.runOnClient(client -> {
                        client.options.guiScale().set(Integer.parseInt(a[2]));
                        client.resizeGui();
                    });
                    context.waitTicks(5);
                    aufnehmen(context, name + "_" + ansicht.replace('@', 's'), o);
                }
                // Zusatzzeilen im Item-Tooltip (F3+H) dürfen nichts verschieben
                context.runOnClient(client -> client.options.advancedItemTooltips = true);
                aufnehmen(context, name + "_f3h", o);
                context.runOnClient(client -> client.options.advancedItemTooltips = false);
                double[] zeit = new double[2];
                JsonObject erster = o.getAsJsonArray("punkte").get(0).getAsJsonObject();
                for (int i = 0; i < 2; i++) {
                    maus(context, o, i == 0 ? null : erster);
                    zeit[i] = bildzeit(context);
                }
                System.out.printf(Locale.ROOT, "%s%s Bildzeit ohne Hover %.2f ms, mit %.2f ms%n", P, name, zeit[0], zeit[1]);
                context.runOnClient(client -> {
                    //? if <26.2 {
                    client.setScreen(null);
                    //?} else
                    /*client.gui.setScreen(null);*/
                });
                context.waitTicks(5);
            }
            System.out.println(P + "fertig");
        }
    }

    private static void aufnehmen(ClientGameTestContext context, String name, JsonObject o) {
        float[] lage = context.computeOnClient(client -> lage(o));
        int[] gui = context.computeOnClient(client -> new int[]{client.getWindow().getGuiScaledWidth(),
                client.getWindow().getGuiScaledHeight(), client.getWindow().getWidth(), client.getWindow().getHeight(),
                (int) client.getWindow().getGuiScale()});
        System.out.println(P + "LAGE " + name + " x0=" + lage[0] + " y0=" + lage[1] + " gui=" + gui[0] + "x" + gui[1]
                + " fenster=" + gui[2] + "x" + gui[3] + " skala=" + gui[4]);
        maus(context, o, null);
        bild(context, name + "__ohne");
        JsonArray punkte = o.getAsJsonArray("punkte");
        for (JsonElement e : punkte) {
            JsonObject p = e.getAsJsonObject();
            maus(context, o, p);
            bild(context, name + "__" + p.get("name").getAsString());
        }
    }

    /** Maus auf einen Leinwand-Punkt, {@code null} = in die Ecke. */
    private static void maus(ClientGameTestContext context, JsonObject o, JsonObject punkt) {
        double[] ziel = context.computeOnClient(client -> {
            double s = client.getWindow().getGuiScale();
            if (punkt == null) return new double[]{2, 2};
            float[] l = lage(o);
            return new double[]{(l[0] + punkt.get("x").getAsDouble()) * s, (l[1] + punkt.get("y").getAsDouble()) * s};
        });
        context.getInput().setCursorPos(ziel[0], ziel[1]);
        context.waitTicks(3);
    }

    /** Obere linke Ecke der Leinwand, abgelesen am Text-Feld des Dialogs. */
    private static float[] lage(JsonObject o) {
        FocusableTextWidget text = suchen(de.leon.trycity.compat.Mc.screen());
        if (text == null) throw new IllegalStateException("kein Dialog mit Text offen: " + de.leon.trycity.compat.Mc.screen());
        int breite = o.get("breite").getAsInt();
        // jede Zeile netto breite + 2, mittig, Stift 1 px vor der Leinwand (PixelCanvas.buildDialog)
        return new float[]{text.getX() + text.getWidth() / 2 - (breite + 2) / 2 + 1, text.getY() + text.getPadding()};
    }

    /** Das letzte: davor kann noch der Text neben einem Item stehen. */
    private static FocusableTextWidget suchen(ContainerEventHandler c) {
        FocusableTextWidget gefunden = null;
        if (c == null) return null;
        for (GuiEventListener g : c.children()) {
            if (g instanceof FocusableTextWidget t) gefunden = t;
            if (g instanceof ContainerEventHandler unten) {
                FocusableTextWidget t = suchen(unten);
                if (t != null) gefunden = t;
            }
        }
        return gefunden;
    }

    private static double bildzeit(ClientGameTestContext context) {
        double[] ms = new double[60];
        for (int i = 0; i < ms.length; i++) {
            context.waitTicks(1);
            ms[i] = context.computeOnClient(Minecraft::getFrameTimeNs) / 1e6;
        }
        Arrays.sort(ms);
        return ms[ms.length / 2];
    }

    private static int gepackt(byte[] bytes) {
        Deflater d = new Deflater();
        d.setInput(bytes);
        d.finish();
        byte[] puffer = new byte[bytes.length + 64];
        int n = d.deflate(puffer);
        d.end();
        return n;
    }

    private static void bild(ClientGameTestContext context, String n) {
        context.runOnClient(client -> {
            new java.io.File(client.gameDirectory, "screenshots/" + n + ".png").delete();
            Screenshot.grab(client.gameDirectory, n + ".png", de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {});
        });
        context.waitTicks(2);
    }

    private static void pack(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PackRepository repo = client.getResourcePackRepository();
            repo.reload();
            List<String> selected = new ArrayList<>();
            for (String id : repo.getSelectedIds()) if (!id.startsWith("file/")) selected.add(id);
            selected.add("file/Tryus");
            repo.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone(), 20 * 120);
        context.waitTicks(40);
        System.out.println(P + "Packs: " + context.computeOnClient(client -> client.getResourcePackRepository().getSelectedIds()));
    }
}
