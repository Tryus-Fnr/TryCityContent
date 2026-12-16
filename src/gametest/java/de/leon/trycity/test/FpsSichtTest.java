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
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /settings → FPS (SMPGlobal {@code settings/fps}) im echten Client am lokalen Test-Netzwerk ({@code -Pnur=fpssicht},
 * Leon 16.12.2026: „zeig mir dann auch vergleich bilder mit setting an und aus“).
 *
 * <p>Der Ablauf gehört zu {@code SMPGlobal/tools/fps_client_test/fps_client_test.py}: Der Client meldet
 * „FPS-SICHT: WARTE &lt;schritt&gt;“, das Skript tut auf SMP-1 per Konsole, was der Schritt braucht (Szene bauen,
 * Hörplatz, Tiere töten …) und legt dann {@code fps_sicht/<schritt>.ok} in den Run-Ordner.</p>
 *
 * <p>Je Zustand: Einstellungen über denselben Klick wie die Knöpfe im Dialog ({a:"set:key:wert"} an
 * smpglobal:settings, das key-Attribut der Vorlage), dann zählen, was beim Client ankommt (Wesen je Art, Wesen mit
 * Trank-Wirbel, Ton-Pakete je Mob über 8 s, Todeswolken = Wesen-Ereignis 60 – gezählt in der Netty-Leitung vor dem
 * packet_handler, die Sound-Engine läuft im Selbsttest nicht), Bild und für „alles an/alles sparsam“ Bildzeit und
 * GPU-Zeit. Ausgabe: Zeilen „FPS-SICHT:“, Fehler als
 * „FPS-SICHT: FEHL …“.</p>
 */
public class FpsSichtTest implements FabricClientGameTest {

