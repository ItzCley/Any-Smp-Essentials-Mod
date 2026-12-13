package dev.anysmp.server.items;

import dev.anysmp.server.AnySmpServer;
import dev.anysmp.server.bot.BotManager;
import net.minecraft.util.math.Vec3d;
import dev.anysmp.server.strength.StrengthManager;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;

import java.util.*;

/** Right-click abilities. Strength items require the "strength_smp" feature, Null Horn requires "unstable_smp". */
public final class AbilityEvents {
    private AbilityEvents() {}

    private static final class Ward { int tick; double x, z; Ward(double x, double z) { this.x = x; this.z = z; } }
    private static final Map<UUID, Ward> WARDS = new HashMap<>();
    private static final int CHARGE_TICKS = 60;

    private static double cfg(String key, double def) { return AnySmpServer.CONFIG.getSetting("strength_smp", key, def); }
    private static boolean on(String feature) { return AnySmpServer.CONFIG.isFeatureEnabled(feature); }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(AbilityEvents::tick);

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClient() || !(player instanceof ServerPlayerEntity sp) || !(world instanceof ServerWorld sw)) return ActionResult.PASS;
            ItemStack stack = player.getStackInHand(hand);
            AbilityItem item = AbilityItem.of(stack);
            if (item == null || item == AbilityItem.TOTEM_OF_NULL) return ActionResult.PASS; // the totem is passive
            boolean unstable = item == AbilityItem.NULL_HORN;
            if (!on(unstable ? "unstable_smp" : "strength_smp")) return ActionResult.PASS;
            if (sp.getItemCooldownManager().isCoolingDown(stack)) return ActionResult.FAIL;

            switch (item) {
                case WARD_SWORD -> {
                    if (WARDS.containsKey(sp.getUuid())) return ActionResult.FAIL;
                    sp.requestTeleport(sp.getX(), sp.getY() + cfg("ward_blocks_up", 5.5), sp.getZ());
                    sp.setNoGravity(true);
                    WARDS.put(sp.getUuid(), new Ward(sp.getX(), sp.getZ()));
                    sp.sendMessage(Text.literal("Charging..."), true);
                }
                case BEAM_BOW -> {
                    Beams.fire(sp, 0, 80, 8f, ParticleTypes.END_ROD, false);
                    sp.getItemCooldownManager().set(stack, 30);
                }
                case PHANTOM_DAGGERS -> {
                    for (float off : new float[]{-8f, 0f, 8f}) Beams.fire(sp, off, 30, 3f, ParticleTypes.PORTAL, false);
                    sp.getItemCooldownManager().set(stack, 160);
                }
                case WILD_SWORD -> {
                    sp.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 160, 8));
                    sp.getItemCooldownManager().set(stack, 600);
                }
                case HEART -> {
                    if (!StrengthManager.addHeart(sp)) { sp.sendMessage(Text.literal("You already have the maximum extra hearts"), true); return ActionResult.FAIL; }
                    stack.decrement(1);
                }
                case NULL_HORN -> {
                    if (!BotManager.carpetPresent(sw.getServer())) {
                        sp.sendMessage(BotManager.msg("The Null needs the Carpet mod on this server."), false);
                        return ActionResult.FAIL;
                    }
                    Vec3d front = new Vec3d(sp.getX(), sp.getY(), sp.getZ()).add(Vec3d.fromPolar(0, sp.getYaw()).multiply(3));
                    BotManager.nullPortal(sw, front, sp.getNameForScoreboard());
                    sp.getItemCooldownManager().set(stack, 1200);
                }
            }
            return ActionResult.SUCCESS;
        });
    }

    private static void tick(net.minecraft.server.MinecraftServer s) {
        Iterator<Map.Entry<UUID, Ward>> it = WARDS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Ward> e = it.next();
            ServerPlayerEntity sp = s.getPlayerManager().getPlayer(e.getKey());
            Ward w = e.getValue();
            int total = (int) (cfg("ward_air_time", 10) * 20);
            if (sp == null || !sp.isAlive() || ++w.tick > Math.max(total, CHARGE_TICKS + 20)) {
                if (sp != null) {
                    sp.setNoGravity(false);
                    sp.getItemCooldownManager().set(AbilityItem.WARD_SWORD.create(), (int) (cfg("ward_cooldown", 120) * 20));
                }
                it.remove();
                continue;
            }
            sp.setVelocity(0, 0, 0);
            sp.knockedBack = true;
            sp.fallDistance = 0;
            if (w.tick > CHARGE_TICKS && w.tick % 4 == 0)
                Beams.fire(sp, 0, cfg("ward_beam_length", 50), (float) cfg("ward_damage", 4), ParticleTypes.SONIC_BOOM, cfg("ward_fire", 0) >= 1);
        }
    }
}
