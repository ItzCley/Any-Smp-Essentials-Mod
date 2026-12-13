package dev.anysmp.server.orbital;

import dev.anysmp.server.bot.BotManager;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.projectile.WitherSkullEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Orbital strikes as in Unstable SMP: the rod is cast, reeled in with a second click (rod breaks),
 * and the strike lands a short delay later at the hook. Nuke = layered disc of TNT, Stab = TNT column to bedrock.
 */
public final class StrikeManager {
    public static final int DELAY_TICKS = 10; // 0.5 s as documented for the real cannon
    private static final int NUKE_RINGS = 12, NUKE_FUSE = 45; // 12 rings, ~500 TNT, all spawned on the same tick
    private static final double NUKE_RING_GAP = 2.0, NUKE_DOT_GAP = 2.0;

    private record Pending(ServerWorld world, Vec3d pos, RodType type, int[] left, String owner) {}
    private static final List<Pending> PENDING = new ArrayList<>();

    // ripple pattern: concentric rings of dots, dropped one ring after another from the centre outwards
    private static final int RINGS = 8, RING_GAP = 3, DROP_HEIGHT = 28;
    private static final class Ripple {
        final ServerWorld world; final Vec3d at; final boolean pearls; final String owner; int age;
        Ripple(ServerWorld world, Vec3d at, boolean pearls, String owner) { this.world = world; this.at = at; this.pearls = pearls; this.owner = owner; }
    }
    private static final List<Ripple> RIPPLES = new ArrayList<>();

    private StrikeManager() {}

    public static void schedule(ServerWorld w, Vec3d pos, RodType type, int delay) { schedule(w, pos, type, delay, null); }

    /** {@code owner} is the player who used the rod: the Null Ender Pearl Cannon's Nulls are on his side. */
    public static void schedule(ServerWorld w, Vec3d pos, RodType type, int delay, String owner) {
        PENDING.add(new Pending(w, pos, type, new int[]{delay}, owner));
        w.playSound(null, BlockPos.ofFloored(pos), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.HOSTILE, 4f, 0.6f);
        beam(w, pos);
    }

