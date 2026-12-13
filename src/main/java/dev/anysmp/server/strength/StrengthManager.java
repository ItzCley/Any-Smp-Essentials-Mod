package dev.anysmp.server.strength;

import dev.anysmp.server.AnySmpServer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Strength SMP rules (as documented by Strength SMP recreations): start +1, range +0..+5, each level = +1 attack damage
 * (half a heart), -1 when killed by a player, +1 for killing a player. Mobs and falls cost nothing.
 * Heart item adds permanent max-health hearts (capped).
 */
public final class StrengthManager {
    public static final int MAX = 5, START = 1, MAX_EXTRA_HEARTS = 10;
    private static final Identifier DMG_ID = Identifier.of("homebase", "strength_damage");
    private static final Identifier HP_ID = Identifier.of("homebase", "extra_hearts");
    private StrengthManager() {}

    private static boolean on() { return AnySmpServer.CONFIG.isFeatureEnabled("strength_smp"); }
    public static int level(ServerPlayerEntity p) { return AnySmpServer.CONFIG.getPlayerInt(p.getUuid(), "strength", START); }
    public static int hearts(ServerPlayerEntity p) { return AnySmpServer.CONFIG.getPlayerInt(p.getUuid(), "hearts", 0); }

    public static void apply(ServerPlayerEntity p) {
        EntityAttributeInstance dmg = p.getAttributeInstance(EntityAttributes.ATTACK_DAMAGE);
        if (dmg != null) {
            dmg.removeModifier(DMG_ID);
            if (on()) dmg.addPersistentModifier(new EntityAttributeModifier(DMG_ID, level(p), EntityAttributeModifier.Operation.ADD_VALUE));
        }
        EntityAttributeInstance hp = p.getAttributeInstance(EntityAttributes.MAX_HEALTH);
        if (hp != null) {
            hp.removeModifier(HP_ID);
            if (hearts(p) > 0) hp.addPersistentModifier(new EntityAttributeModifier(HP_ID, hearts(p) * 2.0, EntityAttributeModifier.Operation.ADD_VALUE));
        }
    }

    public static void set(ServerPlayerEntity p, int lvl) {
        lvl = Math.max(0, Math.min(MAX, lvl));
        AnySmpServer.CONFIG.setPlayerInt(p.getUuid(), "strength", lvl);
        apply(p);
        p.sendMessage(Text.literal("Your Strength is now +" + lvl), true);
    }

    public static boolean addHeart(ServerPlayerEntity p) {
        int h = hearts(p);
        if (h >= MAX_EXTRA_HEARTS) return false;
        AnySmpServer.CONFIG.setPlayerInt(p.getUuid(), "hearts", h + 1);
        apply(p);
        p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + 2));
        return true;
    }

    /** Removes up to {@code n} extra hearts from the player. Returns how many were actually removed. */
    public static int removeHearts(ServerPlayerEntity p, int n) {
        int h = hearts(p);
        int r = Math.max(0, Math.min(h, n));
        AnySmpServer.CONFIG.setPlayerInt(p.getUuid(), "hearts", h - r);
        apply(p);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        return r;
    }

    public static void register() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!on() || !(entity instanceof ServerPlayerEntity victim)) return;
            if (source.getAttacker() instanceof ServerPlayerEntity killer && killer != victim) {
                set(victim, level(victim) - 1);
                set(killer, level(killer) + 1);
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldP, newP, alive) -> apply(newP));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> apply(handler.getPlayer()));
    }
}
