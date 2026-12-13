package dev.anysmp.server.features;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anysmp.server.AnySmpServer;
import dev.anysmp.server.bot.BotManager;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;

import java.util.*;

/**
 * Server-wide features from the GUI that are not part of Unstable SMP or Strength SMP.
 * Each one does nothing unless its toggle is on.
 */
public final class ServerFeatures {
    private ServerFeatures() {}

    private static boolean on(String id) { return AnySmpServer.CONFIG.isFeatureEnabled(id); }
    private static double cfg(String f, String k, double d) { return AnySmpServer.CONFIG.getSetting(f, k, d); }
    private static boolean isBot(ServerPlayerEntity p) { return p.getClass() != ServerPlayerEntity.class; }

    private static final Map<UUID, Integer> TAGGED = new HashMap<>();          // combat log: tag expires at tick
    private static final Map<UUID, long[]> CHAT = new HashMap<>();             // anti spam: last time, window start, count
    private static final Map<UUID, double[]> AFK = new HashMap<>();            // afk: x, y, z, idle ticks
    private static final Set<UUID> AFK_PROTECTED = new HashSet<>();
    private static final Map<UUID, double[]> LAST_DEATH = new HashMap<>();     // back: x, y, z
    private static final Map<UUID, String> LAST_DEATH_WORLD = new HashMap<>();
    private static final String[] BLOCKED_WORDS = {"fuck", "shit", "bitch", "asshole", "cunt", "nigg", "faggot"};

