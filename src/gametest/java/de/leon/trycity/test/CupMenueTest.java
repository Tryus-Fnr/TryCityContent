package de.leon.trycity.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.scores.DisplaySlot;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Cup-Menü (SMPGlobal {@code cup/CupMenue}, Vollbild-Shader im Titel) im echten Client am lokalen Test-Netzwerk
 * ({@code -Pnur=cups}, Leon 07.12.2026: „teste noch alles durch mit fps und so“). Verbindet sich über den Proxy
 * (Umgebung {@code TRYCITY_SERVER}, Standard 192.168.178.179:25565 = Knoten-IP + startPort der Proxy-Task), öffnet /duel, klickt „Cups“ (derselbe Klick wie der Knopf im
 * Dialog), blättert mit dem Mausrad, öffnet mit Linksklick die Details, scrollt, geht mit Umschalt zurück, F = hosten,
 * schließt. Macht Bilder (screenshots/cup_*.png) und misst Bildzeit (CPU) und GPU-Zeit ohne und mit Menü, dazu mit
 * Iris-Shaderpack. Ausgabe: Zeilen „CUP-TEST:“, Fehler als „CUP-TEST: FEHL …“.
 *
 * <p>Seit 07.12. (Leons Rückmeldung) zusätzlich: schnelles Scrollen (jeder Raster-Schritt zählt), Rechtsklick wie
 * Linksklick (Details, Anmelden), Klickfeld vor der Kamera (kein NPC dahinter), Locator- und XP-Leiste im Menü weg,
 * Blickrichtung nach dem Schließen wie vorher, obwohl die Maus im Menü bewegt wurde.</p>
 *
 * <p>Vorbereitung (tools/cup_client_test.py in SMPGlobal): Proxy offline, Spielername per {@code -Pspielername},
 * Server-Pack für ihn abgeschaltet (sonst läge das Live-Pack über dem lokalen Stand), Rechte
 * {@code smpglobal.duel.cups(.hosten)}.</p>
 */
public class CupMenueTest implements FabricClientGameTest {

