package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Trycity Machine vor/nach dem Teilen der Textur ({@code -Pnur=maschine}, Leon 02.12.2026: „das Modell darf danach
 * nicht anders aussehen“). Vier Packs im Testordner (resourcepacks/masch_alt_0, masch_neu_0, masch_alt_8, masch_neu_8):
 * alter Stand aus git und das fertige, verkleinerte Release, die Animation je auf Bild 0 bzw. 8 festgenagelt. Normale
 * und Winter-Maschine als ItemDisplay, Bilder aus mehreren Richtungen und von weit weg (Mipmaps). Verglichen wird
 * außerhalb (screenshots/masch_*.png). Ergebnis 02.12.2026: alt = neu bis auf 4 einzelne Kantenpixel von 5,5 Mio. –
 * so viel wie die Gegenprobe neuv (5) zeigt, also Rundung an Texelkanten durch andere Atlas-Koordinaten; Bild 0→8
 * ändert bei alt und neu dieselben 7528 Pixel.
 *
 * <p>Fallen: beide Packs brauchen dieselbe Texturmenge (sonst anderer Atlas, schon das Gras weicht ab); festnageln mit
 * {@code frames:[k,k]} (ein einzelner Eintrag gilt als nicht animiert = oberstes Bild); Wesen erst einen Tick laufen
 * lassen, dann {@code tick freeze} (sonst kommen sie nie beim Client an).</p>
 */
public class MaschineTest implements FabricClientGameTest {

    private static final String P = "MASCHINE-TEST: ";
    // neuv = neu mit um 16 px verschobenem Animationsbild (Gegenprobe Rundungsrauschen an Texelkanten)
    private static final String[] PACKS = {"masch_alt_0", "masch_neu_0", "masch_neuv_0", "masch_alt_8", "masch_neu_8",
            "masch_neuv_8"};
    // Name, Ort, Gier, Neigung – die Maschinen stehen bei x 0 und x 10, z 0
    private static final String[][] BLICKE = {
            {"sued", "5.5 -55 -8", "0", "15"}, {"nord", "5.5 -55 9", "180", "15"},
            {"ost", "20 -55 0.5", "90", "12"}, {"west", "-10 -55 0.5", "-90", "12"},
            {"oben", "5.5 -45 -3", "0", "70"}, {"weit", "5.5 -48 -48", "0", "10"}};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"maschine".equals(System.getProperty("trycity.test"))) return;
        context.runOnClient(client -> {
            client.getWindow().setWindowed(1280, 720);
            client.options.cloudStatus().set(CloudStatus.OFF);
        });
        context.waitTicks(10);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamemode spectator @a");
            world.getServer().runCommand("kill @e[type=!player]");
            for (String[] m : new String[][]{{"0.5", "17"}, {"10.5", "2601"}}) {
                world.getServer().runCommand("summon item_display " + m[0] + " -57 0.5 {brightness:{sky:15,block:0},"
                        + "item:{id:\"minecraft:paper\",count:1,components:{\"minecraft:custom_model_data\":{floats:[" + m[1]
                        + "f]}}},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                        + "translation:[0f,0f,0f],scale:[2.25f,2.25f,2.25f]}}");
            }
            // Erst einen Moment laufen lassen: neue Wesen schickt der Server erst im nächsten Tick an den Client –
            // sofort eingefroren käme nie eins an (erster Lauf 02.12.2026: nur Gras auf den Bildern).
            context.waitTicks(20);
            world.getServer().runCommand("tick freeze");
            context.runOnClient(client -> IrisOutlineTest.hideGui(client, true));
            context.waitTicks(20);
            int displays = context.computeOnClient(client -> {
                int n = 0;
                for (var e : client.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.Display.ItemDisplay) n++;
                }
                return n;
            });
            System.out.println(P + displays + " ItemDisplays beim Client");
            if (displays != 2) throw new AssertionError("Maschinen nicht beim Client angekommen: " + displays);
            for (String pack : PACKS) {
                waehlen(context, pack);
                for (String[] b : BLICKE) {
                    world.getServer().runCommand("tp @a " + b[1] + " " + b[2] + " " + b[3]);
                    context.waitTicks(25);
                    String n = "masch_" + pack.substring("masch_".length()) + "_" + b[0];
                    context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
                    context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                            de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
                    context.waitTicks(5);
                    System.out.println(P + "Bild screenshots/" + n + ".png");
                }
            }
        }
        System.out.println(P + "fertig");
    }

    private static void waehlen(ClientGameTestContext context, String pack) {
        context.runOnClient(client -> {
            PackRepository repo = client.getResourcePackRepository();
            repo.reload();
            List<String> selected = new ArrayList<>();
            for (String id : repo.getSelectedIds()) if (!id.startsWith("file/")) selected.add(id);
            selected.add("file/" + pack);
            repo.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone(), 20 * 180);
        context.waitTicks(40);
        System.out.println(P + "Pack " + pack + " geladen");
    }
}
