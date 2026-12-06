package de.leon.trycity.morph;

import de.leon.trycity.TryCityClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
//? if <26.2 {
import net.minecraft.world.entity.EntityType;
//?} else
/*import net.minecraft.world.entity.EntityTypes;*/
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.io.IOException;
import java.util.List;

/**
 * Ein Frostnacht-Gegner als Verwandlung ({@code /morph wichtel}, {@code /morph weihnachtsmann} …):
 * die eigene Figur in F5 und im Inventar, genau wie die anderen sie sehen (TryusCloudGlobalServer
 * {@code MorphFigur}/{@code FigurHaltung}), nur Bild für Bild statt in Schritten von 2–4 Ticks.
 *
 * <p>Die Figur hat ihre eigenen, fertig gerechneten Animationen ({@link FigurBilder}); vom Spieler
 * kommt nur der Zeitpunkt: idle nach Uhr, walk nach Tempo (im Verhältnis zum Tempo des Gegners in
 * Frostnacht, 0,6–1,8-fach), der Angriff je Schlag, die Spezial-Animation bei Schleichen + F.</p>
 *
 * <p>Wie bei {@link RigLook} ist die Figur ein unsichtbarer Rüstungsständer, an dem die Teile hängen
 * ({@code ArmorStandRendererMixin}). Die Teile sind Papier mit dem {@code item_model} aus dem
 * Server-Pack ({@code frostnacht/<id>_<teil>}) – in Originalgröße; der Server macht dafür den Spieler
 * so groß wie die Figur, Hitbox und Augen kommen also vom Server. Der Ständer selbst wird so groß wie die
 * Figur (Namensschild, Inventar).</p>
 */
final class FigurLook implements MorphLook {

    /** Treffer-Rot wie auf dem Server: Farbe über custom_model_data (tintindex 0 in jeder Fläche). */
    private static final int HURT_TINT = 0xFF6E6E;
    /** Grenzen der Abspiel-Geschwindigkeit von „walk“, wie in Frostnacht. */
    private static final double RATE_MIN = 0.6, RATE_MAX = 1.8;

    /**
     * Alle Gegner – dieselben Angaben wie in TryusCloudGlobalServer {@code MorphFigur}: Angriff je Schlag,
     * Spezial bei Schleichen + F (null = der Angriff), Lauf-Tempo des Gegners in Frostnacht.
     */
    static void registerAll() {
        register("wichtel", "attack", null, 0.23);
        register("wichteldieb", "attack", null, 0.29);
        register("oberwichtel", "attack", "rufen", 0.27);
        register("lebkuchenmann", "attack", null, 0.23);
        register("aufziehmaus", "attack", "aufziehen", 0.30);
        register("zinnsoldat", "attack", "zielen", 0.25);
        register("teddy", "attack", null, 0.19);
        register("springteufel", "attack", "sprung", 0.25);
        register("paeckchen", "hopsen", "zuenden", 0.25);
        register("krampusknecht", "attack", "kette", 0.30);
        register("nussknacker", "attack", "stampfen", 0.26);
        register("rauschgoldengel", null, "heilen", 0.22);
        register("trommelzeppelin", "trommeln", "trommeln", 0.18);
        register("krampus", "attack", "peitsche", 0.28);
        register("blechroboter", "attack", "rakete", 0.22);
        register("weihnachtsmann", "attack", "rufen", 0.20);
    }

    private static void register(String id, @Nullable String angriff, @Nullable String spezial, double tempo) {
        MorphLooks.register("tryus:" + id, new FigurLook(id, angriff, spezial, tempo));
    }

    private final String resource;
    private final @Nullable String angriffName, spezialName;
    /** Blöcke je Sekunde, bei denen „walk“ in seiner eigenen Geschwindigkeit läuft (Frostnacht: tempo · 0,5 je Tick). */
    private final double eigenesTempo;

    private @Nullable FigurBilder figur;
    private boolean broken;
    private FigurBilder.Anim idle, walk;
    /** null = keine. */
    private FigurBilder.Anim angriff, spezial;
    private float[][] pose, scratch;
    private ItemStack[] items, hurtItems;

