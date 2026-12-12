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
 * Welt-Text mit zwei Pack-Ständen nebeneinander ({@code -Pnur=welttext}): Text Displays mit und ohne
 * Text-Effekt, durchscheinend, mit Hintergrund, ein Schild, ein Namensschild und ein Titel mit Effekt –
 * einmal ohne, ab 26.3 auch mit „Verbesserte Transparenz“ (OIT, eigene Text-Pipelines).
 *
 * <p>Zum Vergleichen eines Shader-Umbaus: den alten Stand als {@code resourcepacks/TryusAlt} in den
 * Testordner legen (z. B. {@code git archive HEAD}), den neuen bringt prepareIrisTest als {@code Tryus}.
 * Bilder {@code welttext_<alt|neu>_<aus|oit>.png} und eine Gegenprobe {@code welttext_alt_aus_2.png}
 * (selber Stand zweimal) in {@code screenshots/}. Anlass: 10.12.2026 Cup/Dialogbox/HUD nur noch in den
 * GUI-Pipelines – Welt-Text durfte sich dabei nicht ändern (früher fehlte er auf 26.2 schon einmal ganz).</p>
 */
public class WeltTextTest implements FabricClientGameTest {

    private static final String P = "WELTTEXT: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"welttext".equals(System.getProperty("trycity.test"))) return;
        context.runOnClient(client -> client.getWindow().setWindowed(1280, 720));
        pack(context, "file/TryusAlt");

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            // Vignette und Einblenden neu gebauter Chunks ändern das Bild mit der Zeit – für den Vergleich aus
            option(context, "vignette", false);
            option(context, "chunkSectionFadeInTime", 0.0);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tp @p ~ ~ ~ -90 5");
            context.waitTicks(10);

            String d = "summon text_display ~4 ~%s ~%s {billboard:\"center\",%s}";
            world.getServer().runCommand(String.format(d, "1.9", "-1.6", "text:\"Normaler Text\""));
            world.getServer().runCommand(String.format(d, "1.6", "-1.6", "text:{text:\"Regenbogen\",color:\"#F8F85C\"}"));
            world.getServer().runCommand(String.format(d, "1.3", "-1.6", "text:{text:\"Effekt 54\",color:\"#F8F854\"}"));
            world.getServer().runCommand(String.format(d, "1.0", "-1.6", "text:{text:\"Effekt 70\",color:\"#F8F870\"}"));
            world.getServer().runCommand(String.format(d, "0.7", "-1.6", "text:{text:\"Effekt 88\",color:\"#F8F888\"}"));
            world.getServer().runCommand(String.format(d, "1.9", "1.4", "text:\"Durchscheinend\",see_through:1b"));
            world.getServer().runCommand(String.format(d, "1.5", "1.4", "text:\"Mit Hintergrund\",background:-1442840576"));
            world.getServer().runCommand(String.format(d, "1.1", "1.4", "text:{text:\"Schatten\",color:\"gold\"},shadow:1b"));
            world.getServer().runCommand("setblock ~3 ~ ~ oak_sign[rotation=4]{front_text:{messages:[\"Schild\",\"zweite Zeile\",\"\",\"\"]}}");
            world.getServer().runCommand("summon armor_stand ~5 ~0.3 ~0.4 {CustomName:\"Namensschild\",CustomNameVisible:1b,Invisible:1b,NoGravity:1b}");
            world.getServer().runCommand("title @a times 0 1000000 0");
            world.getServer().runCommand("title @a title {text:\"Titel Effekt\",color:\"#F8F85C\"}");
            context.waitTicks(20);
            // Zeit anhalten: Effekte laufen nach GameTime, sonst wäre jedes Bild anders
            world.getServer().runCommand("tick freeze");
            context.waitTicks(20);

            boolean oitDa = oit(context, false);
            for (String stand : new String[]{"alt", "neu"}) {
                pack(context, stand.equals("alt") ? "file/TryusAlt" : "file/Tryus");
                //? if <26.2 {
                world.getClientLevel().waitForChunksRender();
                //?} else
                /*world.getConnection().waitForChunksRender();*/
                context.waitTicks(30);
                oit(context, false);
                context.waitTicks(20);
                IrisOutlineTest.shot(context, "welttext_" + stand + "_aus");
                if (oitDa) {
                    oit(context, true);
                    context.waitTicks(30);
                    IrisOutlineTest.shot(context, "welttext_" + stand + "_oit");
                    oit(context, false);
                    context.waitTicks(20);
                }
            }
            // Gegenprobe: derselbe Stand zweimal – zeigt, wie viel Rauschen der Vergleich hat
            pack(context, "file/TryusAlt");
            //? if <26.2 {
            world.getClientLevel().waitForChunksRender();
            //?} else
            /*world.getConnection().waitForChunksRender();*/
            context.waitTicks(30);
            IrisOutlineTest.shot(context, "welttext_alt_aus_2");
            System.out.println(P + "fertig, OIT " + (oitDa ? "mitgeprüft" : "gibt es in dieser Version nicht"));
        }
    }

    /** Pack-Stand wählen (der andere fliegt raus) und neu laden. */
    private static void pack(ClientGameTestContext context, String id) {
        context.runOnClient(client -> {
            PackRepository packs = client.getResourcePackRepository();
            packs.reload();
            if (!packs.getAvailableIds().contains(id)) {
                throw new IllegalStateException(P + "Pack " + id + " fehlt im Testordner (resourcepacks/)");
            }
            List<String> selected = new ArrayList<>(packs.getSelectedIds());
            selected.remove("file/Tryus");
            selected.remove("file/TryusAlt");
            selected.add(id);
            packs.setSelected(selected);
        });
        CompletableFuture<Void> reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone());
        // Mojang-Einblendung muss ganz weg sein, sonst liegt sie halb durchsichtig über dem Bild
        //? if <26.2 {
        context.waitFor(client -> client.getOverlay() == null);
        //?} else
        /*context.waitFor(client -> client.gui.overlay() == null);*/
        context.waitTicks(20);
        System.out.println(P + "Pack " + id + " geladen");
    }

    /** „Verbesserte Transparenz“ (ab 26.3) an/aus; false, wenn es die Option nicht gibt. */
    private static boolean oit(ClientGameTestContext context, boolean an) {
        return option(context, "improvedTransparency", an);
    }

    /** Einstellung per Name setzen (gibt es nicht in jeder Version); false, wenn es sie nicht gibt. */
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
