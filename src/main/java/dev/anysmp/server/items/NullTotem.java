package dev.anysmp.server.items;

import dev.anysmp.server.AnySmpServer;
import dev.anysmp.server.bot.BotManager;
import dev.anysmp.net.Payloads;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The Totem Of Null. While a player carries it, the Nulls guard that player (see BotManager). When it pops,
 * every Null on the server is thrown into the void.
 *
 * A pop is detected from the vanilla "times used: totem of undying" statistic, which goes up the moment a
 * totem saves a player. The hand that held the Totem Of Null on the previous tick tells us which totem it was
 * (vanilla uses the main hand first, then the off hand).
 */
public final class NullTotem {
    private NullTotem() {}

    private static final class Seen { boolean init, mainTotem, mainNull, offNull; int used; }
    private static final Map<UUID, Seen> SEEN = new HashMap<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(NullTotem::tick);
        // carrying the Totem Of Null: a blow that would kill you leaves you on one heart instead, so it takes a second hit to finish you
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayerEntity p) || !has(p)) return true;
            MinecraftServer srv = p.getEntityWorld().getServer();
            if (srv == null || !AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp")) return true;
            if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true; // the void and /kill still kill
            Integer last = LAST_SAVE.get(p.getUuid());
            if (last != null && srv.getTicks() - last < SAVE_COOLDOWN_TICKS) return true; // already used just now: this is the second hit
            LAST_SAVE.put(p.getUuid(), srv.getTicks());
            p.setHealth(2.0f); // one heart
            p.sendMessage(Text.literal("The Totem Of Null kept you alive. One more hit and you are done."), true);
            return false;
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { SEEN.clear(); LAST_SAVE.clear(); BUFF_USED.clear(); MEND_USED.clear(); TURTLE_USED.clear(); CALM_USED.clear(); FORMATION_USED.clear(); });
        ServerPlayNetworking.registerGlobalReceiver(Payloads.NullBuffC2S.ID, (payload, ctx) -> buff(ctx.player()));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.NullMendC2S.ID, (payload, ctx) -> mend(ctx.player()));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.NullTurtleC2S.ID, (payload, ctx) -> turtle(ctx.player()));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.NullCalmC2S.ID, (payload, ctx) -> calm(ctx.player()));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.NullFormationC2S.ID, (payload, ctx) -> formation(ctx.player()));
    }

    /** A lethal blow is survived once; the next one within this long (20 s) is not. */
    private static final int SAVE_COOLDOWN_TICKS = 400;
    private static final Map<UUID, Integer> LAST_SAVE = new HashMap<>();
    private static final Map<UUID, Integer> CALM_USED = new HashMap<>();
    private static final Map<UUID, Integer> FORMATION_USED = new HashMap<>();

    /** J keybind: swaps their formation between a box and a circle (shift + J releases them) for the player's Nulls (not the herald). No totem needed. */
    private static void formation(ServerPlayerEntity p) {
        MinecraftServer s = p.getEntityWorld().getServer();
        if (s == null || !AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp")) return;
        Integer last = FORMATION_USED.get(p.getUuid());
        if (last != null && s.getTicks() - last < 10) return;
        FORMATION_USED.put(p.getUuid(), s.getTicks());
        int shape = p.isSneaking() ? BotManager.setFormation(s, p, 0) : BotManager.swapFormation(s, p); // shift + J releases them
        p.sendMessage(Text.literal(shape == 1 ? "Your Nulls form a box around you. J swaps to a circle, shift + J releases them."
            : shape == 2 ? "Your Nulls form a circle around you. J swaps to a box, shift + J releases them."
            : "Your Nulls break formation."), true);
    }

    /** K keybind: toggles calm for the player's Nulls (other bots keep fighting). No totem needed. */
    private static void calm(ServerPlayerEntity p) {
        MinecraftServer s = p.getEntityWorld().getServer();
        if (s == null || !AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp")) return;
        Integer last = CALM_USED.get(p.getUuid());
        if (last != null && s.getTicks() - last < 10) return;
        CALM_USED.put(p.getUuid(), s.getTicks());
        boolean on = BotManager.toggleCalm(s, p);
        p.sendMessage(Text.literal(on ? "Your Nulls are calm: they stop fighting and just walk around you. Press K again to let them fight."
            : "Your Nulls can fight again."), true);
    }

    private static final int BUFF_COOLDOWN_TICKS = 40;
    private static final Map<UUID, Integer> BUFF_USED = new HashMap<>();
    private static final int TURTLE_COOLDOWN_TICKS = 200;
    private static final Map<UUID, Integer> TURTLE_USED = new HashMap<>();

    /** Y keybind: needs the Totem Of Null in the offhand; the nearest Null walks over and throws Turtle Master at the player. */
    private static void turtle(ServerPlayerEntity p) {
        MinecraftServer s = p.getEntityWorld().getServer();
        if (s == null || !AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp")) return;
        if (!isNullTotem(p.getOffHandStack())) {
            p.sendMessage(Text.literal("Hold The Totem Of Null in your offhand."), true);
            return;
        }
        Integer last = TURTLE_USED.get(p.getUuid());
        if (last != null && s.getTicks() - last < TURTLE_COOLDOWN_TICKS) return;
        if (BotManager.requestHelp(s, p, "turtle")) {
            TURTLE_USED.put(p.getUuid(), s.getTicks());
            p.sendMessage(Text.literal("A Null is coming to throw Turtle Master at you."), true);
        } else {
            p.sendMessage(Text.literal("No Null of yours is around."), true);
        }
    }

    private static final int MEND_COOLDOWN_TICKS = 100;
    private static final Map<UUID, Integer> MEND_USED = new HashMap<>();

    /** H keybind: the nearest Null of the player mends all of the player's armor. */
    private static void mend(ServerPlayerEntity p) {
        MinecraftServer s = p.getEntityWorld().getServer();
        if (s == null || !AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp")) return;
        Integer last = MEND_USED.get(p.getUuid());
        if (last != null && s.getTicks() - last < MEND_COOLDOWN_TICKS) return;
        int n = BotManager.mendOwner(s, p);
        if (n < 0) p.sendMessage(Text.literal("No free Null of yours is around."), true);
        else if (n == 0) p.sendMessage(Text.literal("Your armor is already in perfect shape."), true);
        else {
            MEND_USED.put(p.getUuid(), s.getTicks());
            p.sendMessage(Text.literal("A Null is coming to throw experience bottles at you (" + n + " damaged piece(s))."), true);
        }
    }

    /** G keybind: needs the Totem Of Null in the main hand; the nearest Null of the player throws the buff potion. */
    private static void buff(ServerPlayerEntity p) {
        MinecraftServer s = p.getEntityWorld().getServer();
        if (s == null || !AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp")) return;
        if (!isNullTotem(p.getMainHandStack())) {
            p.sendMessage(Text.literal("Hold The Totem Of Null in your main hand."), true);
            return;
        }
        Integer last = BUFF_USED.get(p.getUuid());
        if (last != null && s.getTicks() - last < BUFF_COOLDOWN_TICKS) return;
        if (BotManager.requestHelp(s, p, "buff")) {
            BUFF_USED.put(p.getUuid(), s.getTicks());
            p.sendMessage(Text.literal("A Null is coming to pot you: Strength II, Speed I, Fire Resistance I."), true);
        } else {
            p.sendMessage(Text.literal("No Null of yours is around."), true);
        }
    }

    /** True if the player carries a Totem Of Null anywhere in their inventory. */
    public static boolean has(ServerPlayerEntity p) {
        if (isNullTotem(p.getOffHandStack())) return true;
        for (int i = 0; i < p.getInventory().size(); i++)
            if (isNullTotem(p.getInventory().getStack(i))) return true;
        return false;
    }

    private static boolean isNullTotem(ItemStack s) { return AbilityItem.of(s) == AbilityItem.TOTEM_OF_NULL; }

    private static void tick(MinecraftServer s) {
        boolean on = AnySmpServer.CONFIG.isFeatureEnabled("unstable_smp");
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            Seen seen = SEEN.computeIfAbsent(p.getUuid(), k -> new Seen());
            int used = p.getStatHandler().getStat(Stats.USED, Items.TOTEM_OF_UNDYING);
            boolean popped = seen.init && used > seen.used && (seen.mainTotem ? seen.mainNull : seen.offNull);
            if (popped && on) onPop(s, p);

            seen.used = used;
            seen.init = true;
            ItemStack main = p.getMainHandStack(), off = p.getOffHandStack();
            seen.mainTotem = main.isOf(Items.TOTEM_OF_UNDYING);
            seen.mainNull = isNullTotem(main);
            seen.offNull = isNullTotem(off);
        }
    }

    private static void onPop(MinecraftServer s, ServerPlayerEntity p) {
        int n = BotManager.voidNulls(s);
        p.sendMessage(BotManager.msg("The Totem Of Null shattered. " + n + " Null(s) were sent to the void."), false);
    }
}