    private double idleTime, walkTime;
    private float walkWeight;
    /** Sekunden seit Beginn; negativ = läuft nicht. */
    private double angriffTime = -1, spezialTime = -1;
    // Stand vor dem letzten Tick – zum Weiterrechnen zwischen zwei Ticks
    private double idleTimeO, walkTimeO, angriffTimeO = -1, spezialTimeO = -1;
    private float walkWeightO;

    private FigurLook(String id, @Nullable String angriff, @Nullable String spezial, double tempo) {
        this.resource = "/assets/trycity/morph/figuren/" + id + ".json";
        this.angriffName = angriff;
        this.spezialName = spezial;
        this.eigenesTempo = tempo * 0.5 * 20;
    }

    /** Die Figur – beim ersten Gebrauch geladen; ließ sie sich nicht laden, bleibt die Figur leer. */
    private @Nullable FigurBilder figur() {
        if (figur != null || broken) return figur;
        try {
            FigurBilder f = FigurBilder.load(resource);
            idle = f.anim("idle");
            if (idle == null) throw new IllegalArgumentException("keine Animation idle");
            FigurBilder.Anim w = f.anim("walk");
            walk = w != null ? w : idle;
            angriff = f.anim(angriffName);
            FigurBilder.Anim s = f.anim(spezialName);
            spezial = s != null ? s : angriff;
            pose = f.leer();
            scratch = f.leer();
            items = new ItemStack[f.modelle.length];
            hurtItems = new ItemStack[f.modelle.length];
            for (int i = 0; i < items.length; i++) {
                items[i] = model(f.modelle[i], null);
                hurtItems[i] = model(f.modelle[i], HURT_TINT);
            }
            figur = f;
        } catch (IOException | RuntimeException e) {
            broken = true;
            TryCityClient.LOG.warn("[TryCity] Morph-Figur {} nicht geladen: {}", resource, e.toString());
        }
        return figur;
    }

