package dev.anysmp.server;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anysmp.net.Payloads;
import dev.anysmp.server.auth.OwnerAuth;
import dev.anysmp.server.bot.BotManager;
import dev.anysmp.server.items.AbilityEvents;
import dev.anysmp.server.items.AbilityItem;
import dev.anysmp.server.strength.StrengthManager;
import net.minecraft.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import dev.anysmp.server.config.ConfigStore;
import dev.anysmp.server.net.AdminChannel;
import dev.anysmp.server.orbital.OrbitalEvents;
import dev.anysmp.server.orbital.RodType;
import dev.anysmp.server.orbital.Rods;
import dev.anysmp.server.orbital.StrikeManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.command.argument.Vec3ArgumentType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AnySmpServer implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("anysmp");
    public static ConfigStore CONFIG;
    public static OwnerAuth AUTH;
    /** Current server (needed to look up registries, e.g. enchantments, when items are created). */
    public static volatile net.minecraft.server.MinecraftServer SERVER;

    private static boolean ownerOrConsole(ServerCommandSource src) {
        return src.getEntity() == null || (src.getPlayer() != null && AUTH.isOwner(src.getPlayer()));
    }

    /** The mod used to be called Homebase: its config folder is moved to the new name once, so owners and settings survive. */
    private static void migrateLegacyConfig() {
        try {
            java.nio.file.Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
            java.nio.file.Path old = dir.resolve("homebase"), now = dir.resolve("anysmp");
            if (java.nio.file.Files.isDirectory(old) && !java.nio.file.Files.exists(now)) java.nio.file.Files.move(old, now);
        } catch (java.io.IOException | RuntimeException e) {
            LOG.warn("Could not move the old homebase config folder: {}", e.getMessage());
        }
    }

    @Override
    public void onInitialize() {
        migrateLegacyConfig();
        CONFIG = new ConfigStore();
        CONFIG.load();
        AUTH = new OwnerAuth(CONFIG);
        Payloads.register();
        AdminChannel.register(CONFIG, AUTH);
        OrbitalEvents.register();
        BotManager.register();
        AbilityEvents.register();
        dev.anysmp.server.items.NullTotem.register();
        dev.anysmp.server.abyss.Abyss.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTING.register(srv -> SERVER = srv);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(srv -> SERVER = null);
        StrengthManager.register();
        dev.anysmp.server.features.ServerFeatures.register();

        // Singleplayer / LAN: the first player to join the integrated server is the host, so they become owner.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity p = handler.getPlayer();
            if (!server.isDedicated() && CONFIG.owners().isEmpty()) {
                CONFIG.addOwner(p.getUuid());
                LOG.info("Integrated server: {} registered as owner", p.getUuid());
            }
            if (AUTH.isOwner(p) && ServerPlayNetworking.canSend(p, Payloads.HandshakeS2C.ID)) {
                ServerPlayNetworking.send(p, new Payloads.HandshakeS2C(true, "ok"));
                ServerPlayNetworking.send(p, new Payloads.ConfigSnapshotS2C(CONFIG.snapshotJson()));
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("anysmp").requires(AnySmpServer::ownerOrConsole);

            // /anysmp (or /anysmp help): everything in one place; /anysmp status: what is running right now
            root.executes(c -> help(c.getSource()));
            root.then(CommandManager.literal("help").executes(c -> help(c.getSource())));
            root.then(CommandManager.literal("status").executes(c -> {
                net.minecraft.server.MinecraftServer srv = c.getSource().getServer();
                long on = dev.anysmp.feature.FeatureRegistry.ALL.stream().filter(ft -> CONFIG.isFeatureEnabled(ft.id())).count();
                BotManager.say(c.getSource(), on + " of " + dev.anysmp.feature.FeatureRegistry.ALL.size() + " features on · "
                    + srv.getPlayerManager().getCurrentPlayerCount() + " player(s) online · " + BotManager.count() + " bot(s)");
                return 1; }));

            // /anysmp owner add|remove <player>: console only, so nobody can self-promote
            root.then(CommandManager.literal("owner").requires(src -> src.getEntity() == null)
                .then(CommandManager.literal("add").then(CommandManager.argument("player", StringArgumentType.word()).executes(c -> {
                    ServerPlayerEntity t = c.getSource().getServer().getPlayerManager().getPlayer(StringArgumentType.getString(c, "player"));
                    if (t == null) { c.getSource().sendFeedback(() -> BotManager.msg("Player must be online."), false); return 0; }
                    boolean added = CONFIG.addOwner(t.getUuid());
                    c.getSource().sendFeedback(() -> BotManager.msg(added ? "Owner added." : "Already an owner."), true);
                    return 1; })))
                .then(CommandManager.literal("remove").then(CommandManager.argument("player", StringArgumentType.word()).executes(c -> {
                    ServerPlayerEntity t = c.getSource().getServer().getPlayerManager().getPlayer(StringArgumentType.getString(c, "player"));
                    if (t == null) { c.getSource().sendFeedback(() -> BotManager.msg("Player must be online."), false); return 0; }
                    boolean removed = CONFIG.removeOwner(t.getUuid());
                    c.getSource().sendFeedback(() -> BotManager.msg(removed ? "Owner removed." : "Not an owner."), true);
                    return 1; }))));

            // /anysmp give <item|all> [player]
            LiteralArgumentBuilder<ServerCommandSource> give = CommandManager.literal("give");
            for (RodType t : RodType.values()) give.then(giveNode(t.id, () -> List.of(Rods.create(t))));
            for (AbilityItem a : AbilityItem.values()) give.then(giveNode(a.id, () -> List.of(a.create())));
            give.then(giveNode("all", () -> {
                List<ItemStack> all = new ArrayList<>();
                for (RodType t : RodType.values()) all.add(Rods.create(t));
                for (AbilityItem a : AbilityItem.values()) all.add(a.create());
                return all;
            }));
            root.then(give);

            // /anysmp strength set <player> <0-5>
            root.then(CommandManager.literal("strength").then(CommandManager.literal("set")
                .then(CommandManager.argument("target", EntityArgumentType.player())
                    .then(CommandManager.argument("level", IntegerArgumentType.integer(0, StrengthManager.MAX)).executes(c -> {
                        ServerPlayerEntity t = EntityArgumentType.getPlayer(c, "target");
                        int lvl = IntegerArgumentType.getInteger(c, "level");
                        StrengthManager.set(t, lvl);
                        c.getSource().sendFeedback(() -> BotManager.msg(t.getNameForScoreboard() + " now has Strength " + lvl + "."), true);
                        return 1; })))));

            // /anysmp heart remove <player> [amount] | reset <player>: takes extra (Heart item) hearts away again
            root.then(CommandManager.literal("heart")
                .then(CommandManager.literal("remove").then(CommandManager.argument("target", EntityArgumentType.player())
                    .executes(c -> removeHearts(c.getSource(), EntityArgumentType.getPlayer(c, "target"), 1))
                    .then(CommandManager.argument("amount", IntegerArgumentType.integer(1, StrengthManager.MAX_EXTRA_HEARTS))
                        .executes(c -> removeHearts(c.getSource(), EntityArgumentType.getPlayer(c, "target"), IntegerArgumentType.getInteger(c, "amount"))))))
                .then(CommandManager.literal("reset").then(CommandManager.argument("target", EntityArgumentType.player())
                    .executes(c -> removeHearts(c.getSource(), EntityArgumentType.getPlayer(c, "target"), StrengthManager.MAX_EXTRA_HEARTS)))));

            // /anysmp tp farlands: coordinates of the original Far Lands (needs a Far Lands mod, see README)
            root.then(CommandManager.literal("tp").then(CommandManager.literal("farlands").executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                p.requestTeleport(12550821, 320, 0);
                p.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(net.minecraft.entity.effect.StatusEffects.SLOW_FALLING, 600, 0));
                return 1; })));

            // /anysmp oldworld: jump straight to the old world (owners, for testing); falling out of the library hole does the same
            root.then(CommandManager.literal("oldworld").executes(c -> {
                ServerPlayerEntity pl = c.getSource().getPlayerOrThrow();
                net.minecraft.server.world.ServerWorld ow2 = c.getSource().getServer().getWorld(dev.anysmp.server.abyss.Abyss.OLD_KEY);
                if (ow2 == null) { BotManager.say(c.getSource(), "The old world did not load on this server."); return 0; }
                pl.teleport(ow2, pl.getX(), 150, pl.getZ(), java.util.Set.of(), pl.getYaw(), pl.getPitch(), true);
                return 1; }));

            // /anysmp real_coords: the F3 screen is blanked in the Abyss, so this is the only way to see where you are
            root.then(CommandManager.literal("real_coords").executes(c -> {
                BotManager.say(c.getSource(), dev.anysmp.server.abyss.Abyss.realCoords(c.getSource().getPlayerOrThrow()));
                return 1; }));

            // /anysmp abyss [leave]: the dark dimension under the overworld's bedrock
            root.then(CommandManager.literal("abyss")
                .executes(c -> dev.anysmp.server.abyss.Abyss.enter(c.getSource().getServer(), c.getSource().getPlayerOrThrow()) ? 1 : 0)
                .then(CommandManager.literal("leave")
                    .executes(c -> dev.anysmp.server.abyss.Abyss.leave(c.getSource().getServer(), c.getSource().getPlayerOrThrow()) ? 1 : 0)));

            // /anysmp strike <nuke|stab|wither> [x y z]
            LiteralArgumentBuilder<ServerCommandSource> strike = CommandManager.literal("strike");
            for (RodType t : RodType.values()) {
                if (!t.isStrike()) continue;
                strike.then(CommandManager.literal(t.id)
                    .executes(c -> strikeAt(c.getSource(), t, new Vec3d(c.getSource().getPlayerOrThrow().getX(), c.getSource().getPlayerOrThrow().getY(), c.getSource().getPlayerOrThrow().getZ())))
                    .then(CommandManager.argument("pos", Vec3ArgumentType.vec3())
                        .executes(c -> strikeAt(c.getSource(), t, Vec3ArgumentType.getVec3(c, "pos")))));
            }
            root.then(strike);

            com.mojang.brigadier.tree.LiteralCommandNode<ServerCommandSource> node = dispatcher.register(root);
            dispatcher.register(CommandManager.literal("homebase").requires(AnySmpServer::ownerOrConsole).redirect(node)); // the old name still works
            BotManager.registerCommands(dispatcher, AnySmpServer::ownerOrConsole);
        });
        LOG.info("Any SMP Essentials loaded");
    }

    private static int help(ServerCommandSource src) {
        BotManager.say(src, "/anysmp give <item|all> [player] · strength set <player> <0-5> · heart remove|reset <player> · strike <nuke|stab|wither> [x y z]");
        BotManager.say(src, "/anysmp status · abyss [leave] · real_coords · tp farlands · owner add|remove <player> (console only). Bots: /bot");
        return 1;
    }

    private static ArgumentBuilder<ServerCommandSource, ?> giveNode(String name, java.util.function.Supplier<List<ItemStack>> items) {
        return CommandManager.literal(name)
            .executes(c -> give(c.getSource(), c.getSource().getPlayerOrThrow(), items.get()))
            .then(CommandManager.argument("target", EntityArgumentType.player())
                .executes(c -> give(c.getSource(), EntityArgumentType.getPlayer(c, "target"), items.get())));
    }

    private static int give(ServerCommandSource src, ServerPlayerEntity target, List<ItemStack> stacks) {
        // read the name first: giving a stack empties it, and an empty stack is called "Air"
        String what = stacks.size() == 1 ? "a " + stacks.get(0).getName().getString() : stacks.size() + " items";
        for (ItemStack st : stacks) target.giveItemStack(st);
        src.sendFeedback(() -> BotManager.msg("Gave " + target.getNameForScoreboard() + " " + what + "."), true);
        return stacks.size();
    }

    private static int removeHearts(ServerCommandSource src, ServerPlayerEntity target, int n) {
        int r = StrengthManager.removeHearts(target, n);
        target.sendMessage(Text.literal(r == 0 ? "You have no extra hearts." : "You lost " + r + " extra heart(s)."), true);
        src.sendFeedback(() -> BotManager.msg("Removed " + r + " extra heart(s) from " + target.getNameForScoreboard() + " (" + StrengthManager.hearts(target) + " left)."), true);
        return r;
    }

    private static int strikeAt(ServerCommandSource src, RodType t, Vec3d pos) {
        StrikeManager.schedule(src.getWorld(), pos, t, StrikeManager.DELAY_TICKS, src.getEntity() instanceof ServerPlayerEntity sp ? sp.getNameForScoreboard() : null);
        src.sendFeedback(() -> BotManager.msg("Orbital " + t.id + " strike incoming."), true);
        return 1;
    }
}
