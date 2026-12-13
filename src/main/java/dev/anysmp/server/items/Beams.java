package dev.anysmp.server.items;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Hitscan beam used by Ward Sword, Raycast Bow and Phantom Daggers. Stops at the first solid block. */
public final class Beams {
    private Beams() {}

    public static void fire(ServerPlayerEntity sp, float yawOffset, double length, float damage, ParticleEffect particle, boolean fire) {
        ServerWorld w = (ServerWorld) sp.getEntityWorld();
        Vec3d start = new Vec3d(sp.getX(), sp.getEyeY(), sp.getZ());
        Vec3d dir = Vec3d.fromPolar(sp.getPitch(), sp.getYaw() + yawOffset);
        Vec3d end = start.add(dir.multiply(length));
        BlockHitResult hit = w.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, sp));
        Vec3d stop = hit.getPos();
        double dist = start.distanceTo(stop);
        for (double d = 1; d < dist; d += 0.6) {
            Vec3d p = start.add(dir.multiply(d));
            w.spawnParticles(particle, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        for (double d = 1; d < dist; d += 1) {
            Vec3d p = start.add(dir.multiply(d));
            for (Entity e : w.getOtherEntities(sp, Box.of(p, 1.6, 1.6, 1.6), x -> x instanceof LivingEntity && x.isAlive())) {
                ((LivingEntity) e).damage(w, w.getDamageSources().playerAttack(sp), damage);
                if (fire) e.setOnFireFor(5);
            }
        }
    }
}