    /** Wie auf dem Server: Papier mit dem Pack-Modell, die Farbe färbt alle Flächen. */
    private static ItemStack model(String modell, @Nullable Integer tint) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.ITEM_MODEL, Identifier.parse(modell));
        if (tint != null) {
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(), List.of(tint)));
        }
        return stack;
    }

    @Override
    public Entity create(ClientLevel level, MorphState state) {
        //? if <26.2 {
        ArmorStand stand = EntityType.ARMOR_STAND.create(level, EntitySpawnReason.LOAD);
        //?} else
        /*ArmorStand stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.LOAD);*/
        if (stand == null) return null;
        stand.setInvisible(true);
        stand.setNoBasePlate(true);
        // So groß wie die Figur, wie beim Zuschauer der Ständer vom Server: Namensschild über dem Kopf,
        // im Inventar passend eingepasst (nimmt die Maße der Figur). Die Teile selbst hängen ungestreckt dran.
        FigurBilder f = figur();
        AttributeInstance scale = stand.getAttribute(Attributes.SCALE);
        if (f != null && scale != null && stand.getBbHeight() > 0.01f) {
            scale.setBaseValue(Mth.clamp(f.hoehe / stand.getBbHeight(), 0.0625, 16.0));
        }
        return stand;
    }

    /** Je Client-Tick weiter – nach dem eigenen Weg, wie der Server es tut. */
    @Override
    public void tick(LocalPlayer player) {
        if (figur() == null) return;
        idleTimeO = idleTime;
        walkTimeO = walkTime;
        walkWeightO = walkWeight;
        angriffTimeO = angriffTime;
        spezialTimeO = spezialTime;

        double seconds = 0.05;
        boolean walks = !player.isPassenger() && !player.getAbilities().flying && !player.isFallFlying() && !player.isSwimming();
        double dx = player.getX() - player.xo, dz = player.getZ() - player.zo;
        double speed = walks ? Math.sqrt(dx * dx + dz * dz) * 20.0 : 0.0;

        idleTime += seconds;
        double moving = speed < MorphRigMotion.STILL_SPEED ? 0 : speed;
        if (moving > 0) walkTime += seconds * Math.max(RATE_MIN, Math.min(RATE_MAX, moving / eigenesTempo));
        float target = (float) Math.min(1.0, moving / MorphRigMotion.FULL_WALK_SPEED);
        walkWeight += (target - walkWeight) * MorphRigMotion.WEIGHT_FOLLOW;
        if (walkWeight < 0.001f) walkWeight = 0f;
        if (angriffTime >= 0) {
            angriffTime += seconds;
            if (angriff == null || angriffTime > angriff.laenge() + MorphRigMotion.ATTACK_OUT) angriffTime = -1;
        }
        if (spezialTime >= 0) {
            spezialTime += seconds;
            if (spezial == null || spezialTime > spezial.laenge() + MorphRigMotion.ATTACK_OUT) spezialTime = -1;
        }
    }

    /** Ein Schlag – neu erst, wenn der alte gut zur Hälfte durch ist; während der Spezial-Animation keiner. */
    @Override
    public void attack() {
        if (figur() == null || angriff == null || spezialTime >= 0) return;
        double neu = Math.min(MorphRigMotion.ATTACK_RESTART, angriff.laenge() * 0.6);
        if (angriffTime < 0 || angriffTime > neu) {
            angriffTime = 0;
            angriffTimeO = 0;
        }
    }

    /** Schleichen + F (vom Server): den Ruf spielt der Server, hier die Spezial-Animation. */
    @Override
    public void special(long millis) {
        if (figur() == null || spezial == null) return;
        spezialTime = 0;
        spezialTimeO = 0;
        angriffTime = -1;
    }

    @Override
    public @Nullable RigParts parts(LocalPlayer player, Entity figure, float partialTick) {
        FigurBilder f = figur();
        if (f == null || player.isInvisible()) return null;
        FigurBilder.pose(idle, lerp(idleTimeO, idleTime, partialTick) * 20, pose);
        float weight = (float) lerp(walkWeightO, walkWeight, partialTick);
        if (weight > 0f) {
            FigurBilder.pose(walk, lerp(walkTimeO, walkTime, partialTick) * 20, scratch);
            FigurBilder.mischen(pose, scratch, weight, pose);
        }
        einmal(angriff, angriffTime, angriffTimeO, partialTick);
        einmal(spezial, spezialTime, spezialTimeO, partialTick);

        boolean hurt = player.hurtTime > 0;
        ItemModelResolver resolver = Minecraft.getInstance().getItemModelResolver();
        ItemStackRenderState[] states = new ItemStackRenderState[pose.length];
        Matrix4f[] transforms = new Matrix4f[pose.length];
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < pose.length; i++) {
            states[i] = new ItemStackRenderState();
            resolver.updateForNonLiving(states[i], hurt ? hurtItems[i] : items[i], ItemDisplayContext.NONE, figure);
            float[] p = pose[i];
            transforms[i] = new Matrix4f().translation(p[0], p[1], p[2]).rotate(q.set(p[3], p[4], p[5], p[6]))
                    .scale(p[7], p[8], p[9]);
        }
        return new RigParts(states, transforms);
    }

    /** Eine einmalige Animation obendrauf: blendet kurz ein und am Ende aus (wie der Schlag bei TrippelT). */
    private void einmal(FigurBilder.Anim anim, double time, double timeO, float partialTick) {
        if (anim == null || time < 0) return;
        double t = timeO < 0 ? time : lerp(timeO, time, partialTick);
        double in = t / MorphRigMotion.ATTACK_IN;
        double out = (anim.laenge() + MorphRigMotion.ATTACK_OUT - t) / MorphRigMotion.ATTACK_OUT;
        float weight = (float) Math.max(0.0, Math.min(1.0, Math.min(in, out)));
        if (weight <= 0f) return;
        FigurBilder.pose(anim, t * 20, scratch);
        FigurBilder.mischen(pose, scratch, weight, pose);
    }

    private static double lerp(double a, double b, float f) {
        return a + (b - a) * f;
    }

    /** Rüstung trüge der unsichtbare Ständer in der Luft – die Modelle bringen alles selbst mit. */
    @Override
    public boolean showsArmor() {
        return false;
    }

    @Override
    public boolean alwaysInvisible() {
        return true;
    }

    @Override
    public boolean mobArm() {
        return false;
    }

    /** Hitbox und Augen vom Server – er macht den Spieler so groß wie die Figur. */
    @Override
    public boolean keepsPlayerSize() {
        return true;
    }
}