    public static void tick() {
        RIPPLES.removeIf(StrikeManager::tickRipple);
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (--p.left()[0] > 0) continue;
            it.remove();
            switch (p.type()) {
                case NUKE -> nuke(p.world(), p.pos());
                case NULL_PEARL_CANNON -> RIPPLES.add(new Ripple(p.world(), p.pos(), true, p.owner()));
                case STAB -> stab(p.world(), p.pos());
                case RAILGUN -> railgun(p.world(), p.pos());
                case WITHER -> wither(p.world(), p.pos());
                default -> {}
            }
        }
    }

    private static void beam(ServerWorld w, Vec3d pos) {
        for (int h = 0; h < 120; h += 2)
            w.spawnParticles(ParticleTypes.END_ROD, pos.x, pos.y + h, pos.z, 2, 0.08, 0, 0.08, 0.0);
    }

    private static void tnt(ServerWorld w, double x, double y, double z, int fuse) {
        TntEntity t = new TntEntity(w, x, y, z, null);
        t.setFuse(fuse);
        w.spawnEntity(t);
    }

    /** One ring every few ticks. TNT for the Nuke, ender pearls for the Null Ender Pearl Cannon. */
    private static boolean tickRipple(Ripple r) {
        if (r.age % RING_GAP == 0) {
            int ring = r.age / RING_GAP;
            if (ring >= RINGS) return true;
            double rad = 3.0 * (ring + 1);
            int n = (int) (rad * 2);
            double offset = ring * 0.37; // each ring is turned a little, like the picture
            // the Null Ender Pearl Cannon: every second pearl in every ring carries a Null (about 108 in all), it appears where that pearl lands
            for (int i = 0; i < n; i++) {
                double a = offset + Math.PI * 2 * i / n;
                double x = r.at.x + Math.cos(a) * rad, z = r.at.z + Math.sin(a) * rad;
                r.world.spawnParticles(ParticleTypes.END_ROD, x, r.at.y + 0.3, z, 1, 0, 0, 0, 0);
                if (r.pearls) {
                    pearl(r.world, x, r.at.y + DROP_HEIGHT, z);
                    if (r.owner != null && i % 2 == 0) BotManager.summonFromPearl(r.world, new Vec3d(x, r.at.y, z), r.owner, 16 + i % 6);
                }
                else tnt(r.world, x, r.at.y + DROP_HEIGHT, z, 45);
            }
        }
        r.age++;
        return false;
    }

    /** One arrow from far above the hook, extremely fast and with huge damage. */
    private static void railgun(ServerWorld w, Vec3d c) {
        Entity e = EntityType.ARROW.create(w, SpawnReason.TRIGGERED);
        if (!(e instanceof PersistentProjectileEntity arrow)) return;
        arrow.refreshPositionAndAngles(c.x, c.y + 70, c.z, 0, 90);
        arrow.setVelocity(0, -7.0, 0);
        arrow.setDamage(1000);
        arrow.setCritical(true);
        arrow.pickupType = PersistentProjectileEntity.PickupPermission.DISALLOWED;
        w.spawnEntity(arrow);
        w.playSound(null, BlockPos.ofFloored(c), SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.HOSTILE, 4f, 1.6f);
    }

    private static void pearl(ServerWorld w, double x, double y, double z) {
        Entity e = EntityType.ENDER_PEARL.create(w, SpawnReason.TRIGGERED);
        if (e == null) return;
        e.refreshPositionAndAngles(x, y, z, 0, 0);
        e.setVelocity(0, -1.5, 0);
        w.spawnEntity(e); // no owner, so it teleports nobody
    }

    /**
     * The Orbital TNT Cannon pattern: concentric rings of TNT seen from above, each ring turned a little so the
     * dots form spiral arms. Every TNT is spawned on the same tick, at the same height, with the same fuse, so
     * the whole pattern detonates in one blast.
     */
    private static void nuke(ServerWorld w, Vec3d c) {
        tnt(w, c.x, c.y + DROP_HEIGHT, c.z, NUKE_FUSE); // the centre dot
        for (int ring = 1; ring <= NUKE_RINGS; ring++) {
            double rad = NUKE_RING_GAP * ring;
            int n = (int) Math.round(Math.PI * 2 * rad / NUKE_DOT_GAP);
            double offset = ring * 0.37;
            for (int i = 0; i < n; i++) {
                double a = offset + Math.PI * 2 * i / n;
                double x = c.x + Math.cos(a) * rad, z = c.z + Math.sin(a) * rad;
                w.spawnParticles(ParticleTypes.END_ROD, x, c.y + 0.3, z, 1, 0, 0, 0, 0); // the dots on the ground
                tnt(w, x, c.y + DROP_HEIGHT, z, NUKE_FUSE);
            }
        }
        w.playSound(null, BlockPos.ofFloored(c), SoundEvents.ENTITY_TNT_PRIMED, SoundCategory.HOSTILE, 4f, 0.6f);
    }

    private static void stab(ServerWorld w, Vec3d c) {
        int top = (int) c.y + 2, bottom = w.getBottomY() + 1;
        for (int y = top; y >= bottom; y--)
            tnt(w, c.x, y, c.z, 1 + (top - y) / 12); // cascades downward
    }

    private static void wither(ServerWorld w, Vec3d c) {
        for (int i = 0; i < 40; i++) {
            double a = w.random.nextDouble() * Math.PI * 2, r = Math.sqrt(w.random.nextDouble()) * 8;
            Entity e = EntityType.WITHER_SKULL.create(w, SpawnReason.TRIGGERED);
            if (e == null) continue;
            e.refreshPositionAndAngles(c.x + Math.cos(a) * r, c.y + 45 + w.random.nextInt(10), c.z + Math.sin(a) * r, 0, 0);
            e.setVelocity(0, -2.0, 0);
            if (e instanceof WitherSkullEntity s) s.setCharged(true);
            w.spawnEntity(e);
        }
    }
}