    public static void register() {
        // ---- chat: anti swear, anti spam ----
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.getSignedContent();
            if (on("anti_swear")) {
                String low = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
                for (String w : BLOCKED_WORDS) if (low.contains(w)) {
                    sender.sendMessage(BotManager.msg("That word is not allowed here."), false);
                    return false;
                }
            }
            if (on("anti_spam") && !AnySmpServer.AUTH.isOwner(sender)) {
                long now = System.currentTimeMillis();
                long[] st = CHAT.computeIfAbsent(sender.getUuid(), k -> new long[]{0, now, 0});
                long gap = (long) (cfg("anti_spam", "seconds_between", 1) * 1000);
                if (now - st[0] < gap) { sender.sendMessage(BotManager.msg("Slow down."), true); return false; }
                if (now - st[1] > 10_000) { st[1] = now; st[2] = 0; }
                if (++st[2] > (long) cfg("anti_spam", "messages_per_10s", 6)) { sender.sendMessage(BotManager.msg("You are sending messages too fast."), true); return false; }
                st[0] = now;
            }
            return true;
        });

        // ---- chat mentions: name in a message pings that player ----
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (!on("chat_mentions")) return;
            String low = message.getSignedContent().toLowerCase(Locale.ROOT);
            for (ServerPlayerEntity p : sender.getEntityWorld().getServer().getPlayerManager().getPlayerList()) {
                if (p == sender || isBot(p)) continue;
                if (low.contains(p.getNameForScoreboard().toLowerCase(Locale.ROOT))) {
                    p.sendMessage(BotManager.msg(sender.getNameForScoreboard() + " mentioned you."), true);
                    run(sender.getEntityWorld().getServer(), "playsound minecraft:entity.experience_orb.pickup master " + p.getNameForScoreboard());
                }
            }
        });

        // ---- combat log + damage limits/multipliers ----
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (on("combat_log") && entity instanceof ServerPlayerEntity victim
                && source.getAttacker() instanceof ServerPlayerEntity attacker && attacker != victim) {
                int until = victim.getEntityWorld().getServer().getTicks() + (int) cfg("combat_log", "tag_seconds", 15) * 20;
                TAGGED.put(victim.getUuid(), until);
                TAGGED.put(attacker.getUuid(), until);
            }
            return true;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, taken, blocked) -> {
            if (!(entity instanceof ServerPlayerEntity p) || !p.isAlive() || taken <= 0) return;
            boolean mult = on("damage_multipliers"), limit = on("damage_limits");
            if (!mult && !limit) return;
            float adjusted = taken;
            if (mult) adjusted *= (float) (cfg("damage_multipliers", "percent", 100) / 100.0);
            if (limit) adjusted = Math.min(adjusted, (float) cfg("damage_limits", "max_damage", 10));
            float diff = taken - adjusted;
            if (diff > 0) p.heal(diff);
            else if (diff < 0) p.setHealth(Math.max(0.5f, p.getHealth() + diff));
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity p = handler.getPlayer();
            Integer until = TAGGED.remove(p.getUuid());
            if (on("combat_log") && until != null && until > server.getTicks() && p.isAlive() && !isBot(p)) {
                p.kill((ServerWorld) p.getEntityWorld());
                server.getPlayerManager().broadcast(BotManager.msg(p.getNameForScoreboard() + " logged out in combat and was killed."), false);
            }
            AFK.remove(p.getUuid());
            if (AFK_PROTECTED.remove(p.getUuid())) p.setInvulnerable(false);
            CHAT.remove(p.getUuid());
        });

        // ---- back: remember where you died ----
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity p && !isBot(p)) {
                LAST_DEATH.put(p.getUuid(), new double[]{p.getX(), p.getY(), p.getZ()});
                LAST_DEATH_WORLD.put(p.getUuid(), ((ServerWorld) p.getEntityWorld()).getRegistryKey().getValue().toString());
            }
        });

        // ---- tnt minecart ban ----
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (on("tnt_minecart_ban") && entity.getType() == EntityType.TNT_MINECART) entity.discard();
        });

        ServerTickEvents.END_SERVER_TICK.register(ServerFeatures::tick);

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            // /announce <message>
            dispatcher.register(CommandManager.literal("announce")
                .requires(src -> src.getEntity() == null || (src.getPlayer() != null && AnySmpServer.AUTH.isOwner(src.getPlayer())))
                .then(CommandManager.argument("message", StringArgumentType.greedyString()).executes(c -> {
                    if (!on("announce")) { c.getSource().sendFeedback(() -> BotManager.msg("Turn the Announce feature on first."), false); return 0; }
                    String m = StringArgumentType.getString(c, "message").replace("\\", "\\\\").replace("\"", "\\\"");
                    MinecraftServer s = c.getSource().getServer();
                    run(s, "title @a times 10 80 20");
                    run(s, "title @a title {\"text\":\"" + m + "\",\"color\":\"gold\",\"bold\":true}");
                    run(s, "playsound minecraft:block.note_block.pling master @a ~ ~ ~ 1 1");
                    return 1; })));
            // /back
            dispatcher.register(CommandManager.literal("back").executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                if (!on("back")) { p.sendMessage(BotManager.msg("/back is turned off."), false); return 0; }
                double[] at = LAST_DEATH.get(p.getUuid());
                if (at == null) { p.sendMessage(BotManager.msg("Nothing to go back to."), false); return 0; }
                run(c.getSource().getServer(), String.format(Locale.ROOT, "execute in %s run tp %s %.2f %.2f %.2f",
                    LAST_DEATH_WORLD.get(p.getUuid()), p.getNameForScoreboard(), at[0], at[1], at[2]));
                p.sendMessage(BotManager.msg("Teleported to where you last died."), false);
                return 1; }));
        });
    }

    private static void run(MinecraftServer s, String cmd) {
        s.getCommandManager().parseAndExecute(s.getCommandSource().withSilent(), cmd);
    }

    private static void tick(MinecraftServer s) {
        int t = s.getTicks();
        if (t % 20 != 0) return;
        TAGGED.values().removeIf(until -> until <= t);
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            if (isBot(p)) continue;
            boolean owner = AnySmpServer.AUTH.isOwner(p);

            if (on("anti_admin_abuse") && !owner && p.isCreative()) {
                p.changeGameMode(GameMode.SURVIVAL);
                p.sendMessage(BotManager.msg("Creative mode is for operators only."), false);
            }

            if (on("anti_ping_spoofing") && t % 100 == 0 && !owner
                && p.networkHandler.getLatency() > (int) cfg("anti_ping_spoofing", "max_ping", 1500))
                p.networkHandler.disconnect(Text.literal("Your ping is too high."));

            if (on("afk_protection")) {
                double[] a = AFK.computeIfAbsent(p.getUuid(), k -> new double[]{p.getX(), p.getY(), p.getZ(), 0});
                boolean moved = Math.abs(a[0] - p.getX()) + Math.abs(a[1] - p.getY()) + Math.abs(a[2] - p.getZ()) > 0.5;
                if (moved) {
                    a[0] = p.getX(); a[1] = p.getY(); a[2] = p.getZ(); a[3] = 0;
                    if (AFK_PROTECTED.remove(p.getUuid())) { p.setInvulnerable(false); p.sendMessage(BotManager.msg("You are no longer AFK."), true); }
                } else if (++a[3] >= cfg("afk_protection", "afk_seconds", 120) && !p.isCreative() && AFK_PROTECTED.add(p.getUuid())) {
                    p.setInvulnerable(true);
                    p.sendMessage(BotManager.msg("You are AFK and protected until you move."), true);
                }
            } else if (AFK_PROTECTED.remove(p.getUuid())) p.setInvulnerable(false);

            if (on("item_limits")) {
                limit(p, Items.ENDER_PEARL, (int) cfg("item_limits", "ender_pearls", 16));
                limit(p, Items.TOTEM_OF_UNDYING, (int) cfg("item_limits", "totems", 6));
                limit(p, Items.ENCHANTED_GOLDEN_APPLE, (int) cfg("item_limits", "enchanted_golden_apples", 8));
            }
        }
    }

    /** Extra copies drop at the player's feet. */
    private static void limit(ServerPlayerEntity p, Item item, int max) {
        int count = 0;
        for (int i = 0; i < p.getInventory().size(); i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (!st.isOf(item)) continue;
            int room = Math.max(0, max - count);
            if (st.getCount() > room) {
                ItemStack extra = st.split(st.getCount() - room);
                p.dropItem(extra, false);
            }
            count += Math.min(st.getCount(), room);
        }
    }
}