    private static final String P = "FPS-SICHT: ";
    private static final Identifier SETTINGS = Identifier.parse("smpglobal:settings");
    private static final String[] KEYS = {"fps_dorfbewohner", "fps_tiere", "fps_monster", "fps_mob_toene", "fps_items",
            "fps_trank_wirbel", "fps_todeswolken"};
    private static final Map<String, Integer> TOENE = new ConcurrentHashMap<>();
    private static final Map<String, Integer> STAND = new LinkedHashMap<>();
    private static volatile boolean hoeren;
    private static int fehler;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"fpssicht".equals(System.getProperty("trycity.test"))) return;
        String adresse = System.getenv().getOrDefault("TRYCITY_SERVER", "192.168.178.179:25565");
        for (String k : KEYS) STAND.put(k, -1);
        packs(context);
        context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
        context.waitTicks(20);

        context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(adresse),
                new ServerData("TryCity lokal", adresse, ServerData.Type.OTHER), false, null));
        context.waitFor(client -> client.level != null && client.player != null, 20 * 180);
        System.out.println(P + "verbunden als " + context.computeOnClient(client -> client.player.getName().getString()));
        context.waitTicks(20 * 10);
        context.runOnClient(client -> client.setScreen(null));

        // Auf SMP-1 wie jeder Spieler: /rtp → Oberwelt (der Proxy lässt nur mit Token auf die SMP-Server),
        // dann baut das Skript die Szene und stellt uns auf den Aussichtspunkt
        aufsSmp(context);
        warte(context, "smp");
        context.waitFor(client -> client.player != null && client.player.getY() > 255 && client.screen == null, 20 * 60);
        context.waitTicks(20 * 4);
        System.out.println(P + "Ort " + context.computeOnClient(client -> client.player.blockPosition().toShortString())
                + ", Fenster " + context.computeOnClient(client -> client.getWindow().getWidth() + "x" + client.getWindow().getHeight()));
        context.runOnClient(client -> {
            IrisOutlineTest.hideGui(client, true);
            lauscher(client);
        });
        if ("1".equals(System.getenv("TRYCITY_FPS_LAST"))) {
            last(context);
            ende(context);
            return;
        }

        // ── Grundzustand: alles wie Vanilla ──
        setze(context, Map.of("fps_dorfbewohner", 0, "fps_tiere", 0, "fps_monster", 0, "fps_mob_toene", 0, "fps_items", 0,
                "fps_trank_wirbel", 0, "fps_todeswolken", 0));
        Map<String, Integer> an = zustand(context, "0_alles_an", false);
        double[] fpsAn = messe(context, "alles an");
        pruef(an.getOrDefault("villager", 0) >= 30, "Grundzustand: Dorfbewohner da (" + an + ")");
        pruef(an.getOrDefault("~wirbel", 0) >= 60, "Grundzustand: Trank-Wirbel an den Mobs");

        // ── Eine Zeile nach der anderen ──
        setze(context, Map.of("fps_dorfbewohner", 1));
        Map<String, Integer> s = zustand(context, "1_dorf_wenige", false);
        pruef(between(s.getOrDefault("villager", 0), 6, 20), "Dorfbewohner Wenige: etwa ein Viertel von 40");
        pruef(s.getOrDefault("cow", 0).equals(an.getOrDefault("cow", 0)), "Dorfbewohner Wenige: Tiere unverändert");
        setze(context, Map.of("fps_dorfbewohner", 2));
        s = zustand(context, "2_dorf_keine", false);
        pruef(s.getOrDefault("villager", 0) == 0, "Dorfbewohner Keine: keiner mehr da");
        setze(context, Map.of("fps_dorfbewohner", 0));

        setze(context, Map.of("fps_tiere", 1));
        s = zustand(context, "3_tiere_wenige", false);
        int tiere = tiere(s), tiereAn = tiere(an);
        pruef(tiere < tiereAn / 2 && tiere >= 6, "Tiere Wenige: " + tiere + " von " + tiereAn);
        setze(context, Map.of("fps_tiere", 2));
        s = zustand(context, "4_tiere_keine", false);
        pruef(tiere(s) == 0, "Tiere Keine: keins mehr da");
        setze(context, Map.of("fps_tiere", 0));

        setze(context, Map.of("fps_monster", 1));
        s = zustand(context, "5_monster_wenige", false);
        int monster = monster(s), monsterAn = monster(an);
        pruef(monster < monsterAn / 2 && monster >= 5, "Monster Wenige: " + monster + " von " + monsterAn);
        setze(context, Map.of("fps_monster", 2));
        s = zustand(context, "6_monster_keine", false);
        pruef(monster(s) == 0, "Monster Keine: keins mehr da");
        setze(context, Map.of("fps_monster", 0));

        int itemsVorher = s.getOrDefault("item", 0);
        setze(context, Map.of("fps_items", 1));
        s = zustand(context, "7_items_wenige", false);
        pruef(s.getOrDefault("item", 0) < itemsVorher / 2 && s.getOrDefault("item", 0) >= Math.min(4, itemsVorher),
                "Items Wenige: " + s.getOrDefault("item", 0) + " von " + itemsVorher);
        // Hingehen: was nah liegt, ist gleich da (Nah-Prüfung alle 4 Ticks, nicht erst beim Abgleich).
        // Verglichen wird am selben Platz mit „Alle“ – Items verschmelzen mit der Zeit, die Zahl von vorhin stimmt nicht mehr.
        warte(context, "itemplatz");
        int[] verlauf = new int[31];
        for (int i = 0; i < verlauf.length; i++) {
            verlauf[i] = context.computeOnClient(client -> wesen(client).getOrDefault("item", 0));
            context.waitTicks(2);
        }
        bild(context, "fps_7b_items_nah");
        setze(context, Map.of("fps_items", 0));
        context.waitTicks(40);
        int itemsDa = context.computeOnClient(client -> wesen(client).getOrDefault("item", 0));
        // Bis wann waren mindestens so viele da wie bei „Alle“? (Danach können noch welche verschmelzen.)
        int bisDa = -1;
        for (int i = 0; i < verlauf.length && bisDa < 0; i++) if (verlauf[i] >= itemsDa) bisDa = i * 2;
        System.out.println(P + "ZUSTAND 7b_items_nah alle " + itemsDa + " da nach " + bisDa + " Ticks, Verlauf je 2 Ticks "
                + java.util.Arrays.toString(verlauf));
        pruef(bisDa >= 0 && bisDa <= 20, "Items Wenige, hingehen: alle " + itemsDa + " da nach " + bisDa + " Ticks");
        warte(context, "aussicht");
        context.waitTicks(40);
        setze(context, Map.of("fps_items", 0));

        setze(context, Map.of("fps_trank_wirbel", 1));
        s = zustand(context, "8_wirbel_aus", false);
        pruef(s.getOrDefault("~wirbel", 0) == 0, "Trank-Wirbel aus: kein Mob hat noch Wirbel-Partikel (" + s.getOrDefault("~wirbel", 0) + ")");
        pruef(s.getOrDefault("villager", 0).equals(an.getOrDefault("villager", 0)), "Trank-Wirbel aus: Mobs selbst bleiben");
        setze(context, Map.of("fps_trank_wirbel", 0));
        s = zustand(context, "9_wirbel_wieder_an", false);
        pruef(s.getOrDefault("~wirbel", 0) >= an.getOrDefault("~wirbel", 0) - 5, "Trank-Wirbel wieder an: Wirbel zurück ("
                + s.getOrDefault("~wirbel", 0) + ")");

        // ── Alles sparsam ──
        setze(context, Map.of("fps_dorfbewohner", 1, "fps_tiere", 1, "fps_monster", 2, "fps_items", 1, "fps_trank_wirbel", 1));
        zustand(context, "11_alles_sparsam", false);
        double[] fpsSparsam = messe(context, "alles sparsam");

        // ── Zurück auf Alle: alles wieder da, auch die Wirbel ──
        setze(context, Map.of("fps_dorfbewohner", 0, "fps_tiere", 0, "fps_monster", 0, "fps_items", 0, "fps_trank_wirbel", 0));
        s = zustand(context, "12_wieder_alles", false);
        pruef(s.getOrDefault("villager", 0).equals(an.getOrDefault("villager", 0)) && tiere(s) == tiereAn
                && monster(s) >= monsterAn - 2 && s.getOrDefault("item", 0) >= itemsVorher - 5
                && s.getOrDefault("~wirbel", 0) >= an.getOrDefault("~wirbel", 0) - 8,
                "Zurück auf Alle: alles wieder da (" + s + ")");

        // ── Mob-Töne am Hörplatz zwischen den Pferchen (Mob-Laute reichen nur 16 Blöcke) ──
        warte(context, "hoerplatz");
        context.waitTicks(40);
        Map<String, Integer> h0 = zustand(context, "15_hoeren_alle", true);
        pruef(ton(h0, "villager") >= 5 && tierTon(h0) >= 5, "Hörplatz, alles auf Alle: Dorfbewohner (" + ton(h0, "villager")
                + ") und Tiere (" + tierTon(h0) + ") zu hören");
        setze(context, Map.of("fps_tiere", 2));
        Map<String, Integer> h = zustand(context, "16_hoeren_tiere_keine", true);
        int tierAlle = h.entrySet().stream().filter(e -> e.getKey().matches("~ton:(cow|sheep|pig|chicken).*"))
                .mapToInt(Map.Entry::getValue).sum();
        pruef(tiere(h) == 0 && tierAlle == 0, "Tiere Keine, Mob-Töne Alle: ausgeblendete Tiere sind still, auch Spielarten ("
                + tierAlle + ")");
        pruef(ton(h, "villager") >= 5, "Tiere Keine: Dorfbewohner weiter zu hören (" + ton(h, "villager") + ")");
        setze(context, Map.of("fps_tiere", 0, "fps_mob_toene", 1));
        h = zustand(context, "17_hoeren_wenige", true);
        pruef(ton(h, "villager") > 0 && ton(h, "villager") < ton(h0, "villager") * 0.6, "Mob-Töne Wenige: Dorfbewohner "
                + ton(h, "villager") + " statt " + ton(h0, "villager"));
        pruef(h.getOrDefault("villager", 0).equals(an.getOrDefault("villager", 0)), "Mob-Töne Wenige: alle bleiben sichtbar");
        setze(context, Map.of("fps_mob_toene", 2));
        h = zustand(context, "18_hoeren_keine", true);
        int mobToene = h.entrySet().stream().filter(e -> e.getKey().startsWith("~ton:") && !e.getKey().equals("~ton:creeper"))
                .mapToInt(Map.Entry::getValue).sum();
        pruef(mobToene == 0, "Mob-Töne Keine: keine Mob-Töne mehr (" + mobToene + ")");
        pruef(h.getOrDefault("villager", 0).equals(an.getOrDefault("villager", 0)), "Mob-Töne Keine: Mobs bleiben sichtbar");
        setze(context, Map.of("fps_mob_toene", 0));
        warte(context, "aussicht");
        context.waitTicks(40);

        // ── Todeswolken: Tiere sterben lassen, an und aus ──
        int wolkeAn = tod(context, "13_tod_wolken_an");
        pruef(wolkeAn >= 40, "Todeswolken an: " + wolkeAn + " Wolken-Ereignisse");
        warte(context, "tiere_neu");
        context.waitTicks(60);
        setze(context, Map.of("fps_todeswolken", 1));
        int wolkeAus = tod(context, "14_tod_wolken_aus");
        pruef(wolkeAus == 0, "Todeswolken aus: " + wolkeAus + " Wolken-Ereignisse (an: " + wolkeAn + ")");
        setze(context, Map.of("fps_todeswolken", 0));

        System.out.printf(Locale.ROOT, "%sBildzeit alles an:      CPU %6.2f ms  GPU %6.2f ms%n", P, fpsAn[0], fpsAn[1]);
        System.out.printf(Locale.ROOT, "%sBildzeit alles sparsam: CPU %6.2f ms  GPU %6.2f ms%n", P, fpsSparsam[0], fpsSparsam[1]);
        ende(context);
    }

    /** Ergebnis, Szene wieder weg (solange die Chunks durch uns geladen sind), raus. */
    private static void ende(ClientGameTestContext context) {
        System.out.println(P + "ERGEBNIS " + (fehler == 0 ? "alles gut" : fehler + " Fehler"));
        warte(context, "aufraeumen");
        context.runOnClient(client -> client.disconnectFromWorld(Component.literal("FPS-Sicht-Test fertig")));
        context.waitFor(client -> client.level == null, 20 * 30);
        context.runOnClient(client -> client.setScreen(new TitleScreen()));
        context.waitTicks(5);
    }

    /**
     * Last ({@code TRYCITY_FPS_LAST=1}): 4096 Schwerter auf einem Fleck mitten zwischen den Tieren – ein Chunk wie der
     * Sammelpunkt einer schnellen Farm (Schwerter verschmelzen nicht). Der Server misst je 30 s, was jede Stelle kostet;
     * das Skript holt dazu „mspt“ ins Log.
     */
    private static void last(ClientGameTestContext context) {
        setze(context, Map.of("fps_dorfbewohner", 0, "fps_tiere", 0, "fps_monster", 0, "fps_mob_toene", 0, "fps_items", 1,
                "fps_trank_wirbel", 0, "fps_todeswolken", 0));
        warte(context, "mspt");
        // Der Haufen entsteht, während „Wenige“ an ist: jedes neue Item geht durch die Entscheidung beim Spawnen
        warte(context, "last");
        int wenige = zustand(context, "20_last_wenige", false).getOrDefault("item", 0);
        double[] fpsWenige = messe(context, "Last Wenige");
        setze(context, Map.of("fps_items", 0));
        int alle = zustand(context, "21_last_alle", false).getOrDefault("item", 0);
        double[] fpsAlle = messe(context, "Last Alle");
        pruef(alle >= 4096, "Last, Alle: der ganze Haufen da (" + alle + " Items)");
        pruef(wenige > alle * 0.15 && wenige < alle * 0.35, "Last, Wenige beim Entstehen: " + wenige + " von " + alle);
        setze(context, Map.of("fps_items", 1));
        int wieder = zustand(context, "22_last_wieder_wenige", false).getOrDefault("item", 0);
        pruef(wieder > alle * 0.15 && wieder < alle * 0.35, "Last, wieder Wenige: " + wieder + " von " + alle);
        warte(context, "mspt");

        // Eine volle Messzeile lang am Hörplatz: der Haufen 8,5 Blöcke weg, die Tiere rufen daneben
        setze(context, Map.of("fps_mob_toene", 1, "fps_trank_wirbel", 1));
        warte(context, "hoerplatz");
        context.waitTicks(20 * 65);
        warte(context, "mspt");
        warte(context, "last_weg");
        context.waitTicks(20 * 35);
        setze(context, Map.of("fps_mob_toene", 0, "fps_items", 0, "fps_trank_wirbel", 0));
        warte(context, "aussicht");
        System.out.printf(Locale.ROOT, "%sBildzeit Last Alle:   CPU %6.2f ms  GPU %6.2f ms%n", P, fpsAlle[0], fpsAlle[1]);
        System.out.printf(Locale.ROOT, "%sBildzeit Last Wenige: CPU %6.2f ms  GPU %6.2f ms%n", P, fpsWenige[0], fpsWenige[1]);
    }

    // ── Ablauf mit dem Skript ───────────────────────────────────────────────────────────────────────────────

    /** Meldet einen Schritt und wartet, bis das Skript ihn erledigt hat (Datei fps_sicht/&lt;schritt&gt;.ok). */
    private static void warte(ClientGameTestContext context, String schritt) {
        Path ok = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("fps_sicht").resolve(schritt + ".ok"));
        try {
            Files.deleteIfExists(ok);
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        System.out.println(P + "WARTE " + schritt);
        context.waitFor(client -> Files.exists(ok), 20 * 300);
        System.out.println(P + "weiter nach " + schritt);
    }

    /**
     * /rtp in der Lobby, Klick auf „Oberwelt“ (Slot 10, linke Spalte), warten bis wir woanders sind. Der Wechsel ist
     * nahtlos (BungeeCordTryCity): der Client behält seine Welt, nur die Position springt weit weg.
     */
    private static void aufsSmp(ClientGameTestContext context) {
        for (int versuch = 1; versuch <= 4; versuch++) {
            net.minecraft.world.phys.Vec3 start = context.computeOnClient(client -> client.player.position());
            context.runOnClient(client -> client.player.connection.sendCommand("rtp"));
            context.waitFor(client -> client.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>, 20 * 10);
            context.waitTicks(10);
            context.runOnClient(client -> client.gameMode.handleContainerInput(client.player.containerMenu.containerId, 10, 0,
                    net.minecraft.world.inventory.ContainerInput.PICKUP, client.player));
            System.out.println(P + "/rtp → Oberwelt geklickt (Versuch " + versuch + ")");
            boolean weg = false;
            for (int i = 0; i < 20 * 60 && !weg; i += 10) {
                context.waitTicks(10);
                weg = context.computeOnClient(client -> client.player != null && client.player.position().distanceTo(start) > 500);
            }
            context.waitTicks(20 * 5);
            context.runOnClient(client -> client.setScreen(null));
            System.out.println(P + "nach /rtp: " + context.computeOnClient(client -> client.player.blockPosition().toShortString())
                    + (weg ? " (angekommen)" : " (noch in der Lobby)"));
            if (weg) return;
            context.waitTicks(20 * 32);   // /rtp-Abklingzeit 30 s
        }
        throw new AssertionError("per /rtp nicht auf einen SMP-Server gekommen");
    }

    /** Stellt Einstellungen über den Dialog um: /settings, Bereich FPS, je Zeile der Klick auf den Wert, schließen. */
    private static void setze(ClientGameTestContext context, Map<String, Integer> neu) {
        List<String> klicks = new ArrayList<>();
        for (String k : KEYS) {
            Integer v = neu.get(k);
            if (v != null && !v.equals(STAND.get(k))) klicks.add("set:" + k + ":" + v);
        }
        if (klicks.isEmpty()) return;
        context.runOnClient(client -> client.player.connection.sendCommand("settings"));
        context.waitFor(client -> client.screen instanceof DialogScreen, 20 * 10);
        context.waitTicks(4);
        klick(context, "area:fps");
        for (String k : klicks) klick(context, k);
        klick(context, "close");
        context.runOnClient(client -> client.setScreen(null));
        for (String k : klicks) {
            String[] t = k.split(":");
            STAND.put(t[1], Integer.parseInt(t[2]));
        }
        System.out.println(P + "eingestellt " + klicks);
    }

    private static void klick(ClientGameTestContext context, String aktion) {
        context.runOnClient(client -> {
            CompoundTag tag = new CompoundTag();
            tag.putString("a", aktion);
            client.player.connection.send(new ServerboundCustomClickActionPacket(SETTINGS, Optional.of(tag)));
        });
        // der Server nimmt höchstens einen Klick je 100 ms an und zeichnet den Dialog neu
        context.waitTicks(6);
    }

    // ── Zählen ──────────────────────────────────────────────────────────────────────────────────────────────

    /** Zählt in der Netty-Leitung des Clients, was an Tönen und Todeswolken ankommt (vor dem packet_handler). */
    private static void lauscher(Minecraft client) {
        try {
            var f = net.minecraft.network.Connection.class.getDeclaredField("channel");
            f.setAccessible(true);
            net.minecraft.network.Connection conn = client.getConnection().getConnection();
            io.netty.channel.Channel ch = (io.netty.channel.Channel) f.get(conn);
            if (ch.pipeline().get("fps_sicht_zaehler") != null) return;
            String vor = ch.pipeline().context(conn).name();
            ch.pipeline().addBefore(vor, "fps_sicht_zaehler", new io.netty.channel.ChannelInboundHandlerAdapter() {
                @Override
                public void channelRead(io.netty.channel.ChannelHandlerContext ctx, Object msg) throws Exception {
                    if (hoeren) zaehle(msg);
                    super.channelRead(ctx, msg);
                }
            });
            System.out.println(P + "Zähler vor " + vor + " eingehängt");
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static void zaehle(Object msg) {
        if (msg instanceof net.minecraft.network.protocol.BundlePacket<?> b) {
            for (Object p : b.subPackets()) zaehle(p);
            return;
        }
        String pfad = null;
        if (msg instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket p) {
            pfad = p.getSound().value().location().getPath();
        } else if (msg instanceof net.minecraft.network.protocol.game.ClientboundSoundEntityPacket p) {
            pfad = p.getSound().value().location().getPath();
        } else if (msg instanceof net.minecraft.network.protocol.game.ClientboundEntityEventPacket p && p.getEventId() == 60) {
            TOENE.merge("~wolken", 1, Integer::sum);
            return;
        }
        if (pfad == null || !pfad.startsWith("entity.")) return;
        String[] t = pfad.split("\\.");
        if (t.length < 2 || t[1].equals("player") || t[1].equals("item") || t[1].equals("experience_orb")) return;
        TOENE.merge("~ton:" + t[1], 1, Integer::sum);
    }

    /** Wartet auf den Sichtabgleich (alle 40 Ticks), zählt, macht ein Bild; mit Tönen 8 s zuhören. */
    private static Map<String, Integer> zustand(ClientGameTestContext context, String name, boolean toene) {
        context.waitTicks(80);
        Map<String, Integer> n = context.computeOnClient(FpsSichtTest::wesen);
        bild(context, "fps_" + name);
        if (toene) {
            TOENE.clear();
            hoeren = true;
            context.waitTicks(20 * 10);
            hoeren = false;
            n.putAll(new TreeMap<>(TOENE));
        }
        System.out.println(P + "ZUSTAND " + name + " " + n);
        return n;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Integer> wesen(Minecraft client) {
        Map<String, Integer> n = new TreeMap<>();
        EntityDataAccessor<List<?>> wirbel;
        try {
            var f = LivingEntity.class.getDeclaredField("DATA_EFFECT_PARTICLES");
            f.setAccessible(true);
            wirbel = (EntityDataAccessor<List<?>>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        int mitWirbel = 0;
        for (Entity e : client.level.entitiesForRendering()) {
            if (e instanceof Player || e.getY() < 249 || e.getY() > 262) continue;
            n.merge(e.getType().toShortString(), 1, Integer::sum);
            if (e instanceof LivingEntity l && !l.getEntityData().get(wirbel).isEmpty()) mitWirbel++;
        }
        n.put("~wirbel", mitWirbel);
        return n;
    }

    private static int ton(Map<String, Integer> n, String mob) {
        return n.getOrDefault("~ton:" + mob, 0);
    }

    private static int tierTon(Map<String, Integer> n) {
        return ton(n, "cow") + ton(n, "sheep") + ton(n, "pig") + ton(n, "chicken");
    }

    private static int tiere(Map<String, Integer> n) {
        return n.getOrDefault("cow", 0) + n.getOrDefault("sheep", 0) + n.getOrDefault("pig", 0) + n.getOrDefault("chicken", 0);
    }

    private static int monster(Map<String, Integer> n) {
        return n.getOrDefault("creeper", 0) + n.getOrDefault("husk", 0) + n.getOrDefault("spider", 0) + n.getOrDefault("witch", 0)
                + n.getOrDefault("cave_spider", 0);
    }

    /** Das Skript tötet die Tiere; Wolken-Ereignisse (60) zählen, Bild sobald sie weg sind. */
    private static int tod(ClientGameTestContext context, String name) {
        int vorher = context.computeOnClient(client -> tiere(wesen(client)));
        TOENE.clear();
        hoeren = true;
        warte(context, "tod");
        for (int i = 0; i < 20 * 20 && context.computeOnClient(client -> tiere(wesen(client))) > 2; i += 2) {
            context.waitTicks(2);
        }
        context.waitTicks(1);
        bild(context, "fps_" + name);
        int partikel = context.computeOnClient(FpsSichtTest::partikel);
        context.waitTicks(40);
        hoeren = false;
        int wolken = TOENE.getOrDefault("~wolken", 0);
        System.out.println(P + "ZUSTAND " + name + " Tiere vorher " + vorher + ", Wolken-Ereignisse " + wolken
                + ", Partikel beim Bild " + partikel);
        return wolken;
    }

    private static int partikel(Minecraft client) {
        try {
            return Integer.parseInt(client.particleEngine.countParticles().trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ── Hilfen ──────────────────────────────────────────────────────────────────────────────────────────────

    private static boolean between(int v, int a, int b) {
        return v >= a && v <= b;
    }

    private static void pruef(boolean ok, String was) {
        if (ok) {
            System.out.println(P + "OK   " + was);
        } else {
            fehler++;
            System.out.println(P + "FEHL " + was);
        }
    }

    private static void bild(ClientGameTestContext context, String n) {
        context.computeOnClient(client -> new java.io.File(client.gameDirectory, "screenshots/" + n + ".png")).delete();
        context.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, n + ".png",
                de.leon.trycity.compat.Mc.mainTarget(), 1, message -> {}));
        context.waitTicks(2);
        System.out.println(P + "Bild screenshots/" + n + ".png");
    }

    /** 20 Bilder Vorlauf, dann Median aus 80 (wie CupMenueTest). */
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
        System.out.printf(Locale.ROOT, "%s%-20s CPU %6.2f ms  GPU %6.2f ms%n", P, was, r[0], r[1]);
        return r;
    }

    /** Nur das lokale Tryus-Pack (Kopie aus .minecraft, prepareIrisTest). */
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
}