    private static final String P = "CUP-TEST: ";
    private static final Identifier DUEL_START = Identifier.parse("smpglobal:duel_start");
    private static int fehler;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"cups".equals(System.getProperty("trycity.test"))) return;
        // CloudNet setzt den Proxy-Listener auf Knoten-IP + startPort der Task (nicht den Port aus config.yml)
        String adresse = System.getenv().getOrDefault("TRYCITY_SERVER", "192.168.178.179:25565");
        packs(context);
        context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
        context.waitTicks(20);

        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("TryCity lokal", adresse, ServerData.Type.OTHER), false, null));
        warteAufWelt(context);
        System.out.println(P + "verbunden als " + context.computeOnClient(client -> client.player.getName().getString()));
        context.waitTicks(20 * 15);
        String offen = context.computeOnClient(client -> client.screen == null ? "-" : client.screen.getClass().getSimpleName());
        if (!offen.equals("-")) {
            System.out.println(P + "nach dem Betreten offen: " + offen + " - wird geschlossen");
            context.runOnClient(client -> client.setScreen(null));
            context.waitTicks(10);
        }
        System.out.println(P + "Ort " + context.computeOnClient(client -> client.player.blockPosition().toShortString())
                + ", Fenster " + context.computeOnClient(client -> client.getWindow().getWidth() + "x" + client.getWindow().getHeight()));
        bild(context, "cup_0_lobby");

        Map<String, double[]> erg = new LinkedHashMap<>();
        erg.put("ohne Menü", messe(context, "Lobby, ohne Menü"));

        // ── Öffnen über /duel → Cups ──
        String hand0 = context.computeOnClient(CupMenueTest::hand);
        boolean leiste0 = context.computeOnClient(CupMenueTest::seitenleiste);
        int slot0 = context.computeOnClient(client -> client.player.getInventory().getSelectedSlot());
        float yaw0 = context.computeOnClient(client -> client.player.getYRot());
        float pitch0 = context.computeOnClient(client -> client.player.getXRot());
        boolean wege0 = context.computeOnClient(CupMenueTest::wegpunkte);
        int stufe0 = context.computeOnClient(client -> client.player.experienceLevel);
        System.out.println(P + "vor dem Menü: Hand " + hand0 + ", Seitenleiste " + leiste0 + ", Platz " + slot0
                + ", Blick " + yaw0 + "/" + pitch0 + ", Wegpunkte " + wege0 + ", XP-Stufe " + stufe0);
        oeffnen(context, true);
        pruef(context, "Titel ist das Cup-Menü", client -> "tryus:cup_menue".equals(einfuegung(titel(client))));
        pruef(context, "Kamera ist die Spinne", client -> client.getCameraEntity() != client.player
                && client.getCameraEntity().getType().toShortString().equals("spider"));
        System.out.println(P + "Titel: " + context.computeOnClient(client -> titel(client) == null ? 0 : titel(client).getString().length())
                + " Zeichen, Kamera " + context.computeOnClient(client -> client.getCameraEntity().getType().toShortString()));
        context.waitTicks(30);
        bild(context, "cup_2_auswahl");
        pruef(context, "Seitenleiste im Menü weg", client -> !seitenleiste(client));
        pruef(context, "Hotbar im Menü leer (kein Item-Name)", client -> client.player.getInventory().getSelectedItem().isEmpty());
        pruef(context, "Locator-Leiste im Menü weg (keine Wegpunkte)", client -> !wegpunkte(client));
        pruef(context, "XP-Leiste im Menü weg", client -> client.player.getXpNeededForNextLevel() <= 0
                && client.player.experienceLevel <= 0);
        pruef(context, "Klickfeld vor der Kamera (Klick trifft nie einen NPC dahinter)", client ->
                client.hitResult instanceof net.minecraft.world.phys.EntityHitResult t
                        && t.getEntity().getType() == net.minecraft.world.entity.EntityType.INTERACTION);
        erg.put("Menü Auswahl", messe(context, "Menü offen, Auswahl"));

        // ── Maus bewegen: dreht den Spieler hinter der Spinne (beim Schließen muss der Blick zurück) ──
        context.getInput().moveCursor(600, 220);
        context.waitTicks(3);
        System.out.println(P + "Blick nach Mausbewegung im Menü: " + context.computeOnClient(client -> client.player.getYRot())
                + "/" + context.computeOnClient(client -> client.player.getXRot()));

        // ── Mausrad: weiter (runter = nächster Platz = späterer Cup) ──
        context.getInput().scroll(-1);
        context.waitTicks(3);
        bild(context, "cup_3_rad_vor_mitte");
        context.waitTicks(20);
        bild(context, "cup_4_rad_vor");
        // zurück auf den Platz, den der Server noch hält: Paper ruft dafür kein Event auf („kein Wechsel“) – der
        // Schritt darf trotzdem nicht verloren gehen (Leon 07.12.: „einmal passiert nix, beim 2. Mal 2 übersprungen“)
        context.getInput().scroll(1);
        context.waitTicks(35);
        pruef(context, "Raster zurück auf den Start-Platz zählt (12.12. gewählt)", client ->
                titelText(client).contains("05.12.") && !titelText(client).contains("15.12."));
        context.getInput().scroll(-1);
        context.waitTicks(35);
        pruef(context, "und ein Raster wieder vor (13.12. gewählt, nichts übersprungen)", client ->
                titelText(client).contains("15.12.") && !titelText(client).contains("05.12.")
                        && !titelText(client).contains("16.12."));
        // schnell: jeder Raster-Schritt zählt sofort (vorher 4 Ticks Pause, Leon: „nicht schnell scrollen“)
        for (int i = 0; i < 3; i++) {
            context.getInput().scroll(-1);
            context.waitTicks(1);
        }
        bild(context, "cup_4b_schnell_mitte");
        context.waitTicks(35);
        bild(context, "cup_4c_schnell_vor");
        pruef(context, "schnell 3× weiter → letzter Cup (18.12.)", client -> titelText(client).contains("18.12.")
                && !titelText(client).contains("13.12."));
        // umkehren mitten im Gleiten (zurück, nach 2 Ticks wieder vor): setzt dort an, wo die Karten stehen
        context.getInput().scroll(1);
        context.waitTicks(2);
        context.getInput().scroll(-1);
        context.waitTicks(1);
        bild(context, "cup_4d_umkehr_mitte");
        context.waitTicks(35);
        // schnell ganz zurück zu vergangenen Cups
        for (int i = 0; i < 6; i++) {
            context.getInput().scroll(1);
            context.waitTicks(1);
        }
        context.waitTicks(35);
        bild(context, "cup_5_rad_zurueck");
        pruef(context, "schnell 6× zurück → erster Cup (05.12.)", client -> titelText(client).contains("05.12.")
                && !titelText(client).contains("15.12."));

        // ── Linksklick: Details (vergangener Cup: Ergebnis-Liste) ──
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        context.waitTicks(3);
        bild(context, "cup_6_zu_details_mitte");
        context.waitTicks(25);
        bild(context, "cup_7_details");
        pruef(context, "Linksklick öffnet die Details (Ergebnis)", client -> titelText(client).contains("Nordwind"));
        erg.put("Menü Details", messe(context, "Menü offen, Details"));
        for (int i = 0; i < 4; i++) {
            context.getInput().scroll(-1);
            context.waitTicks(8);
        }
        context.waitTicks(15);
        bild(context, "cup_8_details_gescrollt");
        for (int i = 0; i < 4; i++) {
            context.getInput().scroll(1);
            context.waitTicks(8);
        }

        // ── Umschalt: zurück zur Auswahl ──
        context.getInput().holdKeyFor(options -> options.keyShift, 3);
        context.waitTicks(25);
        bild(context, "cup_9_zurueck");
        pruef(context, "nach Umschalt noch offen", client -> "tryus:cup_menue".equals(einfuegung(titel(client))));

        // ── F: Cup hosten (kommt bald) ──
        int chat0 = context.computeOnClient(CupMenueTest::chatZahl);
        context.getInput().holdKeyFor(options -> options.keySwapOffhand, 3);
        context.waitTicks(10);
        String neu = context.computeOnClient(client -> chatSeit(client, chat0));
        System.out.println(P + "Chat nach F: " + neu);
        String klein = neu.toLowerCase(Locale.ROOT);
        if (!klein.contains("bald") && !klein.contains("soon")) fehl("F (hosten) schreibt nichts in den Chat");

        // ── kommender Cup für alle Eingaben (Speed, 13.12.): Details + Anmelden per RECHTSklick, dann Linksklick ──
        for (int i = 0; i < 2; i++) {
            context.getInput().scroll(-1);
            context.waitTicks(1);
        }
        context.waitTicks(35);
        bild(context, "cup_10_kommend");
        pruef(context, "Speed-Cup gewählt (13.12.)", client -> titelText(client).contains("13.12.")
                && !titelText(client).contains("18.12."));
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        context.waitTicks(25);
        bild(context, "cup_11_kommend_details");
        pruef(context, "Rechtsklick öffnet die Details (Belohnungen)", client -> titelText(client).contains("Umhang"));
        pruef(context, "Rechtsklick öffnet keinen Dialog (NPC)", client -> client.screen == null);
        int chat1 = context.computeOnClient(CupMenueTest::chatZahl);
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        context.waitTicks(10);
        String anm = context.computeOnClient(client -> chatSeit(client, chat1));
        System.out.println(P + "Chat nach Anmelden (Rechtsklick): " + anm);
        if (!anm.toLowerCase(Locale.ROOT).contains("bald") && !anm.toLowerCase(Locale.ROOT).contains("soon")) {
            fehl("Anmelden per Rechtsklick schreibt nichts in den Chat");
        }
        int chat2 = context.computeOnClient(CupMenueTest::chatZahl);
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        context.waitTicks(10);
        String anm2 = context.computeOnClient(client -> chatSeit(client, chat2));
        System.out.println(P + "Chat nach Anmelden (Linksklick): " + anm2);
        if (!anm2.toLowerCase(Locale.ROOT).contains("bald") && !anm2.toLowerCase(Locale.ROOT).contains("soon")) {
            fehl("Anmelden per Linksklick schreibt nichts in den Chat");
        }

        // ── Q darf nichts fallen lassen (geprüft nach dem Schließen: Hand wie vorher) ──
        context.getInput().pressKey(options -> options.keyDrop);
        context.waitTicks(10);

        // ── Umschalt zweimal: Details → Auswahl → zu ──
        context.getInput().holdKeyFor(options -> options.keyShift, 3);
        context.waitTicks(15);
        context.getInput().holdKeyFor(options -> options.keyShift, 3);
        context.waitTicks(4);
        bild(context, "cup_12_schliesst");
        context.waitTicks(30);
        bild(context, "cup_13_zu");
        pruef(context, "Kamera wieder beim Spieler", client -> client.getCameraEntity() == client.player);
        pruef(context, "Titel weg", client -> !"tryus:cup_menue".equals(einfuegung(titel(client))));
        System.out.println(P + "nach dem Menü: Hand " + context.computeOnClient(CupMenueTest::hand)
                + ", Seitenleiste " + context.computeOnClient(CupMenueTest::seitenleiste));
        pruef(context, "Hand wie vorher (Q nichts fallen gelassen, Hotbar zurück)", client -> hand(client).equals(hand0));
        pruef(context, "Hotbar-Platz wie vorher", client -> client.player.getInventory().getSelectedSlot() == slot0);
        pruef(context, "Seitenleiste wie vorher", client -> seitenleiste(client) == leiste0);
        System.out.println(P + "Blick nach dem Menü: " + context.computeOnClient(client -> client.player.getYRot())
                + "/" + context.computeOnClient(client -> client.player.getXRot()) + " (vorher " + yaw0 + "/" + pitch0 + ")");
        pruef(context, "Blickrichtung wie vor dem Menü", client ->
                Math.abs(net.minecraft.util.Mth.wrapDegrees(client.player.getYRot() - yaw0)) < 1f
                        && Math.abs(client.player.getXRot() - pitch0) < 1f);
        pruef(context, "Locator-Leiste wie vorher", client -> wegpunkte(client) == wege0);
        pruef(context, "XP-Stufe wie vorher", client -> client.player.experienceLevel == stufe0);

        // ── Wiederholung: ohne/mit Menü abwechselnd, damit Ausreißer nicht eine Seite allein treffen ──
        erg.merge("ohne Menü", messe(context, "Lobby, ohne Menü (2)"), CupMenueTest::mittel);
        oeffnen(context, false);
        context.waitTicks(30);
        erg.merge("Menü Auswahl", messe(context, "Menü offen, Auswahl (2)"), CupMenueTest::mittel);
        schliessen(context);

        // ── mit Iris-Shaderpack (Complementary, wie im NoRisk-Profil) ──
        if (shaders(context, true)) {
            context.waitTicks(20 * 8);
            erg.put("Iris ohne Menü", messe(context, "Iris, ohne Menü"));
            oeffnen(context, false);
            context.waitTicks(30);
            bild(context, "cup_14_iris_auswahl");
            erg.put("Iris Menü", messe(context, "Iris, Menü offen"));
            context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
            context.waitTicks(30);
            bild(context, "cup_15_iris_details");
            context.getInput().holdKeyFor(options -> options.keyShift, 3);
            context.waitTicks(15);
            schliessen(context);
            shaders(context, false);
            context.waitTicks(20 * 3);
        }

        System.out.println(P + "──────── Ergebnis (Median je Bild: CPU = Bildzeit des Clients ohne Present, GPU = GPU-Zeit) ────────");
        for (Map.Entry<String, double[]> e : erg.entrySet()) {
            System.out.printf(Locale.ROOT, "%s%-16s CPU %6.2f ms  GPU %6.2f ms  -> höchstens %4.0f FPS%n", P, e.getKey(),
                    e.getValue()[0], e.getValue()[1], 1000.0 / Math.max(e.getValue()[0], e.getValue()[1]));
        }
        System.out.println(P + (fehler == 0 ? "ALLES OK" : fehler + " FEHLER"));
        context.runOnClient(client -> client.disconnectFromWorld(Component.literal("Cup-Test fertig")));
        context.waitFor(client -> client.level == null, 20 * 30);
        context.runOnClient(client -> client.setScreen(new TitleScreen()));
        context.waitTicks(5);
    }

    /** Wie waitFor, sagt aber, woran es hängt (Bildschirm, Titel, Grund beim Rauswurf). */
    private static void warteAufWelt(ClientGameTestContext context) {
        String zuletzt = "";
        for (int i = 0; i < 180 * 4; i++) {
            if (context.computeOnClient(client -> client.level != null && client.player != null)) return;
            String s = context.computeOnClient(CupMenueTest::bildschirm);
            if (!s.equals(zuletzt)) {
                System.out.println(P + "warte: " + s);
                zuletzt = s;
            }
            context.waitTicks(5);
        }
        throw new AssertionError("nicht in die Welt gekommen: " + zuletzt);
    }

    private static String bildschirm(Minecraft client) {
        if (client.screen == null) return "-";
        StringBuilder b = new StringBuilder(client.screen.getClass().getSimpleName())
                .append(" «").append(client.screen.getTitle().getString()).append('»');
        for (Class<?> c = client.screen.getClass(); c != null && c != net.minecraft.client.gui.screens.Screen.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(client.screen);
                    if (v instanceof Component comp) b.append(' ').append(f.getName()).append('=').append(comp.getString());
                    else if (v instanceof Record r) b.append(' ').append(f.getName()).append('=').append(r);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
        }
        return b.toString().replace("\n", " ");
    }

    // ── Menü ───────────────────────────────────────────────────────────────────────────────────────────

    /** /duel, dann der Klick auf die Cups-Kachel – wie der Knopf im Dialog ({a:"cups"} an smpglobal:duel_start). */
    private static void oeffnen(ClientGameTestContext context, boolean bilder) {
        context.runOnClient(client -> client.player.connection.sendCommand("duel"));
        context.waitFor(client -> client.screen instanceof DialogScreen, 20 * 10);
        context.waitTicks(10);
        if (bilder) bild(context, "cup_1_duel_dialog");
        context.runOnClient(client -> {
            CompoundTag tag = new CompoundTag();
            tag.putString("a", "cups");
            client.player.connection.send(new ServerboundCustomClickActionPacket(DUEL_START, Optional.of(tag)));
        });
        context.waitFor(client -> "tryus:cup_menue".equals(einfuegung(titel(client))) && client.getCameraEntity() != client.player, 20 * 10);
        context.waitFor(client -> client.screen == null, 20 * 5);
        System.out.println(P + "Menü offen nach /duel → Cups, Bildschirm "
                + context.computeOnClient(client -> client.screen == null ? "-" : client.screen.getClass().getSimpleName()));
    }

    private static void schliessen(ClientGameTestContext context) {
        context.getInput().holdKeyFor(options -> options.keyShift, 3);
        context.waitFor(client -> client.getCameraEntity() == client.player, 20 * 5);
        context.waitTicks(20);
    }

    private static String hand(Minecraft client) {
        var item = client.player.getInventory().getSelectedItem();
        return item.isEmpty() ? "leer" : item.getCount() + "x " + item.getHoverName().getString();
    }

    private static boolean wegpunkte(Minecraft client) {
        return client.player.connection.getWaypointManager().hasWaypoints();
    }

    private static String titelText(Minecraft client) {
        Component t = titel(client);
        return t == null ? "" : t.getString();
    }

    private static boolean seitenleiste(Minecraft client) {
        return client.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR) != null;
    }

    private static Component titel(Minecraft client) {
        try {
            Field f = client.gui.getClass().getDeclaredField("title");
            f.setAccessible(true);
            return (Component) f.get(client.gui);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String einfuegung(Component c) {
        return c == null ? null : c.getStyle().getInsertion();
    }

    // ── Chat (per Reflexion, die Felder heißen in jeder Fassung anders gut) ─────────────────────────────

    private static List<?> chatListe(Minecraft client) {
        try {
            Field f = client.gui.getChat().getClass().getDeclaredField("allMessages");
            f.setAccessible(true);
            return (List<?>) f.get(client.gui.getChat());
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    private static int chatZahl(Minecraft client) {
        return chatListe(client).size();
    }

    /** Neue Chatzeilen seit {@code n} (die Liste hat die neueste vorn). */
    private static String chatSeit(Minecraft client, int n) {
        List<?> l = chatListe(client);
        List<String> neu = new ArrayList<>();
        for (int i = 0; i < l.size() - n && i < l.size(); i++) {
            try {
                Component c = (Component) l.get(i).getClass().getMethod("content").invoke(l.get(i));
                neu.add(c.getString());
            } catch (ReflectiveOperationException e) {
                neu.add("?");
            }
        }
        return neu.isEmpty() ? "(nichts)" : String.join(" | ", neu);
    }

    // ── Prüfen, Bilder, Messen ─────────────────────────────────────────────────────────────────────────

    private static void pruef(ClientGameTestContext context, String was, java.util.function.Predicate<Minecraft> p) {
        boolean ok = context.computeOnClient(p::test);
        if (ok) System.out.println(P + "OK   " + was);
        else fehl(was);
    }

    private static void fehl(String was) {
        fehler++;
        System.out.println(P + "FEHL " + was);
    }

    private static void bild(ClientGameTestContext context, String n) {
        context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
        context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
        context.waitTicks(2);
        System.out.println(P + "Bild screenshots/" + n + ".png");
    }

    private static double[] mittel(double[] a, double[] b) {
        return new double[]{(a[0] + b[0]) / 2, (a[1] + b[1]) / 2};
    }

    /** 20 Bilder Vorlauf, dann Median aus 80. Blick bleibt, wie er ist (im Menü schaut die Spinnen-Kamera). */
    private static double[] messe(ClientGameTestContext context, String was) {
        DebugScreenEntryStatus vorher = context.computeOnClient(client -> client.debugEntries.getStatus(DebugScreenEntries.GPU_UTILIZATION));
        context.runOnClient(client -> client.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.ALWAYS_ON));
        context.waitTicks(20);
        double[] cpu = new double[80], gpu = new double[80];
        for (int i = 0; i < cpu.length; i++) {
            long t0 = System.nanoTime();
            context.waitTicks(1);
            double wand = (System.nanoTime() - t0) / 1e6;
            cpu[i] = context.computeOnClient(Minecraft::getFrameTimeNs) / 1e6;
            gpu[i] = context.computeOnClient(Minecraft::getGpuUtilization) / 100.0 * wand;
        }
        context.runOnClient(client -> client.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, vorher));
        Arrays.sort(cpu);
        Arrays.sort(gpu);
        double[] r = {cpu[cpu.length / 2], gpu[gpu.length / 2]};
        System.out.printf(Locale.ROOT, "%s%-34s CPU %6.2f ms (p90 %6.2f)  GPU %6.2f ms (p90 %6.2f)%n", P, was,
                r[0], cpu[cpu.length * 9 / 10], r[1], gpu[gpu.length * 9 / 10]);
        return r;
    }

    // ── Packs, Iris ────────────────────────────────────────────────────────────────────────────────────

    /** Nur das lokale Tryus-Pack (Kopie aus .minecraft, prepareIrisTest) – keine FPS-Überlagerungen. */
    private static void packs(ClientGameTestContext context) {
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
    }

    /** Iris-Shader an/aus über die öffentliche API (auf dem Render-Thread); false, wenn Iris nicht geladen ist. */
    private static boolean shaders(ClientGameTestContext context, boolean on) {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            Object config = api.getMethod("getConfig").invoke(instance);
            java.lang.reflect.Method setzen = Class.forName("net.irisshaders.iris.api.v0.IrisApiConfig")
                    .getMethod("setShadersEnabledAndApply", boolean.class);
            context.runOnClient(client -> {
                try {
                    setzen.invoke(config, on);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw new RuntimeException(e.getCause());
                }
            });
            String pack = context.computeOnClient(client -> {
                try {
                    Object p = api.getMethod("isShaderPackInUse").invoke(instance);
                    return String.valueOf(p);
                } catch (ReflectiveOperationException e) {
                    return "?";
                }
            });
            System.out.println(P + "Iris-Shader " + (on ? "an" : "aus") + " (Shaderpack aktiv: " + pack + ")");
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            System.out.println(P + "Iris nicht da: " + t);
            return false;
        }
    }
}
