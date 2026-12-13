package dev.anysmp.server.bot;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.anysmp.server.items.NullTotem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.command.argument.EntityAnchorArgumentType;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.*;
import java.util.function.Predicate;

/**
 * Bots are {@link BotPlayer}s: real server-side players with no client (no Carpet needed). This class gives them
 * kits and decides, every tick, which player action each one takes.
 */
public final class BotManager {
    public enum Type { FIGHTER, HARD, MACE, NAKED, NORMAL, NULL, REDSTONER, SLAYER, SPEAR, STACKED, MAFIA, WRAITH;
        public String id() { return name().toLowerCase(Locale.ROOT); } }

    private enum Mode { FOLLOW, ATTACK, SHIELD, JUMP, WALK, RUN, STOP }

    // hotbar slots, numbered 1-9
    private static final int WEAPON = 1, GAPPLE = 2, PEARL = 3, WIND = 4, HEAL = 5, WATER = 6, WEB = 7, MACE = 8, AXE = 9, ROCKET = 9;
    private static final int HORN = HEAL; // the herald's sword now lives in WEAPON, so his horn moves here (he has no tnt minecart to clash with)

    private static final class Bot {
        final String name, owner; final Type type;
        Mode mode = Mode.ATTACK; // hostile by default; /bot follow|stop still override
        boolean joined, moving;
        int age, busy, life = -1, totems, totemDelay;
        String skin;
        java.util.UUID lock; // the player a guarding Null is hunting until they die
        int attackCd, appleCd, pearlCd, windCd, healCd, webCd, ownerPotCd, turtleCd;
        int mendTicks, mendWait, mendCd, selfPotCd, hopCd, glanceCd, dodgeTicks, dodgeCd; // armour mending, self potions, human-like movement
        Vec3d glance;
        // limited supplies, never refilled once they run out
        int heals = 5, buffs = 2, chorus = 6, chorusCd;
        int swapBack, resprint, strafeTime, blockSeen, critWait;
        String strafe = "";
        int carts, cartCd, flyTicks, flyCd = 100;
        float lastHealth = 20;
        Vec3d aim;
        int stun, skinWait;
        boolean herald, guarding;
        boolean general; // a Null General: redstone-trimmed chestplate, always bodyguards the owner (there are always 2)
        boolean formation, formBox = true; double formAngle, formHalf; // J: holding a box (or ring) around the owner
        int punchIn, lastPunch; // mirrors the owner's arm swings while in formation
        boolean hunting; UUID huntTarget; String fetchItem; // commander ("_________") chat orders: kill / fetch
        int hornWait = 40;
        Vec3d forward;
        int stepOut, leaveWait; // walking out of a portal; ticks until the herald walks back into his
        boolean returning;
        Vec3d wanderTo;         // idle: where the bot is strolling to
        int wanderWait, wanderTime;
        boolean walking;        // strolling (no sprint) instead of running
        String help = "";       // a Null helping its owner: heal, turtle, buff or water
        int helpTime, helpWait, helpCd;
        double orbit;           // a Null's angle around its owner
        Vec3d portal;           // centre of the portal this bot came out of
        int rank = 1, invis = 4, invisCd = 10;
        boolean airGuard, guardSwapped;   // shield up because a player is above; guardSwapped = it replaced the totem
        int airLinger;                    // ticks the shield stays up after the threat is over
        int shelter, shelterCd;           // cobweb shelter: ticks left inside, cooldown
        BlockPos shelterAt;               // feet block of the shelter (the head block is the one above)
        int drainCd, stolenWater;         // draining a player's water; buckets of it this bot is carrying
        boolean nullLook, spearRun;       // wraith: dressed as a Null / this flight is a spear run
        int fState, fTick, rocketCd, passes, helpReact, mendRounds;
        double minDist;
        BlockPos water; ServerWorld waterWorld; int waterTicks;
        // End Stone cover (Nulls): what this bot placed, so it can mine it again after the fight
        final List<BlockPos> built = new ArrayList<>(); ServerWorld builtWorld;
        int buildCd, mineCd, calmDown, cover; boolean fort, opening;
        // human pacing: things done one step at a time, blocks placed one by one, reaction times
        final ArrayDeque<Step> script = new ArrayDeque<>();
        Vec3d lookGoal; float lookSpeed = 24f;
        final ArrayDeque<Place> queue = new ArrayDeque<>();
        int placeWait, lookTries, trap, trapCd, openMax, mineProg, jumpIn, reactWait;
        BlockPos mineTarget; UUID lastTarget;
        String blockItem = "end_stone"; // what this Null builds with: end_stone or netherrack
        Vec3d lastPos; int stuckTicks, stuckCount, stuckCd; // stuck detection
        int cannon, cannonCd; Vec3d cannonAt; // commander's wither cannon
        int bridgeCd; // bridging over gaps
        // the herald after the horn stays as a companion: flies around the owner, watches fights, chats
        boolean companion, hornPending, restock; int restockCd, restockWait; Vec3d hornAt, hornDir; int cState, cTick, cFlyCd = 300, chatCd = 1200, chatLook, cTries; boolean cGoto; double cDir = 1;
        int distract, fidgetSneak, flinch; double skill = 0.6 + Math.random() * 0.4, nerve = 0.75 + Math.random() * 0.5; /* each bot is a different player: skill (aim, reflexes) and nerve (when it heals) */ double groundY = Double.NaN; int safeCd; boolean swimUp; // safety: where it last stood, cooldown, swimming up for air
        Bot(String name, String owner, Type type) {
            this.name = name; this.owner = owner; this.type = type;
            this.totems = switch (type) { case NAKED -> 0; case STACKED -> 6; case HARD, SLAYER -> 3; case NULL, MAFIA -> 0; default -> 2; };
            this.carts = type == Type.STACKED ? 8 : type == Type.HARD ? 4 : 0;
        }
    }

    private record Task(int[] left, Runnable action) {}
    private record Place(BlockPos pos, boolean obsidian) {}
    private static final class Step {
        int delay; final Runnable run;
        Step(int delay, Runnable run) { this.delay = delay; this.run = run; }
    }
    private static final class Gate {
        final ServerWorld world; final Map<BlockPos, BlockState> placed = new LinkedHashMap<>(); int left; // position -> what was there before
        Gate(ServerWorld world, int left) { this.world = world; this.left = left; }
    }
    /** PvP mace build: Breach IV (cuts armour), Wind Burst III (launches back up for chained smashes). Density can not be combined with Breach. */
    private static final String MACE_ENCHANTS = "{\"minecraft:breach\":4,\"minecraft:wind_burst\":3,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}";
    /** Elytra for the mace bots: Unbreaking III + Mending. */
    private static final String ELYTRA = "minecraft:elytra[enchantments={\"minecraft:unbreaking\":3,\"minecraft:mending\":1}]";
    /** The lead commander ("_________"). More commanders are named with a letter in the middle: "____A____" ... "____Z____". */
    private static final String HERALD_NAME = "_________";
    /** owner -> how many commanders the horn brings (1 to 27: the plain one plus A to Z). */
    private static final Map<String, Integer> COMMANDER_COUNT = new HashMap<>();

    private static String commanderName(char letter) { return "____" + Character.toUpperCase(letter) + "____"; }

    private static boolean isCommanderName(String n) { return n.equals(HERALD_NAME) || n.matches("_{4}[A-Z]_{4}"); }

    /** The names a new commander can take, free ones only: the plain one first, then A to Z. */
    private static List<String> freeCommanderNames(MinecraftServer s, int count) {
        List<String> out = new ArrayList<>();
        List<String> all = new ArrayList<>();
        all.add(HERALD_NAME);
        for (char c = 'A'; c <= 'Z'; c++) all.add(commanderName(c));
        for (String n : all) {
            if (out.size() >= count) break;
            if (!BOTS.containsKey(n) && s.getPlayerManager().getPlayer(n) == null) out.add(n);
        }
        return out;
    }

    /** All commanders of this owner (in BOTS order, so the first one spawned is the lead). */
    private static List<Bot> commandersOf(String owner) {
        List<Bot> out = new ArrayList<>();
        for (Bot b : BOTS.values()) if (b.herald && b.owner.equals(owner)) out.add(b);
        return out;
    }

    private static final Map<String, Bot> BOTS = new LinkedHashMap<>();
    /** Bots that died: their "left the game" message is shown even for Nulls. */
    private static final Set<String> DIED = new HashSet<>();

    static void markDied(String name) { DIED.add(name); }
    private static final List<Task> TASKS = new ArrayList<>();
    /** Owners who pressed K: all of their bots stop fighting and just walk around. */
    private static final Set<String> CALM = new HashSet<>();
    private static final Set<String> FORMATION = new HashSet<>();
    private static final Map<String, Boolean> FORM_BOX = new HashMap<>(); // owner -> true = box, false = ring
    private static final Map<String, Integer> WIND_LAST = new HashMap<>(); // owner -> tick of the last wind charge launch
    private static final Set<String> WITHER_OK = new HashSet<>();               // owners who allowed the commanders' wither cannon
    private static final Map<String, Integer> NEXT_POT = new HashMap<>();       // owner -> server tick the next potion may be thrown (they take turns)
    private static final Map<String, ArrayDeque<String>> BUFF_LEFT = new HashMap<>(); // owner -> buff potions still to throw (one Null throws them all)
    private static boolean pureNull(Bot b) { return b.type == Type.NULL && !b.herald; }
    private static final List<Gate> GATES = new ArrayList<>();
    private static final Random RANDOM = new Random();
    /** How sloppy the bots are: 0 = flawless (the old behaviour), 1 = a decent player, 2+ = a messy one. /bot sloppy <0-5>. */
    private static volatile double sloppy = 1.6;
    // gray banner with: masoned, base gradient, gradient, bend, white roundel, indented bordure
    private static final String NULL_SHIELD = "shield[base_color=\"gray\",banner_patterns=["
        + "{pattern:\"minecraft:bricks\",color:\"black\"},"
        + "{pattern:\"minecraft:gradient_up\",color:\"black\"},"
        + "{pattern:\"minecraft:gradient\",color:\"black\"},"
        + "{pattern:\"minecraft:stripe_downright\",color:\"black\"},"
        + "{pattern:\"minecraft:circle\",color:\"white\"},"
        + "{pattern:\"minecraft:curly_border\",color:\"black\"}],"
        + "enchantments={\"minecraft:unbreaking\":3,\"minecraft:mending\":1}]";
    // solid black skin, served from this project's GitHub repo (null.png must be on the main branch)
    private static final String NULL_SKIN = "https://raw.githubusercontent.com/ItzCley/homebase-free-copy/main/null.png";

    private BotManager() {}

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(BotManager::tick);
        // Nulls step out of portals: no "joined the game" / "left the game" in chat for them
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.ALLOW_GAME_MESSAGE.register((server, message, overlay) -> !isNullJoinOrLeave(message));
        // take the temporary portals down before the world saves
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { BOTS.values().forEach(BotManager::dropBuilt); closeAllGates(); });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { BOTS.clear(); HELPER.clear(); TASKS.clear(); DIED.clear(); CALM.clear(); WITHER_OK.clear(); WIND_LAST.clear(); NEXT_POT.clear(); BUFF_LEFT.clear(); });
        // the herald answers when his owner talks in chat
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> onChat(sender, message.getSignedContent()));
    }

    private static boolean isNullJoinOrLeave(Text message) {
        if (!(message.getContent() instanceof net.minecraft.text.TranslatableTextContent t)) return false;
        String key = t.getKey();
        if (!key.startsWith("multiplayer.player.joined") && !key.equals("multiplayer.player.left")) return false;
        if (t.getArgs().length == 0) return false;
        Object a = t.getArgs()[0];
        String name = a instanceof Text tx ? tx.getString() : String.valueOf(a);
        if (key.equals("multiplayer.player.left") && DIED.contains(name)) return false; // a Null that died does leave with a message
        Bot b = BOTS.get(name);
        return b != null && b.type == Type.NULL;
    }

    // ---------- chat style ----------

    public static Text msg(String body) {
        return Text.empty()
            .append(Text.literal("✦ AnySMP ").styled(st -> st.withColor(0xFFD2A0).withBold(true)))
            .append(Text.literal("» ").styled(st -> st.withColor(0xAAAAAA)))
            .append(Text.literal(body).styled(st -> st.withColor(0x55E6C8)));
    }

    private static void say(ServerCommandSource src, String body) { src.sendFeedback(() -> msg(body), false); }

    // ---------- commands ----------

    public static void registerCommands(CommandDispatcher<ServerCommandSource> dispatcher, Predicate<ServerCommandSource> allowed) {
        LiteralArgumentBuilder<ServerCommandSource> bot = CommandManager.literal("bot").requires(allowed)
            .executes(c -> {
                say(c.getSource(), "/bot spawn <type|wraith [null]>, /bot follow|attack|shield|jump|walk|run|stop, /bot slayer attack, /bot clear");
                return 1; });

        LiteralArgumentBuilder<ServerCommandSource> spawn = CommandManager.literal("spawn");
        for (Type t : Type.values()) if (t != Type.MAFIA && t != Type.WRAITH) spawn.then(CommandManager.literal(t.id()).executes(c -> {
            ServerCommandSource src = c.getSource();
            if (!carpetPresent(src.getServer())) { say(src, "Bots need the Carpet mod on this server."); return 0; }
            ServerPlayerEntity p = src.getPlayerOrThrow();
            ServerWorld w = (ServerWorld) p.getEntityWorld();
            Vec3d here = new Vec3d(p.getX(), p.getY(), p.getZ());
            if (t == Type.NULL) {
                // the Null always steps out of a nether portal
                Vec3d f = cardinal(p.getYaw());
                emerge(w, here.add(f.multiply(4)), f.multiply(-1), p.getNameForScoreboard(), -1);
            } else spawn(src.getServer(), w, here, p.getNameForScoreboard(), t);
            return 1; }));
        // /bot spawn mafia [1-5]
        LiteralArgumentBuilder<ServerCommandSource> mafia = CommandManager.literal("mafia")
            .executes(c -> spawnMafia(c.getSource(), 1));
        for (int r = 1; r <= 5; r++) {
            int rank = r;
            mafia.then(CommandManager.literal(Integer.toString(r)).executes(c -> spawnMafia(c.getSource(), rank)));
        }
        spawn.then(mafia);
        // /bot spawn wraith [null]: elytra fighter (spear runs and mace dives); "null" dresses it as a Null with green rib trims
        LiteralArgumentBuilder<ServerCommandSource> wraith = CommandManager.literal("wraith").executes(c -> spawnWraith(c.getSource(), false));
        wraith.then(CommandManager.literal("null").executes(c -> spawnWraith(c.getSource(), true)));
        spawn.then(wraith);
        // /bot spawn herald: the horn's herald as a companion (stays near you, flies with an elytra, watches fights, chats)
        // /bot spawn commander [letter | count]: "commander" = the plain one; a letter makes "____W____"; a number spawns that many
        for (String lit : new String[]{"commander", "herald"})
            spawn.then(CommandManager.literal(lit)
                .executes(c -> spawnCommanders(c.getSource(), null))
                .then(CommandManager.argument("which", com.mojang.brigadier.arguments.StringArgumentType.word())
                    .executes(c -> spawnCommanders(c.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "which")))));
        bot.then(spawn);
        // /bot commanders <1-27>: how many commanders the Null Horn brings (the plain one, then ____A____ and so on)
        bot.then(CommandManager.literal("commanders").then(CommandManager.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 27))
            .executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "count");
                COMMANDER_COUNT.put(p.getNameForScoreboard(), n);
                say(c.getSource(), "The horn brings " + n + " commander" + (n == 1 ? "" : "s") + " now.");
                return n; })));
        // /bot sloppy <0-5>: how many mistakes the bots make (0 = flawless)
        bot.then(CommandManager.literal("sloppy").then(CommandManager.argument("level", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0, 5))
            .executes(c -> {
                sloppy = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "level");
                say(c.getSource(), "Bots are now " + (sloppy == 0 ? "flawless" : "sloppy at level " + sloppy) + " (0 = flawless, 1.6 = default, 5 = a mess).");
                return 1; })));
        // /bot calm: same as pressing K
        bot.then(CommandManager.literal("calm").executes(c -> {
            ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
            boolean on = toggleCalm(c.getSource().getServer(), p);
            say(c.getSource(), on ? "Bots are calm: they stop fighting and just walk around." : "Bots can fight again.");
            return 1; }));

        for (Mode m : Mode.values()) bot.then(CommandManager.literal(m.name().toLowerCase(Locale.ROOT)).executes(c -> {
            int n = setMode(c.getSource().getServer(), m, null);
            say(c.getSource(), n + " bot(s): " + m.name().toLowerCase(Locale.ROOT) + ".");
            return n; }));

        bot.then(CommandManager.literal("slayer").then(CommandManager.literal("attack").executes(c -> {
            int n = setMode(c.getSource().getServer(), Mode.ATTACK, Type.SLAYER);
            say(c.getSource(), n + " slayer(s) are going after everyone.");
            return n; })));

        bot.then(CommandManager.literal("clear").executes(c -> {
            say(c.getSource(), "Removed " + clear(c.getSource().getServer()) + " bot(s).");
            return 1; }));

        dispatcher.register(bot);
    }

    private static int spawnWraith(ServerCommandSource src, boolean nullLook) {
        ServerPlayerEntity p = src.getPlayer();
        if (p == null) return 0;
        MinecraftServer srv = src.getServer();
        Bot b = new Bot(newName(srv, nullLook ? Type.NULL : Type.WRAITH), p.getNameForScoreboard(), Type.WRAITH);
        b.nullLook = nullLook;
        BOTS.put(b.name, b);
        summon(srv, (ServerWorld) p.getEntityWorld(), new Vec3d(p.getX(), p.getY(), p.getZ()), b.name);
        return 1;
    }

    /** /bot spawn commander [W | 3]: no argument = the next free commander; a letter = that one (____W____); a number = that many. */
    private static int spawnCommanders(ServerCommandSource src, String which) {
        ServerPlayerEntity p = src.getPlayer();
        if (p == null) return 0;
        MinecraftServer srv = src.getServer();
        List<String> names = new ArrayList<>();
        if (which == null) names = freeCommanderNames(srv, 1);
        else if (which.matches("[0-9]{1,2}")) names = freeCommanderNames(srv, Math.min(27, Integer.parseInt(which)));
        else if (which.matches("[A-Za-z]")) {
            String n = commanderName(which.charAt(0));
            if (!BOTS.containsKey(n) && srv.getPlayerManager().getPlayer(n) == null) names.add(n);
        } else { say(src, "Use a letter (A-Z) or a number (1-27): /bot spawn commander W"); return 0; }
        if (names.isEmpty()) { say(src, "That commander is already here."); return 0; }
        Vec3d f = cardinal(p.getYaw());
        Vec3d side = new Vec3d(-f.z, 0, f.x);
        int i = 0;
        for (String name : names) {
            Bot b = new Bot(name, p.getNameForScoreboard(), Type.NULL);
            b.herald = true;
            b.companion = true;
            b.mode = Mode.STOP;
            b.hornWait = 0;
            b.life = -1;
            b.cFlyCd = 200 + 60 * i;
            BOTS.put(b.name, b);
            double off = ((i + 1) / 2) * 1.6 * (i % 2 == 1 ? 1 : -1);
            summon(srv, (ServerWorld) p.getEntityWorld(), new Vec3d(p.getX(), p.getY(), p.getZ()).add(f.multiply(2)).add(side.multiply(off)), b.name);
            i++;
        }
        return names.size();
    }

    /** K calms only Nulls: the owner's other bots (mafia, slayers, ...) keep fighting as usual. */
    private static boolean isCalm(Bot b) { return b.type == Type.NULL && CALM.contains(b.owner); }

    /** K: the owner's Nulls stop fighting and just walk around him. Press again to undo. */
    public static boolean toggleCalm(MinecraftServer s, ServerPlayerEntity owner) {
        String key = owner.getNameForScoreboard();
        boolean on = CALM.add(key);
        if (!on) CALM.remove(key);
        if (on) for (Bot b : BOTS.values()) {
            if (b.herald || b.type != Type.NULL || !b.owner.equals(key)) continue; // only the owner's Nulls calm down
            b.moving = false; b.busy = 0; b.swapBack = 0; b.resprint = 0; b.critWait = 0; b.strafe = "";
            b.guarding = false; b.airGuard = false; b.lock = null; b.stun = 0; b.dodgeTicks = 0; b.wanderTo = null; b.walking = false;
            if (!b.joined) continue;
            act(s, b, "stop");
            act(s, b, "hotbar " + WEAPON);
        }
        return on;
    }

    /** Formation shapes: 0 = off, 1 = box, 2 = ring. */
    public static int formationShape(ServerPlayerEntity owner) {
        String key = owner.getNameForScoreboard();
        return !FORMATION.contains(key) ? 0 : FORM_BOX.getOrDefault(key, true) ? 1 : 2;
    }

    /** J: the owner's Nulls (not the commanders) swap between the box and the ring: off -> box -> ring -> box -> ... Returns the new shape. */
    public static int swapFormation(MinecraftServer s, ServerPlayerEntity owner) {
        return setFormation(s, owner, formationShape(owner) == 1 ? 2 : 1);
    }

    /** Puts the owner's Nulls into a shape (0 = release them, 1 = box, 2 = ring). New Nulls that arrive later join it too. */
    public static int setFormation(MinecraftServer s, ServerPlayerEntity owner, int shape) {
        String key = owner.getNameForScoreboard();
        if (shape == 0) FORMATION.remove(key);
        else { FORMATION.add(key); FORM_BOX.put(key, shape == 1); }
        assignFormation(s, key, shape != 0, shape != 2);
        return shape;
    }

    /** Spreads the owner's Nulls (not the herald) evenly along the box / ring; also called when a new Null arrives mid-formation. */
    private static void assignFormation(MinecraftServer s, String key, boolean on, boolean box) {
        List<Bot> mine = new ArrayList<>();
        for (Bot b : BOTS.values()) if (b.type == Type.NULL && !b.herald && b.owner.equals(key)) mine.add(b);
        int n = mine.size();
        for (int i = 0; i < n; i++) {
            Bot b = mine.get(i);
            b.formation = on;
            b.formBox = box;
            b.formHalf = box ? Math.max(2.0, n * 0.2) : Math.max(2.5, n * 1.6 / (2 * Math.PI)); // half a side, or the ring's radius: tight around the owner, about 1.6 blocks between Nulls
            b.formAngle = box ? i / (double) n : i * (2 * Math.PI / n);
            if (!on && b.joined) { act(s, b, "stop"); b.guarding = false; b.moving = false; b.wanderTo = null; }
        }
    }

    /** A spot on the sides of a square (half = half the side length), u = 0..1 once around. */
    private static Vec3d boxPoint(double u, double half) {
        double side = 2 * half, d = (u - Math.floor(u)) * 4 * side;
        if (d < side) return new Vec3d(-half + d, 0, -half);
        if (d < 2 * side) return new Vec3d(half, 0, -half + (d - side));
        if (d < 3 * side) return new Vec3d(half - (d - 2 * side), 0, half);
        return new Vec3d(-half, 0, half - (d - 3 * side));
    }

    private static int spawnMafia(ServerCommandSource src, int rank) {
        if (!carpetPresent(src.getServer())) { say(src, "Bots need the Carpet mod on this server."); return 0; }
        ServerPlayerEntity p = src.getPlayer();
        if (p == null) return 0;
        Bot b = spawn(src.getServer(), (ServerWorld) p.getEntityWorld(), new Vec3d(p.getX(), p.getY(), p.getZ()), p.getNameForScoreboard(), Type.MAFIA);
        b.rank = rank;
        return 1;
    }

    private static int setMode(MinecraftServer s, Mode m, Type only) {
        int n = 0;
        for (Bot b : BOTS.values()) {
            if (b.herald || only != null && b.type != only) continue;
            b.script.clear(); b.lookGoal = null; b.mode = m; b.moving = false; b.busy = 0; b.swapBack = 0; b.resprint = 0; b.critWait = 0; b.strafe = ""; n++;
            if (b.flyTicks > 0) { b.flyTicks = 0; chestplate(s, b); }
            if (!b.joined) continue;
            act(s, b, "stop");
            act(s, b, "hotbar " + WEAPON);
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(b.name);
            if (p == null) continue;
            boolean holdsTotem = p.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);
            if (m == Mode.SHIELD) {
                if (holdsTotem) b.totems++; // put it back in the bag
                offhand(s, b, b.type == Type.NULL ? NULL_SHIELD : "shield");
            } else if (b.type != Type.NULL && p.getOffHandStack().isOf(Items.SHIELD)) offhand(s, b, "air");
            b.guarding = false;
        }
        return n;
    }

    /** Bots no longer need Carpet; kept so older callers still work. */
    public static boolean carpetPresent(MinecraftServer s) { return true; }

    private static void run(MinecraftServer s, String cmd) {
        s.getCommandManager().parseAndExecute(s.getCommandSource().withSilent(), cmd);
    }

    private static void act(MinecraftServer s, Bot b, String action) {
        if (s.getPlayerManager().getPlayer(b.name) instanceof BotPlayer bp) bp.act(action);
    }

    // ---------- spawning ----------

    private static String newName(MinecraftServer s, Type t) {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789___";
        String name;
        do {
            if (t == Type.NULL) {
                StringBuilder sb = new StringBuilder("_");
                for (int i = 0; i < 11; i++) sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
                name = sb.toString();
            } else name = playerName();
        } while (BOTS.containsKey(name) || s.getPlayerManager().getPlayer(name) != null);
        return name;
    }

    /** Made-up gamer tags (not copied from real accounts). Always within the 16 character limit. */
    private static String playerName() {
        String[] start = {"Vex", "Kyro", "Zeph", "Nyx", "Riven", "Frost", "Lumi", "Drax", "Pixel", "Mako", "Sorin", "Quill", "Astro", "Blaze", "Echo", "Juno"};
        String[] end = {"ify", "zz", "ito", "wave", "fps", "plays", "pvp", "ix", "core", "byte", "ly", "on"};
        String n = pick(start) + pick(end);
        switch (RANDOM.nextInt(6)) {
            case 0 -> n = n.toLowerCase(Locale.ROOT);
            case 1 -> n = n + RANDOM.nextInt(100);
            case 2 -> n = "x" + n + "_";
            case 3 -> n = "its" + n;
            case 4 -> n = n.toLowerCase(Locale.ROOT) + "_" + (RANDOM.nextInt(90) + 10);
            default -> {}
        }
        return n.length() > 16 ? n.substring(0, 16) : n;
    }

    /** Skins (Mojang account names, applied with SkinRestorer). Edit this list to change which skins bots can get. */
    private static final String[] SKINS = {"Notch", "jeb_", "Dinnerbone", "Grumm", "Searge", "Dream", "GeorgeNotFound", "Sapnap",
        "TommyInnit", "Tubbo_", "WilburSoot", "Skeppy", "BadBoyHalo", "Punz", "Quackity", "Ranboo", "Fundy", "Ph1LzA",
        "CaptainSparklez", "DanTDM", "Stampy", "TheDiamondMinecart", "Grian", "MumboJumbo", "Xisuma", "Etho", "Pearlescent_Moon"};

    /** A random skin that no other living bot has, if possible. */
    private static String randomSkin() {
        Set<String> used = new HashSet<>();
        for (Bot o : BOTS.values()) if (o.skin != null) used.add(o.skin);
        List<String> free = new ArrayList<>();
        for (String k : SKINS) if (!used.contains(k)) free.add(k);
        return free.isEmpty() ? pick(SKINS) : free.get(RANDOM.nextInt(free.size()));
    }

    private static String pick(String[] options) { return options[RANDOM.nextInt(options.length)]; }

    private static void summon(MinecraftServer s, ServerWorld w, Vec3d at, String name) {
        BotPlayer.spawn(s, w, name, at);
    }

    private static Bot spawn(MinecraftServer s, ServerWorld w, Vec3d at, String owner, Type t) {
        Bot b = new Bot(newName(s, t), owner, t);
        if (t == Type.NULL) { // the first 2 Nulls of an owner are Generals: netherite flow trim everywhere, redstone flow on the chestplate
            int generals = 0;
            for (Bot o : BOTS.values()) if (o.general && o.owner.equals(owner)) generals++;
            if (generals < 2) b.general = true;
        }
        BOTS.put(b.name, b);
        summon(s, w, at, b.name);
        if (t == Type.NULL && FORMATION.contains(owner)) assignFormation(s, owner, true, FORM_BOX.getOrDefault(owner, true));
        return b;
    }

    // ---------- the Null Horn sequence ----------

    /**
     * A portal opens behind the player and "_________" steps out and blows a Dream horn. Then portals open
     * further back and the Nulls come out of them. The {@code pos} argument is no longer used.
     */
    public static void nullPortal(ServerWorld w, Vec3d pos, String owner) {
        ServerPlayerEntity p = w.getServer().getPlayerManager().getPlayer(owner);
        if (p == null) return;
        Vec3d f = cardinal(p.getYaw());
        Vec3d at = new Vec3d(p.getX(), p.getY(), p.getZ()).subtract(f.multiply(4));
        Bot present = null;
        for (Bot c : commandersOf(owner)) if (c.companion) { present = c; break; }
        if (present != null) { // a commander is already here: no portal for him, he just blows the horn again
            present.hornPending = true;
            present.hornAt = at; present.hornDir = f;
            return;
        }
        int want = COMMANDER_COUNT.getOrDefault(owner, 1);
        List<String> names = freeCommanderNames(w.getServer(), want);
        if (names.isEmpty()) return;
        Vec3d side = new Vec3d(-f.z, 0, f.x);
        for (int i = 0; i < names.size(); i++) {
            final String name = names.get(i);
            final boolean lead = i == 0; // only the first one blows the horn (the Nulls come once), the others just walk out and stay
            double off = ((i + 1) / 2) * 4.0 * (i % 2 == 1 ? 1 : -1);
            Vec3d door = openGate(w, at.add(side.multiply(off)), f, 300);
            later(30 + 4 * i, () -> {
                MinecraftServer s = w.getServer();
                if (BOTS.containsKey(name) || s.getPlayerManager().getPlayer(name) != null) return;
                Bot b = new Bot(name, owner, Type.NULL);
                b.herald = true;
                b.mode = Mode.STOP;
                b.forward = f;
                b.portal = door;
                b.stepOut = 16;
                b.life = -1;
                if (!lead) { b.hornWait = 0; b.leaveWait = 30; }
                BOTS.put(b.name, b);
                summon(s, w, door, b.name);
            });
        }
    }

    private static void nullsArrive(ServerWorld w, Vec3d herald, Vec3d f, String owner) {
        Vec3d side = new Vec3d(-f.z, 0, f.x);
        for (int i = -1; i <= 1; i++)
            emerge(w, herald.subtract(f.multiply(6)).add(side.multiply(i * 5)), f, owner, -1); // -1 = never despawn
    }

    /** Opens a portal, then a Null walks out of it. */
    private static void emerge(ServerWorld w, Vec3d at, Vec3d f, String owner, int life) {
        Vec3d door = openGate(w, at, f, 120);
        later(30, () -> {
            Bot b = spawn(w.getServer(), w, door, owner, Type.NULL); // appears in the portal ...
            b.mode = Mode.ATTACK;
            b.life = life;
            b.forward = f;
            b.portal = door;
            b.stepOut = 16;                                           // ... and walks out of it
        });
    }

    private static Vec3d cardinal(float yaw) {
        Vec3d d = Vec3d.fromPolar(0, yaw);
        return Math.abs(d.x) > Math.abs(d.z) ? new Vec3d(Math.signum(d.x), 0, 0) : new Vec3d(0, 0, Math.signum(d.z));
    }

    /**
     * A temporary vanilla-looking nether portal: obsidian frame 4 wide x 5 tall, opening 2 wide x 3 tall, standing on the
     * ground with the bottom row of the frame in the ground. Whatever it replaces (grass, dirt, plants, ...) is put back
     * when it closes. Chests and other block entities, and unbreakable blocks, are never touched.
     */
    private static Vec3d openGate(ServerWorld w, Vec3d at, Vec3d f, int ticks) {
        boolean alongZ = Math.abs(f.x) > 0.5;
        BlockState portal = Blocks.NETHER_PORTAL.getDefaultState()
            .with(NetherPortalBlock.AXIS, alongZ ? Direction.Axis.Z : Direction.Axis.X);
        BlockPos base = BlockPos.ofFloored(at);
        Gate gate = new Gate(w, ticks);
        for (int y = -1; y <= 3; y++) for (int i = -1; i <= 2; i++) {
            BlockPos pos = alongZ ? base.add(0, y, i) : base.add(i, y, 0);
            BlockState old = w.getBlockState(pos);
            if (w.getBlockEntity(pos) != null || old.getHardness(w, pos) < 0) continue;
            boolean frame = y == -1 || y == 3 || i == -1 || i == 2;
            // flags 18: send to players, but no neighbour updates, so the portal does not pop
            w.setBlockState(pos, frame ? Blocks.OBSIDIAN.getDefaultState() : portal, 18);
            gate.placed.put(pos.toImmutable(), old);
        }
        GATES.add(gate);
        w.spawnParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 1.5, at.z, 80, 0.8, 1.2, 0.8, 0.1);
        // the middle of the 2x3 opening, on the floor: this is where the ones stepping out of it appear
        return alongZ ? new Vec3d(base.getX() + 0.5, base.getY(), base.getZ() + 1.0)
                      : new Vec3d(base.getX() + 1.0, base.getY(), base.getZ() + 0.5);
    }

    private static void closeGate(Gate g) {
        for (Map.Entry<BlockPos, BlockState> e : g.placed.entrySet()) {
            BlockState now = g.world.getBlockState(e.getKey());
            if (now.isOf(Blocks.OBSIDIAN) || now.isOf(Blocks.NETHER_PORTAL)) g.world.setBlockState(e.getKey(), e.getValue(), 18);
        }
    }

    private static void closeAllGates() {
        GATES.forEach(BotManager::closeGate);
        GATES.clear();
    }

    private static void later(int ticks, Runnable action) { TASKS.add(new Task(new int[]{ticks}, action)); }

    private static void tickEvents() {
        List<Task> due = new ArrayList<>();
        TASKS.removeIf(t -> --t.left()[0] <= 0 && due.add(t));
        due.forEach(t -> t.action().run());
        GATES.removeIf(g -> {
            if (--g.left > 0) return false;
            closeGate(g);
            return true;
        });
    }

    /** The Totem Of Null popped: every Null (and the herald) falls into the void. Returns how many there were. */
    public static int voidNulls(MinecraftServer s) {
        TASKS.clear(); // Nulls that are still stepping out of a portal never arrive
        int n = 0;
        for (Bot b : new ArrayList<>(BOTS.values())) {
            if (b.type != Type.NULL) continue;
            n++;
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(b.name);
            if (p != null) toVoid(p);
        }
        return n;
    }

    private static final String CONTENTS_BUFF = "custom_color:5635925,custom_effects:[{id:\"minecraft:strength\",amplifier:1,duration:3600},{id:\"minecraft:speed\",amplifier:0,duration:3600},{id:\"minecraft:fire_resistance\",amplifier:0,duration:3600}]";

    /** G / Y keybinds: the nearest Null that is not busy helping comes over to {@code owner} (kind: "buff" or "turtle"). */
    public static boolean requestHelp(MinecraftServer s, ServerPlayerEntity owner, String kind) {
        Bot b = helperFor(s, owner, (ServerWorld) owner.getEntityWorld());
        if (b == null || !b.help.isEmpty()) return false;
        if (kind.equals("buff")) {
            ArrayDeque<String> q = BUFF_LEFT.computeIfAbsent(owner.getNameForScoreboard(), k -> new ArrayDeque<>());
            if (q.isEmpty()) { q.add("strength"); q.add("speed"); q.add("fire"); } // one potion each, all thrown by the same Null, one after the other
        }
        b.help = kind;
        b.helpTime = 0;
        b.helpWait = 20 + RANDOM.nextInt(25); b.helpReact = 10 + RANDOM.nextInt(25);
        return true;
    }

    /** The one Null that does the potting for this owner: picked at random (not the nearest) and kept until it leaves, runs out of potions or takes too long. */
    private static final Map<String, String> HELPER = new HashMap<>();

    private static Bot helperFor(MinecraftServer s, ServerPlayerEntity owner, ServerWorld w) {
        String key = owner.getNameForScoreboard();
        List<Bot> pool = new ArrayList<>();
        for (Bot b : BOTS.values()) {
            if (b.type != Type.NULL || b.herald || !b.joined || b.stepOut > 0 || !b.owner.equals(key)) continue;
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(b.name);
            if (p == null || !p.isAlive() || p.getEntityWorld() != w || p.squaredDistanceTo(owner) > 64 * 64) continue;
            pool.add(b);
        }
        if (pool.isEmpty()) return null;
        Bot cur = BOTS.get(HELPER.get(key));
        if (cur != null && pool.contains(cur)) return cur;
        Bot pick = pool.get(RANDOM.nextInt(pool.size()));
        HELPER.put(key, pick.name);
        return pick;
    }

    private static Bot nearestNull(MinecraftServer s, ServerPlayerEntity owner, ServerWorld w, boolean notBusy) {
        Bot best = null;
        double bd = 40 * 40;
        for (Bot b : BOTS.values()) {
            if (b.type != Type.NULL || b.herald || !b.joined || b.stepOut > 0 || !b.owner.equals(owner.getNameForScoreboard())) continue;
            if (notBusy && !b.help.isEmpty()) continue;
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(b.name);
            if (p == null || !p.isAlive() || p.getEntityWorld() != w) continue;
            double d = p.squaredDistanceTo(owner);
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    private static boolean inCobweb(ServerWorld w, ServerPlayerEntity p) {
        return w.getBlockState(p.getBlockPos()).isOf(Blocks.COBWEB)
            || w.getBlockState(BlockPos.ofFloored(p.getX(), p.getEyeY(), p.getZ())).isOf(Blocks.COBWEB);
    }

    /** Launch velocity for a thrown potion (speed 0.5, gravity 0.05, drag 0.99) from {@code from} to {@code to}; null if out of reach. */
    private static Vec3d potionVelocity(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dz = to.z - from.z, dy = to.y - from.y, h = Math.hypot(dx, dz);
        double bestA = Double.NaN, bestErr = 0.6;
        for (double a = -30; a <= 70; a += 0.5) {
            double rad = Math.toRadians(a), x = 0, y = 0, vx = 0.5 * Math.cos(rad), vy = 0.5 * Math.sin(rad);
            for (int t = 0; t < 80; t++) {
                double px = x, py = y;
                x += vx; y += vy;
                vx *= 0.99; vy = vy * 0.99 - 0.05;
                if (y <= dy && vy < 0) {
                    double hit = px + (x - px) * ((py - dy) / (py - y));
                    if (Math.abs(hit - h) < bestErr) { bestErr = Math.abs(hit - h); bestA = a; }
                    break;
                }
            }
        }
        if (Double.isNaN(bestA)) return null;
        double c = 0.5 * Math.cos(Math.toRadians(bestA)), n = h < 0.05 ? 0 : 1 / h;
        return new Vec3d(dx * n * c, 0.5 * Math.sin(Math.toRadians(bestA)), dz * n * c);
    }

    /**
     * A Null helps its owner like a player: the closest Null runs over, turns to the owner, waits a moment (reaction time) and
     * then throws a real arcing potion (healing, Turtle Master, the buffs) or, when the owner is stuck in a cobweb, pours water on it.
     * Returns true while it is busy with that.
     */
    private static boolean helpOwner(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
        if (owner == null || owner.getEntityWorld() != w || !owner.isAlive() || owner.isCreative()) { b.help = ""; return false; }
        if (b.help.isEmpty()) {
            if (b.helpCd > 0 || b.stepOut > 0 || helperFor(s, owner, w) != b) return false; // only one (random) Null helps
            if (inCobweb(w, owner)) b.help = "water";
            else if (owner.getHealth() <= 12 && b.ownerPotCd <= 0) b.help = "heal";
            else if (owner.getHealth() <= 12 && b.turtleCd <= 0) b.help = "turtle";
            else if (!BUFF_LEFT.getOrDefault(b.owner, new ArrayDeque<>()).isEmpty()) b.help = "buff";
            else return false;
            b.helpTime = 0;
            b.helpWait = 20 + RANDOM.nextInt(25); b.helpReact = 10 + RANDOM.nextInt(25);
        }
        if (b.helpReact > 0) { b.helpReact--; return true; } // notices a moment later, like a player would
        boolean water = b.help.equals("water");
        if (++b.helpTime > (b.help.equals("mend") ? 1200 : 200) || water && !inCobweb(w, owner)) { // took too long, or the owner is free already
            b.help = "";
            HELPER.remove(b.owner);
            b.helpCd = 40;
            chase(s, b, false);
            return false;
        }
        Vec3d aim = new Vec3d(owner.getX(), owner.getY() + (water ? 0.3 : 1.0), owner.getZ());
        double d = Math.sqrt(bot.squaredDistanceTo(owner));
        if (d > (water ? 3.0 : 4.5)) { // run over to the owner
            smoothLook(bot, new Vec3d(owner.getX(), owner.getEyeY(), owner.getZ()), 25f);
            if (b.walking) { b.walking = false; act(s, b, "sprint"); }
            chase(s, b, true);
            hop(s, b, bot, d > 6);
            return true;
        }
        chase(s, b, false);
        smoothLook(bot, aim, 25f);
        if (--b.helpWait > 0) return true; // turning, taking the item out
        if (!water && airborne(owner)) return true; // no potion while the owner is in the air: wait until they land
        Vec3d hand = new Vec3d(bot.getX(), bot.getEyeY() - 0.1, bot.getZ());
        if (b.help.equals("mend")) { // a real experience bottle at the owner's feet, then another a moment later until the armour is mended
            net.minecraft.item.ItemStack xp = bot.getInventory().getStack(24);
            if (!xp.isOf(Items.EXPERIENCE_BOTTLE)) { b.help = ""; HELPER.remove(b.owner); b.helpCd = 200; b.mendRounds = 0; return true; } // out of bottles
            xp.decrement(1);
            Vec3d feet = new Vec3d(owner.getX(), owner.getY() + 0.1, owner.getZ());
            Vec3d v = feet.subtract(hand).normalize().multiply(0.45).add(0, 0.18, 0);
            run(s, String.format(Locale.ROOT, "execute in %s run summon minecraft:experience_bottle %.2f %.2f %.2f {Motion:[%.4f,%.4f,%.4f]}",
                w.getRegistryKey().getValue(), hand.x, hand.y, hand.z, v.x, v.y, v.z));
            w.playSound(null, bot.getX(), bot.getY(), bot.getZ(), net.minecraft.sound.SoundEvents.ENTITY_EXPERIENCE_BOTTLE_THROW, net.minecraft.sound.SoundCategory.PLAYERS, 0.5f, 0.4f);
            bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            b.helpWait = 6;
            if (++b.mendRounds < 80 && armorFraction(owner) < 0.999f) return true; // bottles until it is really full
            b.mendRounds = 0;
            b.help = "";
            HELPER.remove(b.owner);
            b.helpCd = 30;
            return true;
        }
        if (water) {
            Vec3d at = new Vec3d(owner.getX(), owner.getY() + 0.3, owner.getZ());
            b.lookGoal = at; b.lookSpeed = 30f;
            step(b, react(), () -> act(s, b, "hotbar " + WATER));
            step(b, turnTicks(bot, at, 30f) + 2, () -> {
                BlockPos feet = owner.getBlockPos();
                List<BlockPos> poured = new ArrayList<>();
                for (BlockPos pos : new BlockPos[]{feet, feet.up()})
                    if (w.getBlockState(pos).isOf(Blocks.COBWEB)) { w.setBlockState(pos, Blocks.WATER.getDefaultState()); poured.add(pos.toImmutable()); }
                w.playSound(null, owner.getX(), owner.getY(), owner.getZ(), net.minecraft.sound.SoundEvents.ITEM_BUCKET_EMPTY, net.minecraft.sound.SoundCategory.PLAYERS, 1f, 1f);
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                later(25 + RANDOM.nextInt(10), () -> { // the Null takes the water back
                    for (BlockPos pos : poured) if (w.getBlockState(pos).isOf(Blocks.WATER)) w.setBlockState(pos, Blocks.AIR.getDefaultState());
                });
            });
            step(b, 4, () -> act(s, b, "hotbar " + WEAPON));
            b.helpCd = 60;
        } else {
            if (s.getTicks() < NEXT_POT.getOrDefault(b.owner, 0)) { b.helpWait = 1; return true; } // one potion at a time: they take turns
            String kind = b.help;
            if (kind.equals("buff")) { ArrayDeque<String> q = BUFF_LEFT.get(b.owner); kind = q == null || q.isEmpty() ? "" : q.poll(); }
            int idx = kind.isEmpty() ? -1 : findPotion(bot, kind);
            if (idx < 0) { b.help = ""; HELPER.remove(b.owner); b.helpCd = 100; return true; } // that potion is used up
            Vec3d v = potionVelocity(hand, aim);
            if (v == null) v = aim.subtract(hand).normalize().multiply(0.5); // should not happen within 4.5 blocks
            float yaw = (float) (Math.atan2(aim.z - hand.z, aim.x - hand.x) * 180.0 / Math.PI) - 90f;
            float pitch = throwPitch(Math.toDegrees(Math.atan2(v.y, Math.hypot(v.x, v.z))));
            Vec3d goal = bot.getEyePos().add(lookVec(yaw, pitch).multiply(10));
            b.lookGoal = goal; b.lookSpeed = 28f;
            final int slotIdx = idx;
            // a real potion: out of the inventory into the hand, aimed, thrown with a right click
            step(b, react(), () -> { swapSlots(bot, slotIdx, PEARL - 1); act(s, b, "hotbar " + PEARL); });
            step(b, turnTicks(bot, goal, 28f) + 2, () -> act(s, b, "use once"));
            step(b, 5, () -> act(s, b, "hotbar " + WEAPON));
            NEXT_POT.put(b.owner, s.getTicks() + 20 + RANDOM.nextInt(10));
            if (b.help.equals("heal")) b.ownerPotCd = 50;
            if (b.help.equals("turtle")) b.turtleCd = 300;
            b.helpCd = 30;
            // one Null does all the potting: it throws the rest of the buffs itself, and it stays the owner's helper afterwards
            if (b.help.equals("buff") && !BUFF_LEFT.getOrDefault(b.owner, new ArrayDeque<>()).isEmpty()) {
                b.helpTime = 0; b.helpReact = 0; b.helpWait = 8 + RANDOM.nextInt(8);
            } else b.help = "";
            return true;
        }
        bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        b.help = "";
        HELPER.remove(b.owner);
        b.busy = 6;
        return true;
    }

    /** H keybind: a random Null comes over and throws experience bottles at the owner's feet. -1 = no free Null, 0 = nothing to mend, else damaged pieces. */
    public static int mendOwner(MinecraftServer s, ServerPlayerEntity owner) {
        ServerWorld w = (ServerWorld) owner.getEntityWorld();
        Bot b = helperFor(s, owner, w);
        if (b == null || !b.help.isEmpty()) return -1;
        int n = 0;
        for (net.minecraft.entity.EquipmentSlot sl : ARMOR) {
            net.minecraft.item.ItemStack st = owner.getEquippedStack(sl);
            if (!st.isEmpty() && st.isDamageable() && !st.isOf(Items.ELYTRA) && st.getDamage() > 0) n++;
        }
        if (n == 0) return 0;
        b.help = "mend";
        b.helpTime = 0;
        b.mendRounds = 0;
        b.helpWait = 20 + RANDOM.nextInt(25);
        b.helpReact = 10 + RANDOM.nextInt(25);
        return n;
    }

    private static final net.minecraft.entity.EquipmentSlot[] ARMOR = {
        net.minecraft.entity.EquipmentSlot.HEAD, net.minecraft.entity.EquipmentSlot.CHEST,
        net.minecraft.entity.EquipmentSlot.LEGS, net.minecraft.entity.EquipmentSlot.FEET };

    /** Fully repairs every damaged armour piece. Returns how many pieces were repaired. */
    private static int repairArmor(ServerPlayerEntity p) {
        int n = 0;
        for (net.minecraft.entity.EquipmentSlot sl : ARMOR) {
            net.minecraft.item.ItemStack st = p.getEquippedStack(sl);
            if (st.isEmpty() || !st.isDamageable() || st.isOf(Items.ELYTRA) || st.getDamage() == 0) continue;
            st.setDamage(0);
            n++;
        }
        return n;
    }

    /** Durability left of the worst armour piece, 0..1 (1 if there is no armour). */
    private static float armorFraction(ServerPlayerEntity p) {
        float min = 1f;
        for (net.minecraft.entity.EquipmentSlot sl : ARMOR) {
            net.minecraft.item.ItemStack st = p.getEquippedStack(sl);
            if (st.isEmpty() || !st.isDamageable() || st.isOf(Items.ELYTRA)) continue;
            min = Math.min(min, 1f - (float) st.getDamage() / st.getMaxDamage());
        }
        return min;
    }

    /** Nearest player this bot would fight (other bots are ignored, like in fight()). */
    private static ServerPlayerEntity nearestEnemy(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        ServerPlayerEntity best = null;
        double bd = Double.MAX_VALUE;
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            String n = p.getNameForScoreboard();
            if (p == bot || p.getEntityWorld() != w || p.isSpectator() || !p.isAlive() || p.isCreative()) continue;
            if (b.type == Type.NULL && n.equals(b.owner)) continue;
            if (BOTS.containsKey(n)) continue;
            double d = bot.squaredDistanceTo(p);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    /**
     * Low armour: if a player is close, pearl away from them, then stand still and throw experience bottles at the feet
     * (the armour has Mending) until it is fully repaired. If a player shows up while mending, go back to fighting;
     * when the armour is still low after that, pearl away and mend again. Returns true while this bot is busy with it.
     */
    private static boolean mendTick(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (b.type == Type.NAKED || b.type == Type.MAFIA || b.flyTicks > 0 || b.mode == Mode.STOP || b.mode == Mode.SHIELD) {
            b.mendTicks = 0; b.mendWait = 0;
            return false;
        }
        ServerPlayerEntity enemy = nearestEnemy(s, b, bot, w);
        double ed = enemy == null ? 999 : Math.sqrt(bot.squaredDistanceTo(enemy));
        if (b.mendTicks > 0 || b.mendWait > 0) {
            if (ed < 8 && !isCalm(b)) { // a player is here: fight, the armour check starts again after a short while
                b.mendTicks = 0; b.mendWait = 0; b.mendCd = 100; b.mendRounds = 0;
                act(s, b, "stop");
                b.moving = false;
                step(b, react(), () -> act(s, b, "hotbar " + WEAPON));
                return true;
            }
            if (b.mendWait > 0) { // the pearl is in the air
                if (--b.mendWait == 0) b.mendTicks = 80;
                return true;
            }
            // head down (a quick flick), bottle in hand, then one bottle every 3 ticks; every bottle mends the armour a good bit
            smoothLook(bot, new Vec3d(bot.getX(), bot.getY() - 2, bot.getZ()), 45f);
            if (!bot.getMainHandStack().isOf(Items.EXPERIENCE_BOTTLE)) {
                if (!bot.getInventory().getStack(HEAL - 1).isOf(Items.EXPERIENCE_BOTTLE)) hotbar(s, b, HEAL, "minecraft:experience_bottle 64");
                step(b, react(), () -> act(s, b, "hotbar " + HEAL));
                return true;
            }
            if (bot.getPitch() > 75f && b.mendTicks % 3 == 0) { act(s, b, "use once"); mendStep(bot, 30); }
            if (armorFraction(bot) >= 0.999f) b.mendTicks = 1;
            if (--b.mendTicks == 0) {
                if (armorFraction(bot) < 0.999f && ++b.mendRounds < 6) b.mendTicks = 80; // keep throwing until it is really full
                else {
                    b.mendRounds = 0;
                    step(b, react(), () -> act(s, b, "hotbar " + WEAPON));
                    b.mendCd = 60;
                }
            }
            return true;
        }
        // nobody around (or K was pressed): mend in place until everything is full; in a fight only when it gets really low
        boolean quiet = enemy == null || ed > 24 || isCalm(b);
        if (b.mendCd > 0 || armorFraction(bot) > (quiet ? 0.97f : 0.35f)) return false;
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        if (!quiet && enemy != null && ed < 16) {
            Vec3d away = new Vec3d(bot.getX() - enemy.getX(), 0, bot.getZ() - enemy.getZ());
            away = away.lengthSquared() < 0.01 ? new Vec3d(1, 0, 0) : away.normalize();
            hotbar(s, b, PEARL, "minecraft:ender_pearl 1");
            Vec3d aim = new Vec3d(bot.getX() + away.x * 30, bot.getEyeY() + 9, bot.getZ() + away.z * 30);
            b.lookGoal = aim; b.lookSpeed = 40f;
            step(b, react(), () -> act(s, b, "hotbar " + PEARL));
            step(b, turnTicks(bot, aim, 40f) + 1, () -> act(s, b, "use once"));
            step(b, 3, () -> act(s, b, "hotbar " + WEAPON));
            b.mendWait = 26;
        } else {
            b.mendTicks = 80;
        }
        return true;
    }

    /** Every bot pots itself: healing when low, Strength II when it has run out. The Null does the same for its owner. */
    private static boolean selfPot(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (b.selfPotCd > 0 || b.stun > 0 || b.flyTicks > 0) return false;
        boolean needHeal = bot.getHealth() <= 10 && b.heals > 0;
        net.minecraft.entity.effect.StatusEffectInstance st = bot.getStatusEffect(StatusEffects.STRENGTH);
        boolean needBuff = st == null || st.getAmplifier() < 1 || st.getDuration() < 200;
        if (!needHeal && !needBuff) return false;
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        Vec3d down = new Vec3d(bot.getX(), bot.getY() - 2, bot.getZ());
        b.lookGoal = down; b.lookSpeed = 45f;
        step(b, turnTicks(bot, down, 45f) + react(), () -> {
            throwPotion(s, w, bot.getX(), bot.getY() + 2.0, bot.getZ(), needHeal
                ? "potion:\"minecraft:strong_healing\""
                : "custom_color:11141120,custom_effects:[{id:\"minecraft:strength\",amplifier:1,duration:3600}]");
            bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        });
        step(b, 3, () -> {});
        if (needHeal) { b.heals--; b.selfPotCd = 30; } else b.selfPotCd = 60;
        return true;
    }

    private static void throwPotion(MinecraftServer s, ServerWorld w, double x, double y, double z, String contents) {
        run(s, String.format(Locale.ROOT,
            "execute in %s run summon minecraft:splash_potion %.2f %.2f %.2f {Item:{id:\"minecraft:splash_potion\",count:1,components:{\"minecraft:potion_contents\":{%s}}},Motion:[0.0,-0.4,0.0]}",
            w.getRegistryKey().getValue(), x, y, z, contents));
    }

    // ---------- stuck escape ----------

    /** Wants to move but does not get anywhere for a few seconds: dig, wind charge, jump or walk around. True if it started an escape. */
    private static boolean stuckCheck(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (b.type != Type.NULL || b.flyTicks > 0 || b.stepOut > 0) return false;
        if (b.stuckCd > 0) { b.stuckCd--; return false; }
        if (++b.stuckTicks < 20) return false;
        b.stuckTicks = 0;
        Vec3d now = new Vec3d(bot.getX(), bot.getY(), bot.getZ());
        if (b.lastPos != null && b.moving && b.lastPos.squaredDistanceTo(now) < 0.25) b.stuckCount++; else b.stuckCount = 0;
        b.lastPos = now;
        if (b.stuckCount < 3) return false;
        b.stuckCount = 0; b.stuckCd = 60;
        escapeStuck(s, b, bot, w);
        return true;
    }

    private static void escapeStuck(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        act(s, b, "stop");
        b.moving = false; b.strafe = "";
        int solid = solidSides(w, bot);
        BlockPos feet = bot.getBlockPos();
        Direction face = Direction.fromHorizontalDegrees(bot.getYaw());
        BlockPos hit = null;
        for (int dy = 1; dy >= 0 && hit == null; dy--) {
            BlockPos q = feet.up(dy).offset(face);
            BlockState st = w.getBlockState(q);
            if (!st.isAir() && st.getFluidState().isEmpty() && st.getHardness(w, q) >= 0 && st.getHardness(w, q) <= 5f) hit = q;
        }
        if (hit != null) { // dig through what is in the way, then walk on
            final BlockPos tgt = hit;
            Vec3d c = Vec3d.ofCenter(tgt);
            b.lookGoal = c; b.lookSpeed = 30f;
            int ticks = Math.max(8, (int) (w.getBlockState(tgt).getHardness(w, tgt) * 12));
            for (int i = 0; i < ticks; i += 4) step(b, i == 0 ? turnTicks(bot, c, 30f) + 1 : 3, () -> bot.swingHand(net.minecraft.util.Hand.MAIN_HAND));
            step(b, 3, () -> { if (!w.getBlockState(tgt).isAir()) w.breakBlock(tgt, true); });
            step(b, 2, () -> { act(s, b, "move forward"); act(s, b, "jump once"); });
            step(b, 14, () -> act(s, b, "stop"));
            return;
        }
        act(s, b, RANDOM.nextBoolean() ? "move left" : "move right"); // walk around the obstacle
        act(s, b, "jump once");
        step(b, 12, () -> act(s, b, "jump once"));
        step(b, 12, () -> act(s, b, "stop"));
    }

    // ---------- bridging ----------

    /**
     * A gap ahead (3+ blocks of nothing below the next step): the Null stops at the edge, looks at the side of the block it
     * stands on, places a block with a short delay, then walks onto it while holding shift, one block at a time like a player shift-bridging. With no
     * blocks left it does not walk off the edge. Returns true when it started a step.
     */
    private static boolean bridgeCheck(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (b.bridgeCd > 0) { b.bridgeCd--; return false; }
        if (b.type != Type.NULL || b.flyTicks > 0 || b.stepOut > 0 || !b.moving || !bot.isOnGround()) return false;
        Direction face = Direction.fromHorizontalDegrees(bot.getYaw());
        BlockPos feet = bot.getBlockPos();
        BlockPos front = feet.offset(face);
        BlockPos ahead = front.down();
        if (!w.getBlockState(front).isAir() || !w.getBlockState(front.up()).isAir()) return false; // a wall, not a gap
        for (int i = 0; i < 3; i++) {
            BlockState st = w.getBlockState(ahead.down(i));
            if (!st.isAir() || !st.getFluidState().isEmpty()) return false; // a step down, water or a floor: just walk
        }
        if (w.getBlockState(feet.down()).isAir()) return false; // standing on nothing already
        net.minecraft.item.Item item = "netherrack".equals(b.blockItem) ? Items.NETHERRACK : Items.END_STONE;
        act(s, b, "stop");
        b.moving = false; b.strafe = "";
        if (!bot.getInventory().getStack(WEB - 1).isOf(item)) { b.bridgeCd = 40; return true; } // out of blocks: stays on the edge
        act(s, b, "sneak"); // shift-bridging: it holds shift the whole time, so it cannot slip off the edge
        Vec3d edge = Vec3d.ofCenter(feet.down()).add(face.getOffsetX() * 0.5, 0.3, face.getOffsetZ() * 0.5);
        b.lookGoal = edge; b.lookSpeed = 25f;
        step(b, react() + turnTicks(bot, edge, 25f), () -> {
            if (placeBlock(s, w, b, bot, new Place(ahead.toImmutable(), false))) {
                b.built.remove(ahead); // the bridge stays, it is not taken down again
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            } else b.bridgeCd = 40;
        });
        step(b, 3 + RANDOM.nextInt(3), () -> { act(s, b, "sneak"); act(s, b, "move forward"); }); // sneaking is slow: about 15 ticks per block
        step(b, 14 + RANDOM.nextInt(3), () -> act(s, b, "stop")); // "stop" lets go of shift again
        return true;
    }

    // ---------- commander: wither cannon ----------

    /**
     * Only when the owner allowed it ("wither cannons are allowed"). A dome of blue soul fire forms high above the target,
     * then wither skulls rain out of it onto the spot. Never when the owner or another Null is near the target.
     */
    private static boolean cannon(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, ServerPlayerEntity target, double dist) {
        if (!b.herald) return false;
        if (b.cannon <= 0) {
            if (b.cannonCd > 0 || !WITHER_OK.contains(b.owner) || dist < 10 || dist > 48 || target.isCreative()) return false;
            ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
            if (owner != null && owner.squaredDistanceTo(target) < 10 * 10) return false;
            for (Bot o : BOTS.values()) {
                if (o.type != Type.NULL || o == b || !o.owner.equals(b.owner)) continue;
                ServerPlayerEntity op = s.getPlayerManager().getPlayer(o.name);
                if (op != null && op.squaredDistanceTo(target) < 9 * 9) return false;
            }
            b.cannon = 130;
            b.cannonAt = new Vec3d(target.getX(), target.getY(), target.getZ());
            act(s, b, "stop"); b.moving = false; b.strafe = "";
            heraldSay(s, b, 2, "Wither cannon. Stay clear.");
        }
        b.cannon--;
        int t = 130 - b.cannon;
        Vec3d c = b.cannonAt.add(0, 22, 0);
        smoothLook(bot, c, 10f);
        if (t % 4 == 0) bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        double grow = Math.min(1.0, t / 50.0), R = 9 * grow;
        if (t < 105 && t % 2 == 0) { // the dome: a bowl of blue flames
            for (int i = 0; i < 80; i++) {
                double th = RANDOM.nextDouble() * 2 * Math.PI, ph = RANDOM.nextDouble() * Math.PI / 2;
                w.spawnParticles(net.minecraft.particle.ParticleTypes.SOUL_FIRE_FLAME,
                    c.x + R * Math.sin(ph) * Math.cos(th), c.y - R * Math.cos(ph), c.z + R * Math.sin(ph) * Math.sin(th), 1, 0.05, 0.05, 0.05, 0.0);
            }
        }
        if (t >= 55 && t < 115) { // the skulls leave the dome
            for (int i = 0; i < 4; i++) {
                double th = RANDOM.nextDouble() * 2 * Math.PI, ph = RANDOM.nextDouble() * Math.PI / 2;
                Vec3d from = new Vec3d(c.x + 9 * Math.sin(ph) * Math.cos(th), c.y - 9 * Math.cos(ph), c.z + 9 * Math.sin(ph) * Math.sin(th));
                Vec3d to = b.cannonAt.add((RANDOM.nextDouble() - 0.5) * 7, 0, (RANDOM.nextDouble() - 0.5) * 7);
                Vec3d v = to.subtract(from).normalize().multiply(1.3);
                run(s, String.format(Locale.ROOT, "execute in %s run summon minecraft:wither_skull %.2f %.2f %.2f {dangerous:1b,acceleration_power:0.05d,Motion:[%.4f,%.4f,%.4f]}",
                    w.getRegistryKey().getValue(), from.x, from.y, from.z, v.x, v.y, v.z));
            }
        }
        if (b.cannon == 0) b.cannonCd = 1200;
        return true;
    }

    // ---------- human pacing: steps, reaction time, aiming ----------

    private static void step(Bot b, int delay, Runnable r) { b.script.add(new Step(delay, r)); }

    /** Reaction / key-press time: 2 to 4 ticks (100 to 200 ms). */
    private static int react() { return 2 + RANDOM.nextInt(3); }

    /** Runs the next queued step when its delay is over, turning the head toward the look goal meanwhile. True while a script is running. */
    private static boolean runScript(Bot b, ServerPlayerEntity bot) {
        if (b.script.isEmpty()) { b.lookGoal = null; return false; }
        if (b.lookGoal != null) smoothLook(bot, b.lookGoal, b.lookSpeed);
        Step st = b.script.peek();
        if (st.delay > 0) { st.delay--; return true; }
        b.script.poll();
        st.run.run();
        if (b.script.isEmpty()) b.lookGoal = null;
        return true;
    }

    /** Ticks smoothLook needs to face a point. */
    private static int turnTicks(ServerPlayerEntity bot, Vec3d at, float speed) {
        double dx = at.x - bot.getX(), dy = at.y - bot.getEyeY(), dz = at.z - bot.getZ();
        float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90f;
        float pitch = (float) (-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0 / Math.PI);
        boolean overhead = dx * dx + dz * dz < 0.8 * 0.8;
        float dyaw = overhead ? 0f : Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(yaw - bot.getYaw()));
        float dp = Math.abs(pitch - bot.getPitch());
        return (int) Math.ceil(Math.max(dyaw / speed, dp / (speed * 0.6f)));
    }

    private static boolean hasApple(ServerPlayerEntity bot) {
        net.minecraft.item.ItemStack st = bot.getInventory().getStack(GAPPLE - 1);
        return st.isOf(Items.GOLDEN_APPLE) || st.isOf(Items.ENCHANTED_GOLDEN_APPLE);
    }

    /** Golden apple: back away from the fight, take the apple out, eat it (1.6 s) while still moving away, then back to the weapon. */
    private static void eatApple(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerPlayerEntity target, double dist) {
        b.appleCd = 220;
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        act(s, b, "unsprint");
        act(s, b, "move backward");
        b.lookGoal = new Vec3d(target.getX(), target.getEyeY(), target.getZ());
        b.lookSpeed = 24f;
        step(b, dist < 5 ? 5 + RANDOM.nextInt(4) : react(), () -> act(s, b, "hotbar " + GAPPLE));
        step(b, 2 + RANDOM.nextInt(3), () -> act(s, b, "use continuous"));
        step(b, 33, () -> { act(s, b, "stop"); b.moving = false; });
        step(b, react(), () -> act(s, b, "hotbar " + WEAPON));
    }

    /** Wind charge launch: flick the head down, take it out, right click and jump on the same tick (the real technique). */
    private static void windLaunch(MinecraftServer s, Bot b, ServerPlayerEntity bot) {
        if (b.type == Type.NULL) return; // Nulls and commanders have no wind charges at all
        if (s.getTicks() - WIND_LAST.getOrDefault(b.owner, -1000) < 100) return; // only one launch at a time, never two bots at once
        WIND_LAST.put(b.owner, s.getTicks());
        hotbar(s, b, WIND, "minecraft:wind_charge 16");
        Vec3d down = new Vec3d(bot.getX(), bot.getY() - 2, bot.getZ());
        b.lookGoal = down; b.lookSpeed = 60f;
        step(b, react(), () -> act(s, b, "hotbar " + WIND));
        step(b, turnTicks(bot, down, 60f) + 1, () -> { act(s, b, "use once"); act(s, b, "jump once"); });
        step(b, 4, () -> act(s, b, "hotbar " + WEAPON));
    }

    /** Mending: every experience bottle repairs a good part of every damaged armour piece. */
    private static void mendStep(ServerPlayerEntity p, int amount) {
        for (net.minecraft.entity.EquipmentSlot sl : ARMOR) {
            net.minecraft.item.ItemStack st = p.getEquippedStack(sl);
            if (st.isEmpty() || !st.isDamageable() || st.isOf(Items.ELYTRA) || st.getDamage() == 0) continue;
            st.setDamage(Math.max(0, st.getDamage() - amount));
        }
    }

    // ---------- human-like looking and moving ----------

    /** Turns the head toward a point by at most {@code maxStep} degrees per tick instead of snapping to it. */
    private static void smoothLook(ServerPlayerEntity bot, Vec3d at, float maxStep) {
        double dx = at.x - bot.getX(), dy = at.y - bot.getEyeY(), dz = at.z - bot.getZ();
        float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90f;
        float pitch = (float) (-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0 / Math.PI);
        // straight above / below: the yaw to the target is meaningless and flips every tick (the bot spins), so keep it
        boolean overhead = dx * dx + dz * dz < 0.8 * 0.8;
        float ny = overhead ? bot.getYaw()
            : bot.getYaw() + net.minecraft.util.math.MathHelper.clamp(net.minecraft.util.math.MathHelper.wrapDegrees(yaw - bot.getYaw()), -maxStep, maxStep);
        float np = bot.getPitch() + net.minecraft.util.math.MathHelper.clamp(pitch - bot.getPitch(), -maxStep * 0.6f, maxStep * 0.6f);
        // a human hand is never perfectly still: a tiny tremor on the mouse (well under a degree)
        ny += (RANDOM.nextFloat() - 0.5f) * 0.6f;
        np += (RANDOM.nextFloat() - 0.5f) * 0.4f;
        bot.setYaw(ny);
        bot.setPitch(net.minecraft.util.math.MathHelper.clamp(np, -90f, 90f));
        bot.setHeadYaw(ny);
    }

    /** A bot with nothing to do looks around now and then. */
    private static void idleLook(ServerPlayerEntity bot, Bot b) {
        MinecraftServer srv = ((ServerWorld) bot.getEntityWorld()).getServer();
        if (b.fidgetSneak > 0 && --b.fidgetSneak == 0) act(srv, b, "unsneak"); // a quick crouch-tap, then up again
        if (!b.moving && !b.guarding && !b.walking && b.fidgetSneak == 0 && bot.isOnGround() && !bot.isUsingItem() && b.script.isEmpty()) {
            int r = RANDOM.nextInt(600); // a person standing around never stands perfectly still
            if (r == 0) act(srv, b, "jump once");
            else if (r == 1) { act(srv, b, "sneak"); b.fidgetSneak = 4 + RANDOM.nextInt(7); }
            else if (r == 2) bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            else if (r == 3) bot.getInventory().setSelectedSlot(RANDOM.nextInt(9)); // scrolls the hotbar for no reason
            else if (r == 4) b.glanceCd = 0; // looks somewhere else right now
        }
        if (--b.glanceCd <= 0) {
            b.glance = new Vec3d(bot.getX() + RANDOM.nextInt(15) - 7, bot.getEyeY() + RANDOM.nextInt(5) - 2, bot.getZ() + RANDOM.nextInt(15) - 7);
            b.glanceCd = 30 + RANDOM.nextInt(90);
        }
        if (b.glance != null) smoothLook(bot, b.glance, 6f);
    }

    /** Sprint-jumping while running at someone, like a player does. */
    private static void hop(MinecraftServer s, Bot b, ServerPlayerEntity bot, boolean far) {
        if (!far || !b.moving || !bot.isOnGround()) return;
        if (--b.hopCd <= 0) {
            act(s, b, "jump once");
            b.hopCd = 8 + RANDOM.nextInt(18);
        }
    }

    /** The player who hit this bot within the last 5 seconds (other bots, the Null's owner, creative players and spectators do not count). */
    private static ServerPlayerEntity attackerOf(Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (!(bot.getAttacker() instanceof ServerPlayerEntity p) || bot.age - bot.getLastAttackedTime() > 100) return null;
        if (p == bot || !p.isAlive() || p.isSpectator() || p.isCreative() || p.getEntityWorld() != w) return null;
        String name = p.getNameForScoreboard();
        if (BOTS.containsKey(name) || b.type == Type.NULL && name.equals(b.owner)) return null;
        return bot.squaredDistanceTo(p) <= 64 * 64 ? p : null;
    }

    /** How many Nulls (not counting the herald) this player has. */
    private static int nullCount(String owner) {
        int n = 0;
        for (Bot b : BOTS.values()) if (b.type == Type.NULL && !b.herald && b.owner.equals(owner)) n++;
        return n;
    }

    /** A few of the owner's Nulls always stay close and guard, whether or not they are carrying the Totem Of Null:
     *  4 close escorts once the owner has 20 or more Nulls, 2 once they have 3 or more, none below that. */
    private static boolean isBodyguard(Bot b) {
        if (b.type != Type.NULL || b.herald) return false;
        if (b.general) return true; // the 2 Null Generals always protect the owner
        int total = nullCount(b.owner);
        int want = total >= 20 ? 4 : total >= 3 ? 2 : 0;
        if (want == 0) return false;
        List<String> names = new ArrayList<>();
        for (Bot o : BOTS.values()) if (o.type == Type.NULL && !o.herald && o.owner.equals(b.owner)) names.add(o.name);
        Collections.sort(names);
        return names.indexOf(b.name) < want;
    }

    /** A bodyguard Null: stays within a few blocks of the owner and jumps on anyone who hits them, totem or not. */
    private static void bodyguardTick(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerPlayerEntity owner) {
        ServerWorld w = (ServerWorld) owner.getEntityWorld();
        ServerPlayerEntity attacker = attackerOf(b, owner, w); // someone just hit the owner: fight() picks this target up next tick
        if (attacker != null) { b.hunting = true; b.huntTarget = attacker.getUuid(); return; }
        double d2 = bot.squaredDistanceTo(owner);
        if (d2 > 4 * 4) {
            smoothLook(bot, new Vec3d(owner.getX(), owner.getEyeY(), owner.getZ()), 18f);
            chase(s, b, true);
            hop(s, b, bot, d2 > 36);
            return;
        }
        chase(s, b, false);
        idleLook(bot, b);
    }

    /** The Null Ender Pearl Cannon: a Null appears (portal particles, teleport sound) where one of its pearls lands. No limit on how many Nulls. */
    public static void summonFromPearl(ServerWorld w, Vec3d around, String owner, int delay) {
        later(delay, () -> {
            MinecraftServer s = w.getServer();
            if (s.getPlayerManager().getPlayer(owner) == null) return;
            Vec3d at = groundSpot(w, around.x, around.y, around.z);
            if (at == null) at = around;
            w.spawnParticles(ParticleTypes.PORTAL, at.x, at.y + 1, at.z, 60, 0.4, 0.8, 0.4, 0.5);
            w.playSound(null, at.x, at.y, at.z, net.minecraft.sound.SoundEvents.ENTITY_ENDERMAN_TELEPORT, net.minecraft.sound.SoundCategory.HOSTILE, 1f, 1f);
            Bot b = spawn(s, w, at, owner, Type.NULL);
            b.mode = Mode.ATTACK;
            b.life = -1;
        });
    }

    /** A spot to stand near (x, y, z): air at feet and head, solid ground below, no liquid. */
    private static Vec3d groundSpot(ServerWorld w, double x, double y, double z) {
        for (int dy = 4; dy >= -8; dy--) {
            BlockPos pos = BlockPos.ofFloored(x, y + dy, z);
            BlockPos below = pos.down();
            if (w.getBlockState(pos).isAir() && w.getBlockState(pos.up()).isAir() && w.getFluidState(pos).isEmpty()
                    && w.getBlockState(below).isSolidBlock(w, below) && w.getFluidState(below).isEmpty())
                return new Vec3d(x, pos.getY(), z);
        }
        return null;
    }

    /** Nothing to fight: bots stroll around and look about; a Null walks around its owner. */
    private static void idle(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, ServerPlayerEntity owner) {
        boolean withOwner = b.type == Type.NULL && owner != null && owner.getEntityWorld() == w && owner.isAlive();
        if (withOwner && isCalm(b) && !b.herald) { // K: no following, no walking about: just stands and watches the owner
            if (b.moving) chase(s, b, false);
            if (b.walking) { b.walking = false; act(s, b, "stop"); }
            b.wanderTo = null;
            smoothLook(bot, new Vec3d(owner.getX() + (RANDOM.nextDouble() - 0.5) * 0.2, owner.getEyeY(), owner.getZ()), 8f);
            return;
        }
        if (withOwner && b.formation) { formationTick(s, b, bot, owner); return; } // J: hold the ring instead of ambling
        if (withOwner && !b.herald && isBodyguard(b)) { bodyguardTick(s, b, bot, owner); return; } // always a few close bodyguards
        if (withOwner && bot.squaredDistanceTo(owner) > 64) { // far from the owner: run over
            b.wanderTo = null;
            if (b.walking) { b.walking = false; act(s, b, "sprint"); }
            smoothLook(bot, new Vec3d(owner.getX(), owner.getEyeY(), owner.getZ()), 20f);
            chase(s, b, true);
            hop(s, b, bot, true);
            return;
        }
        if (b.wanderTo != null) {
            double dx = b.wanderTo.x - bot.getX(), dz = b.wanderTo.z - bot.getZ();
            if (dx * dx + dz * dz < 1.0 || --b.wanderTime <= 0) {
                b.wanderTo = null;
                b.wanderWait = withOwner ? 10 + RANDOM.nextInt(30) : 40 + RANDOM.nextInt(100);
                b.walking = false;
                chase(s, b, false);
                return;
            }
            smoothLook(bot, new Vec3d(b.wanderTo.x, bot.getEyeY(), b.wanderTo.z), 14f);
            if (!b.walking || !b.moving) { act(s, b, "unsprint"); act(s, b, "move forward"); b.moving = true; b.walking = true; }
            if (bot.horizontalCollision && bot.isOnGround()) act(s, b, "jump once");
            return;
        }
        b.walking = false;
        if (b.wanderWait > 0) { b.wanderWait--; chase(s, b, false); idleLook(bot, b); return; }
        double ang, rad;
        Vec3d base;
        if (withOwner) { // walk around the owner: a few blocks away, always on to the next angle
            if (b.orbit == 0) b.orbit = RANDOM.nextDouble() * Math.PI * 2;
            b.orbit += 0.7 + RANDOM.nextDouble() * 0.9;
            ang = b.orbit;
            rad = 3 + RANDOM.nextDouble() * 3;
            base = new Vec3d(owner.getX(), owner.getY(), owner.getZ());
        } else {
            ang = RANDOM.nextDouble() * Math.PI * 2;
            rad = 4 + RANDOM.nextDouble() * 8;
            base = new Vec3d(bot.getX(), bot.getY(), bot.getZ());
        }
        Vec3d spot = groundSpot(w, base.x + Math.cos(ang) * rad, base.y, base.z + Math.sin(ang) * rad);
        if (spot == null) { b.wanderWait = 15; return; }
        b.wanderTo = spot;
        b.wanderTime = 160;
    }

    /** J: hold a spot on the ring around the owner, facing outward, shield up (nothing to fight right now). */
    private static void formationTick(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerPlayerEntity owner) {
        Vec3d spot = b.formBox ? boxPoint(b.formAngle, b.formHalf) : new Vec3d(Math.cos(b.formAngle) * b.formHalf, 0, Math.sin(b.formAngle) * b.formHalf);
        Vec3d target = new Vec3d(owner.getX() + spot.x, owner.getY(), owner.getZ() + spot.z);
        double ddx = target.x - bot.getX(), ddz = target.z - bot.getZ();
        double d2 = ddx * ddx + ddz * ddz; // flat distance to the spot (height is handled by jumping)
        if (d2 > 40 * 40 || Math.abs(owner.getY() - bot.getY()) > 8) { // far behind, or way above / below: appear at the spot instead of running around
            ServerWorld tw = (ServerWorld) owner.getEntityWorld();
            Vec3d g = groundSpot(tw, target.x, owner.getY(), target.z);
            if (g == null) g = new Vec3d(owner.getX(), owner.getY(), owner.getZ());
            bot.teleport(tw, g.x, g.y, g.z, Set.of(), bot.getYaw(), 0f, true);
            b.moving = false; b.guarding = false;
            return;
        }
        if (d2 > 0.8) {
            if (b.moving && bot.horizontalCollision && bot.isOnGround()) act(s, b, "jump once"); // a block or a step in the way
            if (b.guarding) { act(s, b, "stop"); b.guarding = false; b.moving = false; }
            smoothLook(bot, new Vec3d(target.x, bot.getEyeY(), target.z), 25f);
            chase(s, b, true);
            if (d2 < 9 && bot.isSprinting()) act(s, b, "unsprint");        // the last 3 blocks at a walk: no overshooting the spot
            else if (d2 > 25 && !bot.isSprinting()) act(s, b, "sprint");
            hop(s, b, bot, d2 > 36);
            return;
        }
        chase(s, b, false);
        Vec3d outward = new Vec3d(bot.getX() - owner.getX(), 0, bot.getZ() - owner.getZ());
        if (outward.lengthSquared() < 0.01) outward = spot.lengthSquared() > 0.01 ? spot : new Vec3d(1, 0, 0);
        smoothLook(bot, new Vec3d(bot.getX() + outward.x, bot.getEyeY(), bot.getZ() + outward.z), 12f);
        if (!b.guarding) { act(s, b, "use continuous"); b.guarding = true; }
        // the owner punches the air (or anything) and the whole formation punches with them, a moment later each
        if (owner.handSwinging && owner.handSwingTicks <= 0 && bot.age - b.lastPunch > 2) { b.lastPunch = bot.age; b.punchIn = 1 + RANDOM.nextInt(3); }
    }

    /** Players (not bots) this bot would fight within {@code range} blocks. */
    private static int enemiesNear(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, double range) {
        int n = 0;
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            String name = p.getNameForScoreboard();
            if (p == bot || p.getEntityWorld() != w || p.isSpectator() || !p.isAlive() || p.isCreative()) continue;
            if (b.type == Type.NULL && name.equals(b.owner)) continue;
            if (BOTS.containsKey(name)) continue;
            if (bot.squaredDistanceTo(p) <= range * range) n++;
        }
        return n;
    }

    /** Solid blocks around the bot's feet and head (4 sides each, so 0..8). */
    private static int solidSides(ServerWorld w, ServerPlayerEntity bot) {
        int n = 0;
        net.minecraft.util.math.BlockPos pos = bot.getBlockPos();
        for (int dy = 0; dy <= 1; dy++)
            for (net.minecraft.util.math.Direction d : net.minecraft.util.math.Direction.Type.HORIZONTAL)
                if (w.getBlockState(pos.up(dy).offset(d)).isSolidBlock(w, pos.up(dy).offset(d))) n++;
        return n;
    }

    /**
     * Unescapable situation: eat a chorus fruit to teleport out. Trapped = low health with every other way out used up,
     * outnumbered while hurt, or walled in (5+ of the 8 blocks around feet and head are solid) with a player close by.
     */
    private static boolean chorus(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, double dist, float health) {
        if (b.chorus <= 0 || b.chorusCd > 0 || dist > 6 || b.mode != Mode.ATTACK) return false;
        boolean noWayOut = health <= 8 && b.heals <= 0 && b.windCd > 0 && b.pearlCd > 0;
        boolean outnumbered = health <= 12 && enemiesNear(s, b, bot, w, 5) >= 2;
        boolean walledIn = b.type != Type.NULL && solidSides(w, bot) >= 5; // a Null's own End Stone does not count
        if (!noWayOut && !outnumbered && !walledIn) return false;
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        hotbar(s, b, HEAL, "minecraft:chorus_fruit 1");
        act(s, b, "hotbar " + HEAL);
        act(s, b, "use continuous");
        b.chorus--;
        b.chorusCd = 200;
        b.busy = 36; // eating takes 1.6 seconds, the teleport happens when it is done
        return true;
    }

    private static void toVoid(ServerPlayerEntity p) {
        ServerWorld w = (ServerWorld) p.getEntityWorld();
        w.spawnParticles(ParticleTypes.REVERSE_PORTAL, p.getX(), p.getY() + 1, p.getZ(), 60, 0.4, 0.8, 0.4, 0.2);
        p.teleport(w, p.getX(), w.getBottomY() - 80, p.getZ(), Set.of(), p.getYaw(), p.getPitch(), true);
    }

    public static int clear(MinecraftServer s) {
        int n = BOTS.size();
        for (Bot b : BOTS.values()) { act(s, b, "kill"); removeWater(b); dropBuilt(b); }
        BOTS.clear();
        CALM.clear();
        TASKS.clear();
        closeAllGates();
        return n;
    }

    // ---------- kits ----------

    private static void slot(MinecraftServer s, Bot b, String slot, String item) {
        run(s, "item replace entity " + b.name + " " + slot + " with " + item);
    }

    private static void offhand(MinecraftServer s, Bot b, String item) { slot(s, b, "weapon.offhand", "minecraft:" + item); }

    private static void hotbar(MinecraftServer s, Bot b, int n, String item) { slot(s, b, "hotbar." + (n - 1), item); }

    private static void equip(MinecraftServer s, Bot b) {
        run(s, "gamemode survival " + b.name);
        { // every bot (Nulls, the herald, everyone else) permanently has Speed I and Fire Resistance I
            run(s, "effect give " + b.name + " minecraft:speed infinite 0 true");
            run(s, "effect give " + b.name + " minecraft:fire_resistance infinite 0 true");
        }
        if (b.herald) {
            // full netherite with flow trim (the chestplate is quartz: only the herald has that)
            String[][] set = {{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}};
            for (String[] a : set) slot(s, b, "armor." + a[0], "minecraft:netherite_" + a[1] + "[enchantments=" + armorEnchants(a[0]) + "," + nullTrim(a[0], true) + "]");
            // a real kit now that he can be ordered to fight: sword, mace, the usual Null supplies and a shield
            hotbar(s, b, WEAPON, "minecraft:netherite_sword[enchantments=" + weaponEnchants(b) + "]");
            hotbar(s, b, MACE, "minecraft:mace[enchantments=" + MACE_ENCHANTS + "]");
            hotbar(s, b, GAPPLE, "minecraft:golden_apple 8");
            hotbar(s, b, PEARL, "minecraft:ender_pearl 6");
            hotbar(s, b, WATER, "minecraft:water_bucket");
            hotbar(s, b, WEB, "minecraft:cobweb 16");
            hotbar(s, b, ROCKET, ROCKETS); // for his elytra flights (shares the slot with nothing else: he never uses an axe)
            hotbar(s, b, HORN, "minecraft:goat_horn[instrument=\"minecraft:dream_goat_horn\"]");
            offhand(s, b, "totem_of_undying"); // commanders fight with totems (the other Nulls only have shields)
            b.totems = 12;
            stash(s, b);
            act(s, b, "hotbar " + WEAPON); // sword in hand; the horn only comes out for the blow itself
            return;
        }
        if (b.type == Type.MAFIA) {
            run(s, "effect give " + b.name + " minecraft:invisibility 480 0 true"); // 8 minutes
            hotbar(s, b, WIND, "minecraft:wind_charge 16");
            stash(s, b);
            // invisible netherite; rank shows as the colour of the eye trim
            String[][] set = {{"head", "helmet"}, {"legs", "leggings"}, {"feet", "boots"}};
            for (String[] a : set) slot(s, b, "armor." + a[0], "minecraft:netherite_" + a[1] + "[enchantments=" + armorEnchants(a[0]) + "]");
            chestplate(s, b);
            hotbar(s, b, WEAPON, "minecraft:netherite_sword[enchantments=" + weaponEnchants(b) + "]");
            if (b.rank >= 4) hotbar(s, b, GAPPLE, "minecraft:enchanted_golden_apple 4");
            if (b.rank >= 3) hotbar(s, b, ROCKET, ROCKETS);
            if (b.rank == 5) hotbar(s, b, MACE, "minecraft:mace[enchantments=" + MACE_ENCHANTS + "]");
            act(s, b, "hotbar " + WEAPON);
            return;
        }
        if (b.type != Type.NULL) stash(s, b);
        String m = switch (b.type) { case HARD, NULL, SLAYER, STACKED, WRAITH -> "netherite"; case NORMAL, REDSTONER -> "iron"; default -> "diamond"; };
        if (b.type != Type.NAKED) {
            String[][] armor = {{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}};
            for (String[] a : armor) {
                String extra = "[enchantments=" + armorEnchants(a[0], false);
                if (b.type == Type.NULL) extra += "," + nullTrim(a[0], b.general ? "redstone" : "netherite");
                else if (b.type == Type.WRAITH) extra += "," + wraithTrim(b);
                slot(s, b, "armor." + a[0], "minecraft:" + m + "_" + a[1] + extra + "]");
            }
        }
        String weapon = switch (b.type) {
            case SPEAR, WRAITH -> "minecraft:" + m + "_spear[enchantments=" + weaponEnchants(b) + "]";
            default -> "minecraft:" + m + "_sword[enchantments=" + weaponEnchants(b) + "]";
        };
        hotbar(s, b, WEAPON, weapon);
        if (b.type == Type.NULL) nullKit(s, b);
        else if (b.type != Type.NAKED) {
            hotbar(s, b, GAPPLE, "minecraft:golden_apple 8");
            hotbar(s, b, PEARL, "minecraft:ender_pearl 6");
            hotbar(s, b, WIND, "minecraft:wind_charge " + (b.type == Type.MACE ? 64 : 16));
            hotbar(s, b, WATER, "minecraft:water_bucket");
            hotbar(s, b, WEB, "minecraft:cobweb 16");
            if (hasMace(b.type)) hotbar(s, b, MACE, "minecraft:mace[enchantments=" + MACE_ENCHANTS + "]");
            if (flier(b)) hotbar(s, b, ROCKET, ROCKETS);
            else hotbar(s, b, AXE, "minecraft:" + m + "_axe[enchantments=" + weaponEnchants(b) + "]");
            if (b.type == Type.NULL) offhand(s, b, NULL_SHIELD); // Nulls carry a shield instead of totems
            else if (b.totems > 0) { offhand(s, b, "totem_of_undying"); b.totems--; }
        }
        act(s, b, "hotbar " + WEAPON);
    }

    /** Flow trim, netherite material. Only the herald (the "_________") gets a quartz chestplate, Nulls are netherite everywhere. */
    /**
     * What a Null really carries: sword, axe, shield (offhand), armor, wind charges, a water bucket, blocks (End Stone or
     * Netherrack, plus obsidian for traps), XP bottles and splash potions for its owner. Nothing is made up on the spot:
     * everything it uses comes out of these slots and is used up.
     */
    private static void nullKit(MinecraftServer s, Bot b) {
        b.heals = 0; b.buffs = 0; b.chorus = 0; // its potions are for the owner only
        b.blockItem = RANDOM.nextBoolean() ? "end_stone" : "netherrack";
        hotbar(s, b, WATER, "minecraft:water_bucket"); // no wind charges: the real Nulls do not have any
        hotbar(s, b, WEB, "minecraft:" + b.blockItem + " 64");
        hotbar(s, b, AXE, "minecraft:netherite_axe[enchantments=" + weaponEnchants(b) + "]");
        String[] kit = {"strong_healing", "strong_healing", "strong_healing", "strong_healing", "strong_healing", "strong_healing",
            "strong_turtle_master", "strong_turtle_master", "fire_resistance", "fire_resistance", "strong_swiftness", "strong_swiftness",
            "strong_strength", "strong_strength"};
        for (int i = 0; i < kit.length; i++)
            slot(s, b, "inventory." + i, "minecraft:splash_potion[potion_contents={potion:\"minecraft:" + kit[i] + "\"}]");
        slot(s, b, "inventory.14", "minecraft:obsidian 64");
        slot(s, b, "inventory.15", "minecraft:experience_bottle 64");
        offhand(s, b, NULL_SHIELD);
    }

    /** Inventory index (0-8 hotbar, 9-35 main) of a splash potion of this kind in the Null's kit, or -1. */
    private static int findPotion(ServerPlayerEntity bot, String kind) {
        int lo = switch (kind) { case "heal" -> 9; case "turtle" -> 15; case "fire" -> 17; case "speed" -> 19; case "strength" -> 21; default -> -1; };
        if (lo < 0) return -1;
        int hi = kind.equals("heal") ? 14 : lo + 1;
        for (int i = lo; i <= hi; i++) if (bot.getInventory().getStack(i).isOf(Items.SPLASH_POTION)) return i;
        return -1;
    }

    private static void swapSlots(ServerPlayerEntity bot, int a, int c) {
        var inv = bot.getInventory();
        net.minecraft.item.ItemStack x = inv.getStack(a);
        inv.setStack(a, inv.getStack(c));
        inv.setStack(c, x);
    }

    /** The pitch that makes a real thrown potion (vanilla: 20 degrees upward offset) leave at this elevation. */
    private static float throwPitch(double elevationDeg) {
        float best = 0; double bd = 1e9;
        for (float p = -80; p <= 85; p += 0.5f) {
            double e = Math.toDegrees(Math.atan2(-Math.sin(Math.toRadians(p - 20)), Math.cos(Math.toRadians(p))));
            if (Math.abs(e - elevationDeg) < bd) { bd = Math.abs(e - elevationDeg); best = p; }
        }
        return best;
    }

    private static Vec3d lookVec(float yaw, float pitch) {
        double y = Math.toRadians(yaw), pi = Math.toRadians(pitch);
        return new Vec3d(-Math.sin(y) * Math.cos(pi), -Math.sin(pi), Math.cos(y) * Math.cos(pi));
    }

    /** Spare items in the inventory: chorus fruit for everyone, elytra + extra wind charges for the mace bots. */
    private static void stash(MinecraftServer s, Bot b) {
        slot(s, b, "inventory.2", "minecraft:chorus_fruit 6");
        if (b.type == Type.MACE || b.type == Type.WRAITH || b.type == Type.MAFIA && b.rank >= 3) {
            slot(s, b, "inventory.0", ELYTRA);
            slot(s, b, "inventory.1", "minecraft:wind_charge 64");
        }
    }

    private static final String ROCKETS = "minecraft:firework_rocket[fireworks={flight_duration:3}] 64";

    /** Rib trim: quartz on a normal wraith, emerald (green) on one dressed as a Null. */
    private static String wraithTrim(Bot b) {
        return "trim={pattern:\"minecraft:rib\",material:\"minecraft:" + (b.nullLook ? "emerald" : "quartz") + "\"}";
    }

    private static String nullTrim(String piece, boolean quartzChest) {
        return nullTrim(piece, quartzChest ? "quartz" : "netherite");
    }

    /** Flow trim, netherite everywhere except the chestplate, which can be a different material (quartz for the herald, redstone for a Null General). */
    private static String nullTrim(String piece, String chestMaterial) {
        String material = piece.equals("chest") ? chestMaterial : "netherite";
        return "trim={pattern:\"minecraft:flow\",material:\"minecraft:" + material + "\"}";
    }

    /** Sharpness V on every sword, axe and spear; Unbreaking III and Mending too, except for the naked bot. */
    private static String weaponEnchants(Bot b) {
        return b.type == Type.NAKED ? "{\"minecraft:sharpness\":5}"
            : "{\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3,\"minecraft:mending\":1}";
    }

    private static String armorEnchants(String piece) { return armorEnchants(piece, false); }

    private static String armorEnchants(String piece, boolean vanishing) {
        return "{\"minecraft:protection\":4,\"minecraft:unbreaking\":3,\"minecraft:mending\":1" + (vanishing ? ",\"minecraft:vanishing_curse\":1" : "") + (piece.equals("feet") ? ",\"minecraft:feather_falling\":4" : "") + "}";
    }

    /** The chestplate a flying bot puts back on after using its elytra. */
    private static void chestplate(MinecraftServer s, Bot b) {
        String item = "minecraft:" + (b.type == Type.MAFIA || b.type == Type.WRAITH ? "netherite" : "diamond") + "_chestplate[enchantments=" + armorEnchants("chest");
        if (b.type == Type.WRAITH) item += "," + wraithTrim(b);
        if (b.type == Type.MAFIA && b.rank >= 2) {
            String material = switch (b.rank) { case 2 -> "copper"; case 3 -> "iron"; case 4 -> "gold"; default -> "diamond"; };
            item += ",trim={pattern:\"minecraft:eye\",material:\"minecraft:" + material + "\"}";
        }
        slot(s, b, "armor.chest", item + "]");
    }

    private static boolean canMace(Bot b) { return hasMace(b.type) && (b.type != Type.NULL || b.herald) || b.type == Type.MAFIA && b.rank == 5; }

    private static boolean hasMace(Type t) {
        return t == Type.MACE || t == Type.HARD || t == Type.NULL || t == Type.SLAYER || t == Type.STACKED || t == Type.WRAITH;
    }

    // ---------- brain ----------

    private static void tick(MinecraftServer s) {
        BotPlayer.flushLeaving(s);
        tickEvents();
        Iterator<Bot> it = BOTS.values().iterator();
        while (it.hasNext()) {
            Bot b = it.next();
            b.age++;
            tickWater(b);
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(b.name);
            if (p == null) {
                // still joining, or died / left
                if (b.joined || b.age > 600) { removeWater(b); dropBuilt(b); DIED.remove(b.name); it.remove(); }
                continue;
            }
            if (p instanceof BotPlayer ebp) ebp.edgeSafe = b.flyTicks <= 0 && b.cState == 0; // elytra take-offs may leave a ledge on purpose
            if (!b.joined) {
                b.joined = true;
                if (b.stepOut > 0 && b.forward != null) { // come out of the portal facing away from it
                    float yaw = (float) (Math.atan2(-b.forward.x, b.forward.z) * 180.0 / Math.PI);
                    p.setYaw(yaw); p.setHeadYaw(yaw); p.setPitch(0f);
                }
                if (p instanceof BotPlayer bp && b.type == Type.NULL) bp.silent = true;
                equip(s, b);
                b.skinWait = 20; // every bot gets a skin (the Null: black, the rest: a random one)
                ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
                if (owner != null && !b.herald && b.type != Type.NULL) owner.sendMessage(msg(b.name + " (" + b.type.id() + (b.type == Type.NULL ? ", on your side" : ", hostile") + ") is here. /bot follow|attack|shield|jump|walk|run|stop, /bot slayer attack (after everyone), or /bot for the menu."), false);
                continue;
            }
            if (b.life > 0 && --b.life == 0) { act(s, b, "kill"); removeWater(b); dropBuilt(b); it.remove(); continue; }
            // the skin is applied by the SkinRestorer mod, a moment after the Null has joined
            if (b.skinWait > 0 && --b.skinWait == 0) {
                if (s.getCommandManager().getDispatcher().getRoot().getChild("skin") != null) {
                    if (b.type == Type.NULL || b.nullLook) run(s, "skin set web classic \"" + NULL_SKIN + "\" " + b.name);
                    else {
                        b.skin = randomSkin();
                        run(s, "skin set mojang " + b.skin + " " + b.name);
                    }
                } else if (b.type == Type.NULL) {
                    ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
                    if (owner != null) owner.sendMessage(msg("Install the SkinRestorer mod to give the Null its black skin."), false);
                }
            }
            if (b.stepOut > 0) { // walking out of the portal
                act(s, b, "move forward");
                if (--b.stepOut == 0) act(s, b, "stop");
                continue;
            }
            if (b.herald) {
                ServerWorld w = (ServerWorld) p.getEntityWorld();
                Vec3d here = new Vec3d(p.getX(), p.getY(), p.getZ());
                if (safetyTick(s, b, p)) continue;
                if (b.hornWait > 0) {
                    p.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, here.add(b.forward.multiply(8)).add(0, 1.6, 0));
                    if (--b.hornWait == 0) {
                        act(s, b, "hotbar " + HORN);
                        act(s, b, "use once");
                        Vec3d f = b.forward;
                        String owner = b.owner;
                        later(40, () -> nullsArrive(w, here, f, owner));
                        later(41, () -> { Bot again = BOTS.get(b.name); if (again != null) act(s, again, "hotbar " + WEAPON); }); // horn down, sword back up
                        b.leaveWait = 110; // the Nulls are out after about 90 ticks, then he goes back into the portal
                    }
                } else if (b.hunting) { // ordered to kill someone: he fights for real instead of just watching
                    think(s, b, p);
                } else if (b.companion) {
                    companion(s, b, p);
                } else if (b.leaveWait > 0 && --b.leaveWait == 0) {
                    b.companion = true; // he does not walk back into the portal any more: he stays with his owner
                    b.cFlyCd = 200 + RANDOM.nextInt(200);
                    act(s, b, "stop");
                    act(s, b, "hotbar " + WEAPON);
                }
                continue;
            }
            think(s, b, p);
        }
    }

    /**
     * Staying alive like a careful player: a water bucket clutch before a long fall, water on yourself when burning or in lava.
     * (Swimming is in BotPlayer: a bot in water always holds jump.) True while it is busy with that this tick. Not while flying with the elytra.
     */
    private static boolean safetyTick(MinecraftServer s, Bot b, ServerPlayerEntity bot) {
        if (b.safeCd > 0) b.safeCd--;
        ServerWorld w = (ServerWorld) bot.getEntityWorld();
        if (b.flyTicks > 0 || b.cState != 0 || bot.isGliding() || bot.isSpectator() || bot.isCreative()) { b.groundY = Double.NaN; return false; }
        boolean hasWater = b.type != Type.NAKED && b.type != Type.MAFIA;

        // burning or standing in lava: pour water on yourself
        if (hasWater && b.water == null && b.safeCd <= 0 && (bot.isOnFire() || bot.isInLava()) && !bot.isTouchingWater()) {
            BlockPos at = bot.getBlockPos();
            if (canPour(w, at)) {
                b.safeCd = 60;
                act(s, b, "hotbar " + WATER);
                pourWater(b, w, at, 40);
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                later(8, () -> { Bot again = BOTS.get(b.name); if (again != null) act(s, again, "hotbar " + WEAPON); });
            }
        }

        // a long fall: remember where it last stood, and when the ground is close, water clutch
        if (bot.isOnGround() || bot.isTouchingWater() || bot.isClimbing() || Double.isNaN(b.groundY)) b.groundY = bot.getY();
        if (bot.isOnGround() || bot.isTouchingWater() || bot.isClimbing() || bot.hasVehicle()) return false;
        double fallen = b.groundY - bot.getY();
        if (!hasWater || b.water != null || fallen < 2.5 || bot.getVelocity().y > -0.4) return false;
        Vec3d from = new Vec3d(bot.getX(), bot.getY(), bot.getZ());
        net.minecraft.util.hit.BlockHitResult hit = w.raycast(new net.minecraft.world.RaycastContext(from, from.add(0, -10, 0),
            net.minecraft.world.RaycastContext.ShapeType.COLLIDER, net.minecraft.world.RaycastContext.FluidHandling.ANY, bot));
        if (hit.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) return false; // nothing below yet: keep falling
        BlockPos ground = hit.getBlockPos();
        if (!w.getFluidState(ground).isEmpty()) return false; // it lands in water already (or lava: nothing to do about that)
        double dist = from.y - hit.getPos().y;
        if (fallen + dist <= 8) return false;                // a small drop or knockback: just take it
        smoothLook(bot, new Vec3d(bot.getX(), bot.getY() - 5, bot.getZ()), 70f); // eyes down
        if (dist > 3.2) return true;                          // wait for the right moment, like a real MLG
        BlockPos at = ground.up();
        if (!canPour(w, at)) return true;
        act(s, b, "hotbar " + WATER);
        pourWater(b, w, at, 40);
        bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        later(10, () -> { Bot again = BOTS.get(b.name); if (again != null) act(s, again, "hotbar " + WEAPON); });
        return true;
    }

    private static void think(MinecraftServer s, Bot b, ServerPlayerEntity bot) {
        b.cartCd--; b.flyCd--; b.invisCd--;
        b.attackCd--; b.appleCd--; b.pearlCd--; b.windCd--; b.healCd--; b.webCd--; b.ownerPotCd--; b.turtleCd--; b.mendCd--; b.selfPotCd--; b.chorusCd--; b.dodgeCd--; b.helpCd--; b.buildCd--; b.mineCd--; b.trapCd--; b.cannonCd--; b.drainCd--;
        // after an attribute swap, go back to the sword
        if (b.swapBack > 0 && --b.swapBack == 0 && b.busy <= 0) act(s, b, "hotbar " + WEAPON);
        // sprint reset (w-tap) finishes here
        if (b.resprint > 0 && --b.resprint == 0 && b.moving) { act(s, b, "move forward"); act(s, b, "sprint"); }

        // a new totem takes a moment to move into the offhand, like a real player
        if (b.type != Type.NAKED && b.mode != Mode.SHIELD && b.totems > 0 && bot.getOffHandStack().isEmpty()) {
            if (++b.totemDelay >= 10) { offhand(s, b, "totem_of_undying"); b.totems--; b.totemDelay = 0; }
        }

        if (safetyTick(s, b, bot)) return; // a human reacts to a long fall, fire, lava and running out of air before anything else
        b.shelterCd--;
        if (guardFromAbove(s, b, bot)) return; // a mace from above comes before eating, building or anything else
        if (b.jumpIn > 0 && --b.jumpIn == 0 && bot.isOnGround()) act(s, b, "jump once");
        if (b.punchIn > 0 && --b.punchIn == 0) bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        if (runScript(b, bot)) return;
        if (buildTick(b, bot, (ServerWorld) bot.getEntityWorld())) return;
        if (stuckCheck(s, b, bot, (ServerWorld) bot.getEntityWorld())) return;
        if (bridgeCheck(s, b, bot, (ServerWorld) bot.getEntityWorld())) return;

        if (b.busy > 0) {
            b.guarding = false;
            if (--b.busy == 0) { act(s, b, "stop"); act(s, b, "hotbar " + WEAPON); b.moving = false; b.strafe = ""; }
            return;
        }

        ServerWorld w = (ServerWorld) bot.getEntityWorld();

        // low health: two cobwebs on itself, then heal inside them
        if (b.shelter > 0 ? shelterTick(s, b, bot, w) : startShelter(s, b, bot, w)) return;

        // a Null helps its owner like a player would: runs over, turns, throws the potion / pours the water
        if (b.type == Type.NULL && helpOwner(s, b, bot, w)) return;

        // low armour: pearl away and mend; self potions (every bot pots itself)
        if (mendTick(s, b, bot, w)) return;
        if (selfPot(s, b, bot, w)) return;

        // K pressed: no fighting, just walk around (armour mending and potions above still happen)
        if (isCalm(b)) { calmTick(s, b, bot, w); return; }

        // jump reset: jump the moment a hit lands, to take less knockback
        float now = bot.getHealth();
        boolean hit = now < b.lastHealth;
        b.lastHealth = now;
        boolean good = b.type == Type.MAFIA || b.type == Type.HARD || b.type == Type.SLAYER || b.type == Type.NULL || b.type == Type.STACKED;
        if (hit && b.mode == Mode.ATTACK && bot.isOnGround() && RANDOM.nextInt(10) < (good ? 8 : 3)) b.jumpIn = 1 + RANDOM.nextInt(3);
        // walked into a block: jump over it
        else if (b.moving && bot.horizontalCollision && bot.isOnGround()) act(s, b, "jump once");

        // hit-select: answer a hit straight away if the swing is nearly ready
        if (hit && good && b.attackCd <= 3) b.attackCd = 0;

        // mafia: once the invisibility is gone the identity is leaked, so into the void they go
        if (b.type == Type.MAFIA && b.age > 40 && !bot.hasStatusEffect(StatusEffects.INVISIBILITY)) {
            toVoid(bot);
            return;
        }

        // stuck in a cobweb: pour water on it, pick the water back up shortly after
        if (b.type != Type.NAKED && b.type != Type.MAFIA && b.water == null && w.getBlockState(bot.getBlockPos()).isOf(Blocks.COBWEB)) {
            BlockPos at = bot.getBlockPos().toImmutable();
            act(s, b, "stop");
            b.moving = false;
            Vec3d down = new Vec3d(bot.getX(), bot.getY() - 2, bot.getZ());
            b.lookGoal = down; b.lookSpeed = 50f;
            boolean bucket = canPour(w, at) && b.water == null;
            step(b, react(), () -> act(s, b, "hotbar " + (bucket ? WATER : WEAPON)));
            step(b, turnTicks(bot, down, 50f) + (bucket ? 2 : 8), () -> {
                if (!w.getBlockState(at).isOf(Blocks.COBWEB)) return;
                if (!bucket || !pourWater(b, w, at, 20)) w.breakBlock(at, false); // cut with the sword
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            });
            step(b, 4, () -> act(s, b, "hotbar " + WEAPON));
            return;
        }

        switch (b.mode) {
            case STOP, SHIELD -> { if (b.mode == Mode.SHIELD && b.age % 20 == 0) act(s, b, "use continuous"); }
            case JUMP -> { if (b.age % 12 == 0) act(s, b, "jump once"); }
            case WALK, RUN -> {
                if (!b.moving) { act(s, b, b.mode == Mode.RUN ? "sprint" : "unsprint"); act(s, b, "move forward"); b.moving = true; }
            }
            case FOLLOW -> {
                ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
                if (owner == null || owner.getEntityWorld() != w) return;
                if (bot.squaredDistanceTo(owner) > 9 || b.age % 120 > 30) smoothLook(bot, new Vec3d(owner.getX(), owner.getEyeY(), owner.getZ()), 18f);
                else if (b.age % 120 == 1) bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, new Vec3d(
                    bot.getX() + RANDOM.nextInt(9) - 4, bot.getEyeY() + RANDOM.nextInt(3) - 1, bot.getZ() + RANDOM.nextInt(9) - 4));
                chase(s, b, bot.squaredDistanceTo(owner) > 9);
                hop(s, b, bot, bot.squaredDistanceTo(owner) > 36);
            }
            case ATTACK -> fight(s, b, bot, w);
        }
    }

    // ---------- shield against mace smashes ----------

    /** A real player in the air above this bot, close enough to smash it. */
    private static ServerPlayerEntity smasher(MinecraftServer s, Bot b, ServerPlayerEntity bot) {
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            String n = p.getNameForScoreboard();
            boolean isOwner = n.equals(b.owner);
            if (p == bot || BOTS.containsKey(n) || p.getEntityWorld() != bot.getEntityWorld() || p.isSpectator() || !p.isAlive()) continue;
            if (isOwner && b.type == Type.NULL || p.isCreative() && !isOwner) continue;
            if (!airborne(p) || p.getAbilities().flying) continue;
            double up = p.getY() - bot.getY();
            if (up < 0.5 || up > 40 || Math.hypot(p.getX() - bot.getX(), p.getZ() - bot.getZ()) > 8) continue;
            // higher than any jump (the mace may still be swapped in last moment), or already falling with the mace out
            if (up > 2.0 || p.getMainHandStack().isOf(Items.MACE) && (up > 1.2 || p.fallDistance > 1.0)) return p;
        }
        return null;
    }

    /** Keeps the shield up while a player is above, then puts the totem back. True while the bot is doing that. */
    private static boolean guardFromAbove(MinecraftServer s, Bot b, ServerPlayerEntity bot) {
        boolean able = b.type != Type.NAKED && b.type != Type.MAFIA && !b.herald && b.mode == Mode.ATTACK && !isCalm(b)
            && b.flyTicks <= 0 && b.shelter <= 0 && b.stepOut <= 0
            && !bot.getItemCooldownManager().isCoolingDown(new net.minecraft.item.ItemStack(Items.SHIELD)); // an axe disabled it
        ServerPlayerEntity threat = able ? smasher(s, b, bot) : null;
        if (threat != null) {
            if (!b.airGuard) {
                b.script.clear(); b.lookGoal = null; b.busy = 0;
                act(s, b, "stop");
                if (!bot.getOffHandStack().isOf(Items.SHIELD)) {
                    if (bot.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) b.totems++; // back into the bag
                    offhand(s, b, "shield");
                    b.guardSwapped = true;
                }
                b.airGuard = true;
            }
            b.airLinger = 6;
        } else if (!b.airGuard) return false;
        else if (!able || --b.airLinger <= 0) { // over: shield down, totem back
            act(s, b, "stop");
            if (b.guardSwapped && b.mode != Mode.SHIELD) {
                if (b.totems > 0) { offhand(s, b, "totem_of_undying"); b.totems--; }
                else offhand(s, b, "air");
            }
            b.airGuard = b.guardSwapped = b.guarding = false;
            b.moving = false;
            b.strafe = "";
            return false;
        }
        b.guarding = true;
        b.moving = false;
        b.strafe = "";
        b.critWait = 0;
        act(s, b, "use continuous");
        if (threat != null) smoothLook(bot, new Vec3d(threat.getX(), threat.getEyeY(), threat.getZ()), 45f);
        return true;
    }

    // ---------- cobweb shelter ----------

    private static boolean isWeb(ServerWorld w, BlockPos pos) { return w.getBlockState(pos).isOf(Blocks.COBWEB); }

    /** Places one of the bot's cobwebs on top of the block below pos, with a real interaction. */
    private static void placeWeb(ServerWorld w, ServerPlayerEntity bot, BlockPos pos) {
        if (!w.getBlockState(pos).isAir()) return;
        net.minecraft.util.hit.BlockHitResult hit = new net.minecraft.util.hit.BlockHitResult(
            Vec3d.ofCenter(pos.down()).add(0, 0.5, 0), Direction.UP, pos.down(), false);
        bot.interactionManager.interactBlock(bot, w, bot.getInventory().getStack(WEB - 1), net.minecraft.util.Hand.MAIN_HAND, hit);
        bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
    }

    /** Low health with a player close: cobweb at its own feet and head, so it cannot be hit while it heals. */
    private static boolean startShelter(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (b.type == Type.NAKED || b.type == Type.MAFIA || b.mode != Mode.ATTACK || isCalm(b) || b.shelterCd > 0
                || b.flyTicks > 0 || !bot.isOnGround() || bot.isTouchingWater() || bot.getHealth() > 10 * b.nerve) return false;
        net.minecraft.item.ItemStack webs = bot.getInventory().getStack(WEB - 1);
        if (!webs.isOf(Items.COBWEB) || webs.getCount() < 2 || !hasApple(bot) && b.heals <= 0) return false;
        ServerPlayerEntity enemy = nearestEnemy(s, b, bot, w);
        if (enemy == null || bot.squaredDistanceTo(enemy) > 8 * 8) return false;
        BlockPos feet = bot.getBlockPos().toImmutable();
        if (!w.getBlockState(feet).isAir() || !w.getBlockState(feet.up()).isAir() || !w.getBlockState(feet.down()).isSolidBlock(w, feet.down())) return false;
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        b.jumpIn = 0;
        b.shelter = 200;
        Vec3d down = new Vec3d(bot.getX(), bot.getY() - 1, bot.getZ());
        b.lookGoal = down; b.lookSpeed = 60f;
        step(b, react(), () -> act(s, b, "hotbar " + WEB));
        step(b, turnTicks(bot, down, 60f) + 1, () -> { b.shelterAt = bot.getBlockPos().toImmutable(); placeWeb(w, bot, b.shelterAt); });
        step(b, 2, () -> placeWeb(w, bot, b.shelterAt.up()));
        step(b, 2, () -> act(s, b, "hotbar " + WEAPON));
        return true;
    }

    /** Inside the shelter: golden apple or healing potion until it is healthy again, then it cuts its way out. */
    private static boolean shelterTick(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        BlockPos feet = b.shelterAt;
        // a web is gone (never placed, broken, or washed away) or it was pushed out: back to fighting
        if (feet == null || !isWeb(w, feet) || !isWeb(w, feet.up()) || !bot.getBlockPos().equals(feet)) {
            b.shelter = 0; b.shelterAt = null; b.shelterCd = 300;
            return false;
        }
        boolean canHeal = hasApple(bot) || b.heals > 0;
        if (--b.shelter <= 0 || bot.getHealth() >= 16 || !canHeal) {
            b.shelter = 1; // stays "inside" until the webs are cut
            Vec3d down = new Vec3d(bot.getX(), bot.getY() - 1, bot.getZ());
            b.lookGoal = down; b.lookSpeed = 50f;
            step(b, react(), () -> act(s, b, "hotbar " + WEAPON));
            step(b, turnTicks(bot, down, 50f) + 6, () -> {
                if (isWeb(w, feet.up())) w.breakBlock(feet.up(), false);
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            });
            step(b, 8, () -> {
                if (isWeb(w, feet)) w.breakBlock(feet, false);
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                b.shelter = 0; b.shelterAt = null; b.shelterCd = 400;
            });
            return true;
        }
        if (hasApple(bot) && b.appleCd <= 0) {
            b.appleCd = 50;
            step(b, react(), () -> act(s, b, "hotbar " + GAPPLE));
            step(b, 2, () -> act(s, b, "use continuous"));
            step(b, 33, () -> act(s, b, "stop"));
            step(b, 2, () -> act(s, b, "hotbar " + WEAPON));
        } else if (b.heals > 0 && b.selfPotCd <= 0) {
            b.heals--;
            b.selfPotCd = 30;
            step(b, react(), () -> {
                throwPotion(s, w, bot.getX(), bot.getY() + 0.3, bot.getZ(), "potion:\"minecraft:strong_healing\"");
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            });
        }
        return true;
    }

    // ---------- water draining ----------

    /** Water somebody poured from a bucket: a source block that is not part of a pool, and not a bot's own. */
    private static boolean isPouredWater(ServerWorld w, BlockPos pos) {
        BlockState st = w.getBlockState(pos);
        if (!st.isOf(Blocks.WATER) || !st.getFluidState().isStill()) return false;
        for (Bot o : BOTS.values()) if (o.waterWorld == w && pos.equals(o.water)) return false;
        int sources = 0; // lakes, rivers and seas have source blocks side by side: leave those alone
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockState n = w.getBlockState(pos.offset(d));
            if (n.isOf(Blocks.WATER) && n.getFluidState().isStill()) sources++;
        }
        return sources <= 1;
    }

    /** True when the bot can reach the middle of a block and no solid block or cobweb is in the way. */
    private static boolean canReach(ServerWorld w, ServerPlayerEntity bot, BlockPos pos) {
        Vec3d eye = bot.getEyePos(), c = Vec3d.ofCenter(pos);
        if (eye.squaredDistanceTo(c) > 4.5 * 4.5) return false;
        if (bot instanceof BotPlayer bp && bp.webBetween(eye, c)) return false;
        return w.raycast(new net.minecraft.world.RaycastContext(eye, c, net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
            net.minecraft.world.RaycastContext.FluidHandling.NONE, bot)).getType() != net.minecraft.util.hit.HitResult.Type.BLOCK;
    }

    /** Water poured near the target: scoop it up with a bucket, or put a cobweb into it. */
    private static boolean drainWater(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, ServerPlayerEntity target) {
        if (b.drainCd > 0 || b.type == Type.NAKED || b.type == Type.MAFIA || BOTS.containsKey(target.getNameForScoreboard())) return false;
        net.minecraft.item.ItemStack held = bot.getInventory().getStack(WATER - 1);
        boolean bucket = b.stolenWater < 3 && (held.isOf(Items.WATER_BUCKET) || held.isOf(Items.BUCKET));
        boolean web = bot.getInventory().getStack(WEB - 1).isOf(Items.COBWEB);
        if (!bucket && !web) return false;
        BlockPos found = null;
        double best = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.iterate(target.getBlockPos().add(-3, -1, -3), target.getBlockPos().add(3, 2, 3))) {
            double d = bot.squaredDistanceTo(Vec3d.ofCenter(p));
            if (d < best && isPouredWater(w, p) && canReach(w, bot, p)) { best = d; found = p.toImmutable(); }
        }
        if (found == null) return false;
        final BlockPos at = found;
        final boolean scoop = bucket && (!web || RANDOM.nextBoolean());
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        b.drainCd = 30;
        Vec3d c = Vec3d.ofCenter(at);
        b.lookGoal = c; b.lookSpeed = 55f;
        step(b, react(), () -> {
            if (scoop) hotbar(s, b, WATER, "minecraft:bucket");
            act(s, b, "hotbar " + (scoop ? WATER : WEB));
        });
        step(b, turnTicks(bot, c, 55f) + 1, () -> {
            if (!isPouredWater(w, at) || !canReach(w, bot, at)) return; // the player was faster
            if (scoop) {
                w.setBlockState(at, Blocks.AIR.getDefaultState());
                w.playSound(null, at, net.minecraft.sound.SoundEvents.ITEM_BUCKET_FILL, net.minecraft.sound.SoundCategory.BLOCKS, 1f, 1f);
                b.stolenWater++;
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                return;
            }
            for (Direction d : Direction.values()) { // the cobweb goes in against a neighbouring block, like a real placement
                BlockPos n = at.offset(d);
                if (!w.getBlockState(n).isSolidBlock(w, n)) continue;
                Direction face = d.getOpposite();
                Vec3d point = Vec3d.ofCenter(n).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
                bot.interactionManager.interactBlock(bot, w, bot.getInventory().getStack(WEB - 1), net.minecraft.util.Hand.MAIN_HAND,
                    new net.minecraft.util.hit.BlockHitResult(point, face, n, false));
                bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                return;
            }
        });
        step(b, 3, () -> {
            hotbar(s, b, WATER, "minecraft:water_bucket"); // full again (or still full)
            act(s, b, "hotbar " + WEAPON);
        });
        return true;
    }

    /** The target is hiding in a cobweb: one bucket of the water taken from them washes it away. */
    private static boolean useStolenWater(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, ServerPlayerEntity target) {
        if (b.stolenWater <= 0 || b.drainCd > 0 || b.water != null) return false;
        BlockPos web = target.getBlockPos();
        if (!isWeb(w, web) || !canPour(w, web) || bot.getEyePos().squaredDistanceTo(Vec3d.ofCenter(web)) > 4.5 * 4.5) return false;
        final BlockPos at = web.toImmutable();
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        b.drainCd = 40;
        Vec3d c = Vec3d.ofCenter(at);
        b.lookGoal = c; b.lookSpeed = 55f;
        step(b, react(), () -> act(s, b, "hotbar " + WATER));
        step(b, turnTicks(bot, c, 55f) + 1, () -> {
            if (!isWeb(w, at) || !pourWater(b, w, at, 12)) return; // picked up again shortly after
            b.stolenWater--;
            bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        });
        step(b, 3, () -> act(s, b, "hotbar " + WEAPON));
        return true;
    }

    private static void fight(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        ServerPlayerEntity target = null;
        double best = 64 * 64; // distance (squared) from this bot to the target
        // A Null guards its owner while the owner carries the Totem Of Null
        ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
        boolean guard = b.type == Type.NULL && owner != null && owner.getEntityWorld() == w && owner.isAlive() && NullTotem.has(owner);
        ServerPlayerEntity attacker = attackerOf(b, bot, w); // whoever hit this bot in the last 5 seconds
        // J: hold the box / ring until somebody actually hits this Null or its owner (then it fights, and returns afterwards)
        if (b.type == Type.NULL && b.formation && !b.hunting && attacker == null && owner != null
                && owner.getEntityWorld() == w && owner.isAlive() && attackerOf(b, owner, w) == null) {
            idle(s, b, bot, w, owner);
            return;
        }
        if (b.hunting) {
            // the commander ("_________") ordered this Null (or the commander himself) to go after someone specific;
            // this overrides the usual nearest-enemy search until that target is dead, gone, or the order is called off
            ServerPlayerEntity locked = b.huntTarget == null ? null : s.getPlayerManager().getPlayer(b.huntTarget);
            if (locked == null || !locked.isAlive() || locked.getEntityWorld() != w || locked.isSpectator() || locked.isCreative()) {
                b.hunting = false; b.huntTarget = null;
                idle(s, b, bot, w, owner); // the order is done: go back to watching / guarding / escorting
                return;
            }
            target = locked; best = bot.squaredDistanceTo(locked);
        } else if (guard) {
            // dog mechanic: fight whoever hit the owner, or whoever the owner hit; otherwise stay at the owner's side
            // once it has picked a player it keeps going until that player is dead
            ServerPlayerEntity locked = b.lock == null ? null : s.getPlayerManager().getPlayer(b.lock);
            if (b.lock != null && (locked == null || !locked.isAlive())) { b.lock = null; locked = null; }
            if (locked != null && (locked.getEntityWorld() != w || locked.isSpectator() || locked.isCreative())) locked = null;
            target = attacker != null ? attacker : locked != null ? locked : dogTarget(owner, bot);
            if (target != null) { b.lock = target.getUuid(); best = bot.squaredDistanceTo(target); }
        } else {
            for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
                String n = p.getNameForScoreboard();
                if (p == bot || p.getEntityWorld() != w || p.isSpectator() || !p.isAlive()) continue;
                boolean isOwner = n.equals(b.owner);
                if (isOwner && b.type == Type.NULL) continue; // a Null never fights its owner
                if (p.isCreative() && !isOwner) continue;      // the owner stays a target even in creative
                Bot other = BOTS.get(n);
                if (other != null && other.herald) continue; // nobody attacks the herald
                if (other != null) {
                    // bots fight the Nulls, and the Nulls fight them
                    boolean enemy = !other.herald && !b.herald && (b.type == Type.NULL) != (other.type == Type.NULL);
                    if (!enemy && (b.type != Type.SLAYER || other.owner.equals(b.owner) && other.type == Type.SLAYER)) continue;
                }
                double d = bot.squaredDistanceTo(p);
                if (d < best) { best = d; target = p; }
            }
            // a different player hit us: turn on them instead of staying on the nearest one
            if (attacker != null) { target = attacker; best = bot.squaredDistanceTo(attacker); }
        }
        if (target == null) {
            if (b.flyTicks > 0) endFlight(s, b);
            b.cover = 0; b.fort = false; b.opening = false; b.trap = 0; b.queue.clear(); b.lastTarget = null; b.cannon = 0;
            if (b.type == Type.NULL && mineBuilt(s, b, bot, w, false)) return; // the fight is over: mine the End Stone again
            idle(s, b, bot, w, owner); // nothing to do: stroll around (a Null walks around its owner)
            return;
        }
        if (b.walking) { b.walking = false; b.wanderTo = null; act(s, b, "sprint"); } // back to running
        double dist = Math.sqrt(best);
        if (cannon(s, b, bot, w, target, dist)) return;
        if (!target.getUuid().equals(b.lastTarget)) { b.lastTarget = target.getUuid(); b.reactWait = (int) ((4 + RANDOM.nextInt(7)) / b.skill) + RANDOM.nextInt(4); } // takes a moment to lock on (longer for a weaker player)
        float health = bot.getHealth();
        boolean skilled = b.type == Type.MAFIA || b.type == Type.HARD || b.type == Type.SLAYER || b.type == Type.NULL || b.type == Type.STACKED;
        double hd = Math.hypot(target.getX() - bot.getX(), target.getZ() - bot.getZ()); // distance on the ground plane
        boolean above = target.getY() - bot.getY() > 2.0;                              // the target is in the air over us

        if (b.flyTicks <= 0 && chorus(s, b, bot, w, dist, health)) return;
        if (b.flyTicks > 0) { fly(s, b, bot, target, dist); return; }
        // elytra fighters: take off with a real elytra and firework rockets, then spear run or mace dive
        if (flier(b) && b.flyCd <= 0 && bot.isOnGround() && dist > 7 && dist < 45 && health > 8 && bot.getInventory().getStack(ROCKET - 1).isOf(Items.FIREWORK_ROCKET)) {
            startFlight(s, b);
            return;
        }

        if (b.type == Type.MAFIA && b.windCd <= 0 && bot.isOnGround()) {
            boolean needHeal = health <= 10;                                   // blast away to heal
            boolean cannotReach = target.getY() > bot.getY() + 2.5 && (bot.horizontalCollision || dist < 5); // target is up, no way there
            if (needHeal || cannotReach) {
                windLaunch(s, b, bot);
                b.windCd = needHeal ? 200 : 100;
                return;
            }
        }

        if (b.type == Type.MAFIA && b.rank >= 4 && health <= 12 && b.appleCd <= 0 && hasApple(bot)) {
            eatApple(s, b, bot, target, dist);
            b.appleCd = 600;
            return;
        }
        // take the player's water away, or wash their cobwebs off with water taken earlier
        if (drainWater(s, b, bot, w, target) || useStolenWater(s, b, bot, w, target)) { b.critWait = 0; return; }
        if (b.type == Type.NULL) { b.calmDown = 25; if (buildCover(s, b, bot, w, target, dist, health)) return; }
        if (b.type != Type.NAKED && b.type != Type.MAFIA && useSupplies(s, b, bot, w, target, dist, health)) { b.critWait = 0; return; }

        // a mace player is dropping on us: leave the landing spot (his smash misses, then we hit back) instead of standing under him
        if (b.dodgeTicks > 0) {
            if (--b.dodgeTicks == 0) { act(s, b, "stop"); b.moving = false; b.strafe = ""; }
            else { smoothLook(bot, new Vec3d(target.getX(), target.getEyeY(), target.getZ()), 38f); return; }
        }
        if (b.dodgeCd <= 0 && target.getMainHandStack().isOf(Items.MACE) && target.fallDistance > 2.5
                && target.getVelocity().y < -0.3 && target.getY() > bot.getY() + 1.0 && hd < 5.5) {
            b.dodgeTicks = 12;
            b.dodgeCd = 50;
            act(s, b, "unsprint");
            act(s, b, "move backward");
            act(s, b, "move " + (RANDOM.nextBoolean() ? "left" : "right"));
            b.moving = false;
            b.strafe = "";
            return;
        }

        // a flicker of attention elsewhere: half a second without aiming or swinging, now and then
        if (b.distract > 0) { b.distract--; chase(s, b, above ? hd > 2.5 : dist > 2.6); return; }
        if (dist < 8 && RANDOM.nextDouble() < sloppy / 450.0) b.distract = 4 + RANDOM.nextInt(8);
        // low health: panic. Worse aim, jumpy, now and then a stumble
        boolean panic = health <= 6;
        if (panic && bot.isOnGround() && RANDOM.nextInt(20) == 0) act(s, b, "jump once");
        // turn toward the target over a few ticks instead of snapping, with a little error (none when he is overhead)
        if (health < b.lastHealth - 0.4f) b.flinch = 8; // got hit: the mouse jerks, the next few swings are off
        b.lastHealth = health;
        if (b.flinch > 0) b.flinch--;
        if (RANDOM.nextInt(200) == 0) b.skill = Math.max(0.5, Math.min(1.0, b.skill + (RANDOM.nextDouble() - 0.5) * 0.14)); // good and bad streaks
        double tSpeed = Math.hypot(target.getVelocity().x, target.getVelocity().z); // a running target is harder to track
        double miss = (hd < 1.5 ? 0.1 : (skilled ? 0.16 : 0.3) + tSpeed * 1.4) * (1.7 - b.skill) * (panic ? 2.5 : 1.0)
            * sloppy * (b.flinch > 0 ? 2.5 : 1.0);
        Vec3d want = new Vec3d(
            target.getX() + (RANDOM.nextDouble() - 0.5) * miss,
            target.getEyeY() - 0.25 + (RANDOM.nextDouble() - 0.5) * miss,
            target.getZ() + (RANDOM.nextDouble() - 0.5) * miss);
        b.aim = b.aim == null || b.aim.squaredDistanceTo(want) > 64 ? want
            : b.aim.add(want.subtract(b.aim).multiply((skilled ? 0.55 : 0.4) * (0.8 + 0.4 * b.skill)));
        smoothLook(bot, b.aim, (skilled ? 30f : 20f) * (0.8f + 0.4f * (float) b.skill)); // limited turn speed, like a mouse
        // combo spacing: stay at the edge of reach instead of walking into the target
        // target in the air over us: do not run in circles under him, wait for him to come down
        chase(s, b, above ? hd > 2.5 : dist > 2.6);
        strafe(s, b, dist < 5 && !(above && hd < 4), skilled);
        hop(s, b, bot, !above && dist > 4.5);

        double reach = 3.0; // same as a player
        boolean falling = !bot.isOnGround() && bot.getVelocity().y < -0.1;
        boolean kit = b.type != Type.NAKED;
        b.blockSeen = target.isBlocking() ? b.blockSeen + 1 : 0;
        if (dist > reach) return;
        if (b.reactWait > 0) { b.reactWait--; return; }

        // Null: hold the shield up between swings, drop it just before the next attack (commanders have a totem, no shield)
        if (b.type == Type.NULL && !b.herald) {
            if (b.guarding) {
                if (b.attackCd <= 2 || dist > 4.5) {
                    act(s, b, "stop");
                    b.guarding = false;
                    b.moving = false;
                    b.strafe = "";
                }
                return;
            }
            if (b.attackCd > 7 && dist <= 4) {
                act(s, b, "use continuous");
                b.guarding = true;
                return;
            }
        }
        if (b.stun > 0 && --b.stun == 0) {
            swapHit(s, b, MACE);
            return;
        }
        // shield up: swap to the axe and hit on the same tick (after a short reaction time)
        if (kit && b.type != Type.MAFIA && !b.herald && !flier(b) && b.blockSeen >= (skilled ? 3 : 8)) {
            swapHit(s, b, AXE);
            if (canMace(b) && falling && bot.fallDistance > 2.0) swapHit(s, b, MACE); // stun slam: axe, then the mace on the same tick
            b.blockSeen = 0;
            return;
        }
        // falling: attribute swap from sword to mace for the smash
        if (kit && canMace(b) && falling && bot.fallDistance > 2.0 && b.attackCd <= 3) {
            swapHit(s, b, MACE);
            return;
        }
        if (b.attackCd > 0) {
            // an impatient click: swings before the cooldown is back (a weak hit) now and then
            if (b.attackCd <= 5 && dist <= reach && RANDOM.nextDouble() < sloppy / 45.0) {
                act(s, b, "attack once");
                b.attackCd = cooldown(b.type) + RANDOM.nextInt(4);
            }
            return;
        }

        // critical hit: jump, stop sprinting, strike on the way down
        if (b.critWait > 0) {
            if (falling && bot instanceof BotPlayer bp && bp.critReady()) {
                act(s, b, "attack crit");
                b.critWait = 0;
                b.attackCd = cooldown(b.type);
                b.resprint = 2;
            } else if (--b.critWait == 0) b.resprint = 1;
            return;
        }
        if (skilled && bot.isOnGround() && RANDOM.nextInt(3) == 0) {
            act(s, b, "unsprint");
            act(s, b, "jump once");
            b.critWait = 14;
            return;
        }
        if (RANDOM.nextDouble() < sloppy / ((skilled ? 12 : 6) * b.skill + 1)) { b.attackCd = 2 + RANDOM.nextInt(7); return; } // hesitates, swings a moment late
        act(s, b, "attack once");
        b.attackCd = cooldown(b.type) + RANDOM.nextInt(skilled ? 4 : 7);
        act(s, b, "unsprint"); // sprint reset for extra knockback on the next hit
        if (skilled && dist < 2.4 && RANDOM.nextBoolean()) act(s, b, "move backward"); // s-tap to keep spacing
        b.resprint = 2 + RANDOM.nextInt(2);
    }


    // ---------- K: calm ----------

    /** K was pressed: no fighting, the bot just walks around (a Null walks around its owner) and mines its End Stone. */
    private static void calmTick(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w) {
        if (b.flyTicks > 0) { // never take the elytra off in mid-air: glide down gently first
            if (bot.isOnGround() || bot.isTouchingWater() || ++b.fTick > 400) endFlight(s, b);
            else {
                Vec3d dir = bot.getRotationVec(1f);
                smoothLook(bot, new Vec3d(bot.getX() + dir.x * 20, bot.getEyeY() - 7, bot.getZ() + dir.z * 20), 6f);
                return;
            }
        }
        if (b.guarding || b.airGuard) {
            act(s, b, "stop");
            b.guarding = false; b.airGuard = false; b.moving = false; b.strafe = "";
        }
        b.lock = null; b.critWait = 0; b.stun = 0; b.dodgeTicks = 0; b.cover = 0; b.fort = false; b.opening = false; b.trap = 0; b.queue.clear();
        b.calmDown = 0;
        if (b.type == Type.NULL && mineBuilt(s, b, bot, w, false)) return;
        idle(s, b, bot, w, s.getPlayerManager().getPlayer(b.owner));
    }

    // ---------- Null: End Stone cover ----------

    private static final int MAX_BUILT = 36;

    /** Obsidian or End Stone: what this bot built (and has to mine / remove again). */
    private static boolean isBuilt(ServerWorld w, BlockPos q) {
        BlockState st = w.getBlockState(q);
        return st.isOf(Blocks.END_STONE) || st.isOf(Blocks.NETHERRACK) || st.isOf(Blocks.OBSIDIAN);
    }

    /** Puts a block on this bot's to-do list: it places them one at a time, looking at each one first. */
    private static boolean queueBlock(ServerWorld w, Bot b, BlockPos pos, boolean obsidian) {
        if (b.built.size() + b.queue.size() >= MAX_BUILT || w.isOutOfHeightLimit(pos)) return false;
        if (!w.getBlockState(pos).isAir() || !w.getFluidState(pos).isEmpty() || w.getBlockEntity(pos) != null) return false;
        b.queue.add(new Place(pos.toImmutable(), obsidian));
        b.builtWorld = w;
        return true;
    }

    /**
     * Places one block like a player: the block comes out of the inventory (obsidian is moved into the free hotbar slot),
     * is held, and placed against a neighbouring block with a real interaction. It is used up.
     */
    private static boolean placeBlock(MinecraftServer s, ServerWorld w, Bot b, ServerPlayerEntity bot, Place p) {
        BlockPos pos = p.pos();
        if (w.isOutOfHeightLimit(pos) || !w.getBlockState(pos).isAir() || !w.getFluidState(pos).isEmpty()) return false;
        if (!w.getOtherEntities(null, new net.minecraft.util.math.Box(pos), e -> !e.isSpectator()).isEmpty()) return false; // somebody stands there
        net.minecraft.item.Item want = p.obsidian() ? Items.OBSIDIAN : ("netherrack".equals(b.blockItem) ? Items.NETHERRACK : Items.END_STONE);
        int hot = p.obsidian() ? PEARL - 1 : WEB - 1;
        if (p.obsidian() && !bot.getInventory().getStack(hot).isOf(Items.OBSIDIAN)) {
            if (!bot.getInventory().getStack(23).isOf(Items.OBSIDIAN)) return false;
            swapSlots(bot, 23, hot);
        }
        net.minecraft.item.ItemStack stack = bot.getInventory().getStack(hot);
        if (!stack.isOf(want)) return false; // out of blocks
        bot.getInventory().setSelectedSlot(hot);
        for (Direction d : Direction.values()) {
            BlockPos n = pos.offset(d);
            if (!w.getBlockState(n).isSolidBlock(w, n)) continue;
            Vec3d face = Vec3d.ofCenter(pos).add(d.getOffsetX() * 0.5, d.getOffsetY() * 0.5, d.getOffsetZ() * 0.5);
            net.minecraft.util.hit.BlockHitResult hit = new net.minecraft.util.hit.BlockHitResult(face, d.getOpposite(), n, false);
            if (bot.interactionManager.interactBlock(bot, w, stack, net.minecraft.util.Hand.MAIN_HAND, hit).isAccepted()) {
                b.built.add(pos.toImmutable());
                b.builtWorld = w;
                return true;
            }
        }
        return false;
    }

    /** One step of building: turn to the next block, wait a few ticks, place it with a swing. True while there is something left to place. */
    private static boolean buildTick(Bot b, ServerPlayerEntity bot, ServerWorld w) {
        Place p = b.queue.peek();
        if (p == null) return false;
        if (b.builtWorld != w) { b.queue.clear(); return false; }
        Vec3d c = Vec3d.ofCenter(p.pos());
        smoothLook(bot, c, 32f);
        if (b.placeWait > 0) { b.placeWait--; return true; }
        if (turnTicks(bot, c, 32f) > 1 && b.lookTries++ < 10) return true;
        b.lookTries = 0;
        b.queue.poll();
        if (bot.getEyePos().squaredDistanceTo(c) <= 5.2 * 5.2 && placeBlock(w.getServer(), w, b, bot, p)) bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        b.placeWait = 2 + RANDOM.nextInt(3);
        return true;
    }

    /**
     * Obsidian trap: a target that stands still close by gets walled in (4 sides, 2 high, roof), block by block like a player
     * would, so a target that moves away in time escapes. The Null waits outside, then opens one wall block and fights on.
     * The trap is never permanent: it is opened after a few seconds and goes away with the Null.
     */
    private static boolean trapTarget(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, ServerPlayerEntity target, double dist, float health) {
        if (b.trapCd > 0 || b.trap > 0 || !b.queue.isEmpty() || health <= 10 || dist < 2.2 || dist > 4.2) return false;
        if (!target.isOnGround() || target.isCreative() || target.isSpectator() || RANDOM.nextInt(50) != 0) return false;
        BlockPos feet = target.getBlockPos();
        if (!w.getBlockState(feet).isAir() || !w.getBlockState(feet.up()).isAir() || w.getBlockState(feet.down()).isAir() || !w.getFluidState(feet).isEmpty()) return false;
        int n = 0;
        for (int h = 0; h <= 1; h++)
            for (Direction d : Direction.Type.HORIZONTAL)
                if (queueBlock(w, b, feet.up(h).offset(d), true)) n++;
        if (queueBlock(w, b, feet.up(2), true)) n++;
        if (n < 5) { b.queue.clear(); b.trapCd = 200; return false; }
        b.trap = 160 + RANDOM.nextInt(60);
        b.trapCd = 1200;
        act(s, b, "stop"); b.moving = false; b.strafe = "";
        return true;
    }

    /**
     * A Null builds with End Stone. At 5 hearts or less it walls itself in (4 sides, 2 high, roof) and heals; while a target is
     * 5 to 16 blocks away it sometimes puts a 3 wide, 2 high wall in front of itself and waits behind it for a moment. Up close
     * it can trap the target in obsidian. Blocks go down one at a time. Afterwards it opens the cover again (only what it can
     * reach) and keeps fighting. Returns true if it used this tick.
     */
    private static boolean buildCover(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, ServerPlayerEntity target, double dist, float health) {
        if (!b.built.isEmpty() && b.builtWorld != w) dropBuilt(b);
        if (b.cover > 0) { // waiting behind the cover: heal, look at the target
            b.cover--;
            chase(s, b, false);
            b.strafe = "";
            smoothLook(bot, new Vec3d(target.getX(), target.getEyeY(), target.getZ()), 20f);
            if (b.cover == 0 || b.fort && health >= 16) { b.cover = 0; b.opening = true; }
            else { useSupplies(s, b, bot, w, target, dist, health); return true; }
        }
        if (b.trap > 0) { // waiting outside the obsidian cage
            b.trap--;
            chase(s, b, false);
            b.strafe = "";
            smoothLook(bot, new Vec3d(target.getX(), target.getEyeY(), target.getZ()), 20f);
            if (b.trap > 0 && dist <= 7) { useSupplies(s, b, bot, w, target, dist, health); return true; }
            b.trap = 0; b.opening = true; b.openMax = 1; // open one block, then the fight goes on
        }
        if (b.opening) { // open the cover up again
            if (mineBuilt(s, b, bot, w, true)) return true;
            b.opening = false; b.fort = false; b.buildCd = 100;
            return false;
        }
        if (b.buildCd > 0 || !bot.isOnGround()) return false;
        if (health <= 10 && dist < 14 && !b.fort) { // fort
            BlockPos feet = bot.getBlockPos();
            int n = 0;
            for (int h = 0; h <= 1; h++)
                for (Direction d : Direction.Type.HORIZONTAL)
                    if (queueBlock(w, b, feet.up(h).offset(d), false)) n++;
            if (queueBlock(w, b, feet.up(2), false)) n++;
            if (n > 0) {
                b.fort = true; b.cover = 160; b.buildCd = 60;
                act(s, b, "stop"); b.moving = false; b.strafe = "";
                return true;
            }
        }
        if (dist >= 5 && dist <= 16 && health > 10 && RANDOM.nextInt(25) == 0) { // wall between us and the target
            Direction dir = Direction.getFacing(target.getX() - bot.getX(), 0, target.getZ() - bot.getZ());
            BlockPos c = bot.getBlockPos().offset(dir, 2);
            if (w.getBlockState(c.down()).isAir()) return false; // no floating walls
            Direction side = dir.rotateYClockwise();
            int n = 0;
            for (int i = -1; i <= 1; i++) for (int h = 0; h <= 1; h++) if (queueBlock(w, b, c.offset(side, i).up(h), false)) n++;
            if (n > 0) {
                b.cover = 50 + RANDOM.nextInt(40); b.buildCd = 140;
                act(s, b, "stop"); b.moving = false; b.strafe = "";
                return true;
            }
        }
        return trapTarget(s, b, bot, w, target, dist, health);
    }

    /**
     * Mines the blocks this bot placed: walks to the nearest one, looks at it and breaks it (obsidian takes longer), one block
     * at a time. {@code reachOnly}: only what is within reach, without walking (used to open a wall in the middle of a fight;
     * {@code openMax} limits how many it opens). Returns true while it is busy with that.
     */
    private static boolean mineBuilt(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w, boolean reachOnly) {
        if (b.built.isEmpty()) return false;
        if (b.builtWorld != w) { dropBuilt(b); return false; }
        if (!reachOnly && b.calmDown > 0) { b.calmDown--; return false; } // a short moment after the fight
        b.built.removeIf(q -> !isBuilt(w, q));
        if (b.built.isEmpty()) return false;
        Vec3d eye = bot.getEyePos();
        BlockPos near = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos q : b.built) {
            double d = eye.squaredDistanceTo(Vec3d.ofCenter(q));
            if (d < bd) { bd = d; near = q; }
        }
        if (bd > 4.4 * 4.4) {
            if (reachOnly) return false;
            smoothLook(bot, Vec3d.ofCenter(near), 20f);
            chase(s, b, true);
            hop(s, b, bot, bd > 36);
            if (bot.horizontalCollision && bot.isOnGround()) act(s, b, "jump once");
            return true;
        }
        chase(s, b, false);
        Vec3d c = Vec3d.ofCenter(near);
        smoothLook(bot, c, 35f);
        if (b.mineCd > 0) return true;
        if (turnTicks(bot, c, 35f) > 1) return true;
        if (!near.equals(b.mineTarget)) { b.mineTarget = near; b.mineProg = 0; }
        boolean obs = w.getBlockState(near).isOf(Blocks.OBSIDIAN);
        if (b.mineProg % 4 == 0) bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        if (++b.mineProg < (obs ? 14 : 5)) return true; // breaking takes time
        b.mineProg = 0; b.mineTarget = null;
        net.minecraft.block.Block mined = w.getBlockState(near).getBlock();
        w.breakBlock(near, false); // vanilla break effect and sound
        bot.getInventory().insertStack(new net.minecraft.item.ItemStack(mined.asItem())); // the block goes back into the inventory
        b.built.remove(near);
        b.mineCd = 1 + RANDOM.nextInt(3);
        if (reachOnly && b.openMax > 0 && --b.openMax == 0) { b.opening = false; b.fort = false; b.buildCd = 100; }
        return true;
    }

    /** The bot is gone (died, cleared, server stopping): its blocks (End Stone, obsidian trap) go with it. */
    private static void dropBuilt(Bot b) {
        if (b.builtWorld != null)
            for (BlockPos q : b.built)
                if (isBuilt(b.builtWorld, q)) b.builtWorld.setBlockState(q, Blocks.AIR.getDefaultState());
        b.built.clear();
        b.queue.clear();
        b.builtWorld = null;
        b.cover = 0; b.fort = false; b.opening = false; b.trap = 0; b.openMax = 0; b.mineProg = 0; b.mineTarget = null;
    }

    // ---------- the herald as a companion ----------

    private static final String[] CHAT_IDLE = {
        "Quiet around here.", "Still with you.", "Say the word and I will blow the horn again.",
        "Keep your armor topped up. H is there for a reason.", "I could use some action, honestly.",
        "The Nulls have things under control.", "Nice spot. I would build here." };
    private static final String[] CHAT_BATTLE = {
        "I have eyes on it.", "Watch your left.", "Looking good out there.", "Do not get cocky.",
        "Let them come to you.", "Keep your armor up, you can mend between rounds." };
    private static final String[] CHAT_SKY = {
        "The view from up here is great.", "Everything looks small from up here.", "Flying never gets old." };

    private static String pickLine(String[] lines) { return lines[RANDOM.nextInt(lines.length)]; }

    private static void chat(MinecraftServer s, ServerPlayerEntity bot, String text) {
        s.getPlayerManager().broadcast(Text.translatable("chat.type.text", bot.getDisplayName(), Text.literal(text)), false);
    }

    /** The herald answers his owner in chat: always when addressed, otherwise now and then. */
    private static void onChat(ServerPlayerEntity sender, String text) {
        if (sender == null || text == null) return;
        List<Bot> mine = new ArrayList<>();
        for (Bot c : commandersOf(sender.getNameForScoreboard())) if (c.companion) mine.add(c);
        if (mine.isEmpty()) return;
        String m = text.toLowerCase(Locale.ROOT);
        Bot h = mine.get(0); // the lead answers, unless one is called by letter ("commander w") or by his full name
        for (Bot c : mine) {
            String letter = c.name.replace("_", "").toLowerCase(Locale.ROOT);
            if (m.contains(c.name) || !letter.isEmpty() && m.matches("(?s).*\\bcommander[ ,]+" + letter + "\\b.*")) { h = c; break; }
        }
        final Bot hh = h;
        MinecraftServer s = sender.getEntityWorld().getServer();
        if (s == null) return;
        ServerPlayerEntity hp = s.getPlayerManager().getPlayer(h.name);
        if (hp == null || hp.getEntityWorld() != sender.getEntityWorld() || hp.squaredDistanceTo(sender) > 64 * 64) return;
        if (m.contains("restock") || m.contains("re-stock") || m.contains("resupply") || m.contains("refill") || m.contains("supplies")) {
            later(20 + RANDOM.nextInt(20), () -> {
                ServerPlayerEntity again = s.getPlayerManager().getPlayer(hh.name);
                if (again == null) return;
                if (hh.restock) return;
                if (hh.restockCd > 0) { chat(s, again, "Give me a moment, I just restocked you."); return; }
                hh.restock = true; hh.restockWait = 0; hh.chatLook = 0;
                chat(s, again, "On my way.");
            });
            return;
        }
        boolean called = m.contains("commander") || m.contains(h.name);
        if (formationOrder(s, sender, h, m)) return; // "box around me" works without saying "commander"
        if (called && commanderOrder(s, sender, h, m)) return;
        if (!called && RANDOM.nextInt(100) >= 70) return;
        String reply = replyTo(m);
        later(25 + RANDOM.nextInt(40), () -> {
            ServerPlayerEntity again = s.getPlayerManager().getPlayer(hh.name);
            if (again == null) return;
            chat(s, again, reply);
            hh.chatLook = 80;
            hh.chatCd = 1200 + RANDOM.nextInt(1800);
        });
    }

    /** owner name -> the player a "kill" order sent the Nulls after, so "commander, stop" knows who to call off. */
    private static final Map<String, UUID> COMMANDER_HUNT = new HashMap<>();

    private static void heraldSay(MinecraftServer s, Bot h, int delay, String text) {
        later(delay, () -> { ServerPlayerEntity hp = s.getPlayerManager().getPlayer(h.name); if (hp != null) chat(s, hp, text); });
    }

    /** Whoever the player is currently looking at, for "kill that" / "kill them" style orders. */
    private static ServerPlayerEntity lookTarget(ServerPlayerEntity sender) {
        Vec3d eye = sender.getCameraPosVec(1f);
        Vec3d look = sender.getRotationVec(1f).normalize();
        ServerPlayerEntity best = null;
        double bestDot = Math.cos(Math.toRadians(25));
        for (ServerPlayerEntity p : sender.getEntityWorld().getServer().getPlayerManager().getPlayerList()) {
            if (p == sender || p.getEntityWorld() != sender.getEntityWorld()) continue;
            Vec3d to = p.getBoundingBox().getCenter().subtract(eye);
            double dist = to.length();
            if (dist > 50 || dist < 0.1) continue;
            double dot = to.normalize().dotProduct(look);
            if (dot > bestDot) { bestDot = dot; best = p; }
        }
        return best;
    }

    /**
     * "box around me", "circle around me", "form up", "swap formation" (swaps box and circle), "break formation" (releases them).
     * Whole words only, so "bring me food" is not a ring. True if the message was a formation order.
     */
    private static boolean formationOrder(MinecraftServer s, ServerPlayerEntity sender, Bot h, String m) {
        boolean release = m.matches("(?s).*\\b(break formation|break the formation|disband|release (them|the nulls)|dismiss|at ease|break up)\\b.*");
        if (release) {
            if (formationShape(sender) != 0) { setFormation(s, sender, 0); heraldSay(s, h, 15, "Breaking formation."); }
            return true;
        }
        boolean ring = m.matches("(?s).*\\b(ring|circle)\\b.*");
        boolean box = m.matches("(?s).*\\b(box|square)\\b.*");
        boolean form = m.matches("(?s).*\\b(formation|form up|form a|form on|form around|swap)\\b.*");
        if (!(ring || box || form)) return false;
        if (!(form || m.contains("around"))) return false; // "the box is nice" is just talk
        int shape = ring && !box ? 2 : box && !ring ? 1 : formationShape(sender) == 1 ? 2 : 1; // "swap" / "form up" flips the shape
        setFormation(s, sender, shape);
        heraldSay(s, h, 15, shape == 2 ? "Forming a ring around you." : "Forming a box around you.");
        return true;
    }

    /**
     * "commander" chat orders. Returns true if the message was one of these (whether or not it could be carried out),
     * so the generic chit-chat reply in onChat() does not also fire.
     */
    private static boolean commanderOrder(MinecraftServer s, ServerPlayerEntity sender, Bot h, String m) {
        if (m.contains("wither")) { // permission for the wither cannon
            boolean no = m.contains("not ") || m.contains("n't") || m.contains("dont") || m.contains("disable") || m.contains("stop") || m.contains(" no ") || m.startsWith("no ");
            if (no) { WITHER_OK.remove(h.owner); heraldSay(s, h, 15, "No wither cannons. Understood."); }
            else { WITHER_OK.add(h.owner); heraldSay(s, h, 15, "Wither cannons are allowed. I will use them when it is worth it."); }
            return true;
        }
        if (m.contains("stand down") || m.contains("stop")) { commanderStop(s, h); return true; }
        java.util.regex.Matcher km = java.util.regex.Pattern.compile(
            "\\b(?:kill|attack|take out|get rid of)\\b(?:\\s+(?:that|them|him|her|it|this|me))?(?:\\s+([a-zA-Z0-9_]{2,16}))?").matcher(m);
        if (km.find()) {
            commanderKill(s, sender, h, km.group(1));
            return true;
        }
        java.util.regex.Matcher fm = java.util.regex.Pattern.compile(
            "\\b(?:get|bring|fetch|give)\\s+me\\s+(?:an?|some|the)?\\s*([a-z0-9_ ]{2,30})").matcher(m);
        if (fm.find()) { commanderFetch(s, sender, h, fm.group(1).trim()); return true; }
        java.util.regex.Matcher bm = java.util.regex.Pattern.compile(
            "\\b(?:build|construct)\\s+(?:me\\s+)?(?:an?|the)?\\s*([a-z0-9_ ]{2,30})").matcher(m);
        if (bm.find()) { commanderBuild(s, sender, h, bm.group(1).trim()); return true; }
        return false;
    }

    /** "commander, stop [them]" / "commander, stand down": calls off whatever kill order is in effect, they go back to watching. */
    private static void commanderStop(MinecraftServer s, Bot h) {
        UUID ordered = COMMANDER_HUNT.remove(h.owner);
        if (ordered == null) { heraldSay(s, h, 15, "Nothing to call off."); return; }
        for (Bot b : BOTS.values()) {
            if (!b.owner.equals(h.owner) || b.type != Type.NULL) continue;
            if (b.hunting && ordered.equals(b.huntTarget)) { b.hunting = false; b.huntTarget = null; }
        }
        heraldSay(s, h, 15, "Standing down. We will just watch.");
    }

    /** "commander, kill/attack <name>" (or "kill that/them", meaning whoever the owner is looking at): sends the owner's
     *  Nulls (and the commander himself, who is one) after a single target. Bodyguards stay put. Never a Null. */
    private static void commanderKill(MinecraftServer s, ServerPlayerEntity sender, Bot h, String who) {
        ServerPlayerEntity target = who == null ? lookTarget(sender) : null;
        if (target == null && who != null) {
            for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
                String n = p.getNameForScoreboard();
                if (n.equalsIgnoreCase(who) || n.toLowerCase(Locale.ROOT).contains(who.toLowerCase(Locale.ROOT))) { target = p; break; }
            }
        }
        if (target == null) { heraldSay(s, h, 20, "I do not see anyone to go after."); return; }
        if (target.getNameForScoreboard().equals(h.owner)) { heraldSay(s, h, 20, "I will not turn on you."); return; }
        if (isCommanderName(target.getNameForScoreboard())) return;
        Bot targetBot = BOTS.get(target.getNameForScoreboard());
        if (targetBot != null && targetBot.type == Type.NULL) { heraldSay(s, h, 20, "I will not raise a hand against a Null."); return; }
        UUID targetId = target.getUuid();
        String name = target.getNameForScoreboard();
        COMMANDER_HUNT.put(h.owner, targetId);
        int sent = 0;
        for (Bot b : BOTS.values()) {
            if (!b.owner.equals(h.owner) || b.type != Type.NULL) continue; // this also catches the herald: he is typed NULL too
            if (!b.herald && isBodyguard(b)) continue; // bodyguards stay on the owner, not sent off
            b.hunting = true; b.huntTarget = targetId;
            if (b.herald && b.cState != 0) endCompanionFlight(s, b);
            sent++;
        }
        heraldSay(s, h, 15 + RANDOM.nextInt(15), sent > 1 ? "On it. We are going after " + name + "."
            : "On it. " + name + " will not see it coming.");
    }

    /** "commander, get/bring/fetch me a/an/some <item>": he runs over and hands it to the owner. */
    private static void commanderFetch(MinecraftServer s, ServerPlayerEntity sender, Bot h, String phrase) {
        String normalized = phrase.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", "").trim().replace(' ', '_');
        if (normalized.isEmpty()) return;
        net.minecraft.item.Item item = net.minecraft.registry.Registries.ITEM.get(net.minecraft.util.Identifier.of("minecraft", normalized));
        if (item == net.minecraft.item.Items.AIR && normalized.endsWith("s"))
            item = net.minecraft.registry.Registries.ITEM.get(net.minecraft.util.Identifier.of("minecraft", normalized.substring(0, normalized.length() - 1)));
        if (item == net.minecraft.item.Items.AIR) { heraldSay(s, h, 20, "I do not know what that is."); return; }
        if (h.restockCd > 0 && !h.restock) { heraldSay(s, h, 20, "Give me a moment, I just restocked you."); return; }
        h.fetchItem = net.minecraft.registry.Registries.ITEM.getId(item).toString();
        h.restock = true; h.restockWait = 0; h.chatLook = 0;
        heraldSay(s, h, 10 + RANDOM.nextInt(15), "Coming right up.");
    }

    /** "commander, build/construct [me] a <wall/tower/platform/bridge/house>": a simple preset structure near the owner. */
    private static void commanderBuild(MinecraftServer s, ServerPlayerEntity sender, Bot h, String phrase) {
        String m = phrase.toLowerCase(Locale.ROOT);
        String kind = m.contains("tower") ? "tower"
            : m.contains("house") || m.contains("home") || m.contains("shelter") ? "house"
            : m.contains("bridge") ? "bridge"
            : m.contains("wall") ? "wall"
            : m.contains("platform") || m.contains("floor") ? "platform" : null;
        if (kind == null) { heraldSay(s, h, 20, "I can build a wall, a tower, a platform, a bridge or a house, say which."); return; }
        String ownerName = h.owner;
        heraldSay(s, h, 20, "On it.");
        later(30 + RANDOM.nextInt(20), () -> {
            ServerPlayerEntity owner = s.getPlayerManager().getPlayer(ownerName);
            ServerPlayerEntity hp = s.getPlayerManager().getPlayer(h.name);
            if (owner == null || hp == null) return;
            ServerWorld w = (ServerWorld) owner.getEntityWorld();
            Vec3d f = cardinal(owner.getYaw());
            Vec3d spot = groundSpot(w, owner.getX() + f.x * 5, owner.getY(), owner.getZ() + f.z * 5);
            if (spot == null) spot = new Vec3d(owner.getX() + f.x * 5, owner.getY(), owner.getZ() + f.z * 5);
            buildStructure(w, kind, spot, f);
            chat(s, hp, "Done.");
        });
    }

    /** Fills a box (inclusive on both corners) with a block, skipping block entities and unbreakable blocks (e.g. bedrock). */
    private static void fill(ServerWorld w, BlockPos a, BlockPos b, BlockState state) {
        int x0 = Math.min(a.getX(), b.getX()), x1 = Math.max(a.getX(), b.getX());
        int y0 = Math.min(a.getY(), b.getY()), y1 = Math.max(a.getY(), b.getY());
        int z0 = Math.min(a.getZ(), b.getZ()), z1 = Math.max(a.getZ(), b.getZ());
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
            BlockPos pos = new BlockPos(x, y, z);
            if (w.getBlockEntity(pos) != null || w.getBlockState(pos).getHardness(w, pos) < 0) continue;
            w.setBlockState(pos, state, 3);
        }
    }

    /** A few simple preset builds for "commander, build me a ___". Rough and quick, not a general construction system. */
    private static void buildStructure(ServerWorld w, String kind, Vec3d basePos, Vec3d f) {
        BlockState brick = Blocks.STONE_BRICKS.getDefaultState();
        BlockState plank = Blocks.OAK_PLANKS.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState();
        BlockPos base = BlockPos.ofFloored(basePos);
        Vec3d side = new Vec3d(-f.z, 0, f.x);
        int sx = (int) Math.round(side.x), sz = (int) Math.round(side.z);
        int fx = (int) Math.round(f.x), fz = (int) Math.round(f.z);
        switch (kind) {
            case "wall" -> fill(w, base.add(sx * -3, 0, sz * -3), base.add(sx * 3, 3, sz * 3), brick);
            case "tower" -> {
                fill(w, base.add(-1, 0, -1), base.add(1, 11, 1), brick);
                fill(w, base.add(0, 0, 0), base.add(0, 10, 0), air); // hollow the centre column
            }
            case "platform" -> fill(w, base.add(sx * -3 - fx, -1, sz * -3 - fz), base.add(sx * 3 + fx * 10, -1, sz * 3 + fz * 10), brick);
            case "bridge" -> { for (int i = 0; i <= 14; i++) { BlockPos p = base.add(fx * i, -1, fz * i); fill(w, p.add(sx, 0, sz), p.add(-sx, 0, -sz), brick); } }
            case "house" -> {
                fill(w, base.add(-2, 0, -2), base.add(2, 3, 2), plank);
                fill(w, base.add(-1, 0, -1), base.add(1, 2, 1), air); // hollow it out
                BlockPos door = base.add(fx * 2, 0, fz * 2);
                w.setBlockState(door, air, 3);
                w.setBlockState(door.up(), air, 3);
            }
        }
    }

    /** One shulker slot: "slot, item id, count, components" (components may be empty). */
    private static String shulkerSlot(int slot, String id, int count, String components) {
        return "{slot:" + slot + ",item:{id:\"" + id + "\",count:" + count + (components.isEmpty() ? "" : ",components:{" + components + "}") + "}}";
    }

    /**
     * Gives the owner a shulker box with a full restock: netherite armor (flow trim, quartz; the chestplate has the snout trim in quartz)
     * and the supplies. It is always a fresh, full kit. Returns what was handed over.
     */
    private static String restockOwner(MinecraftServer s, ServerPlayerEntity owner) {
        List<String> slots = new ArrayList<>();
        int n = 0;
        String[][] armor = {{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}};
        for (String[] a : armor) {
            String pattern = a[0].equals("chest") ? "snout" : "flow";
            slots.add(shulkerSlot(n++, "minecraft:netherite_" + a[1], 1,
                "\"minecraft:enchantments\":" + armorEnchants(a[0]) + ",\"minecraft:trim\":{pattern:\"minecraft:" + pattern + "\",material:\"minecraft:quartz\"}"));
        }
        slots.add(shulkerSlot(n++, "minecraft:golden_apple", 16, ""));
        slots.add(shulkerSlot(n++, "minecraft:ender_pearl", 16, ""));
        slots.add(shulkerSlot(n++, "minecraft:experience_bottle", 32, ""));
        slots.add(shulkerSlot(n++, "minecraft:firework_rocket", 32, "\"minecraft:fireworks\":{flight_duration:3}"));
        for (int i = 0; i < 6; i++) // potions do not stack
            slots.add(shulkerSlot(n++, "minecraft:splash_potion", 1, "\"minecraft:potion_contents\":{potion:\"minecraft:strong_healing\"}"));
        run(s, "give " + owner.getNameForScoreboard() + " minecraft:shulker_box[container=[" + String.join(",", slots) + "]] 1");
        return "a shulker box with armor, 16 golden apples, 16 ender pearls, 6 healing potions, 32 XP bottles and 32 rockets";
    }

    private static String replyTo(String m) {
        if (m.matches(".*\\b(hi|hello|hey|yo|sup)\\b.*")) return pickLine(new String[]{"Hey.", "Hello. All quiet here.", "Yo. Need anything?"});
        if (m.contains("how are you") || m.contains("how r u") || m.contains("hru")) return pickLine(new String[]{"Doing fine, just watching over you.", "Can not complain. The air is nice up there."});
        if (m.contains("thank") || m.matches(".*\\b(ty|thx)\\b.*")) return pickLine(new String[]{"Anytime.", "Of course."});
        if (m.contains("fight") || m.contains("battle") || m.contains("attack") || m.contains("enemy")) return pickLine(new String[]{"I am watching. You have got this.", "Say when. The Nulls are ready."});
        if (m.contains("fly") || m.contains("elytra")) return pickLine(new String[]{"I will go up for a bit. Stay close.", "The best part of the day, honestly."});
        if (m.contains("help")) return "I am right here. H mends your armor, K calms the bots down.";
        if (m.contains("?")) return pickLine(new String[]{"Hard to say. Ask me again after the next fight.", "Good question. I have no answer yet.", "Probably."});
        return pickLine(new String[]{"Understood.", "Right.", "Noted.", "Fair enough.", "I hear you."});
    }

    /** Where a fight is going on near the owner: somebody was hit in the last 4 seconds, or the owner is hitting something. */
    private static Vec3d battleFocus(MinecraftServer s, ServerPlayerEntity owner, ServerWorld w) {
        Vec3d best = null;
        double bd = 48 * 48;
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            if (p.getEntityWorld() != w || !p.isAlive() || isCommanderName(p.getNameForScoreboard())) continue;
            if (p.age - p.getLastAttackedTime() > 80 || p.getAttacker() == null) continue;
            double d = p.squaredDistanceTo(owner);
            if (d >= bd) continue;
            bd = d;
            net.minecraft.entity.LivingEntity a = p.getAttacker();
            best = new Vec3d((p.getX() + a.getX()) / 2, (p.getY() + a.getY()) / 2, (p.getZ() + a.getZ()) / 2);
        }
        if (best == null && owner.age - owner.getLastAttackTime() < 80 && owner.getAttacking() != null && owner.getAttacking().isAlive()) {
            net.minecraft.entity.LivingEntity t = owner.getAttacking();
            best = new Vec3d(t.getX(), t.getY(), t.getZ());
        }
        return best;
    }

    /** The herald stays near his owner: strolls around him, looks at him when they talk, watches fights and flies with an elytra now and then. */
    private static void companion(MinecraftServer s, Bot b, ServerPlayerEntity bot) {
        ServerWorld w = (ServerWorld) bot.getEntityWorld();
        ServerPlayerEntity owner = s.getPlayerManager().getPlayer(b.owner);
        b.cFlyCd--; b.chatCd--; b.restockCd--;
        boolean ownerHere = owner != null && owner.isAlive() && owner.getEntityWorld() == w;
        if (b.cState != 0) { companionFly(s, b, bot, owner, ownerHere); return; }
        if (owner == null || !owner.isAlive()) { chase(s, b, false); idleLook(bot, b); return; }
        if (ownerHere && bot.squaredDistanceTo(owner) < 30 * 30) b.cTries = 0;
        if (ownerHere && bot.squaredDistanceTo(owner) > 48 * 48 && bot.squaredDistanceTo(owner) < 500 * 500 && b.cTries < 2
                && !bot.isTouchingWater() && !b.restock && w.isSkyVisible(bot.getBlockPos())) { // too far: he flies to you with the elytra, sword in hand
            b.cTries++; b.cGoto = true;
            startCompanionFlight(s, b);
            return;
        }
        if (!ownerHere || bot.squaredDistanceTo(owner) > 48 * 48) { // another dimension, or the flight failed twice: catch up
            ServerWorld ow = (ServerWorld) owner.getEntityWorld();
            Vec3d spot = groundSpot(ow, owner.getX() + 2, owner.getY(), owner.getZ() + 2);
            if (spot == null) spot = new Vec3d(owner.getX(), owner.getY(), owner.getZ());
            bot.teleport(ow, spot.x, spot.y, spot.z, Set.of(), bot.getYaw(), 0f, true);
            b.moving = false; b.wanderTo = null;
            return;
        }
        double d2 = bot.squaredDistanceTo(owner);
        Vec3d eyeOwner = new Vec3d(owner.getX(), owner.getEyeY(), owner.getZ());
        Vec3d focus = battleFocus(s, owner, w);

        if (b.hornPending && b.hornAt != null && b.hornDir != null) { // the horn was used again: blow it where he stands
            b.hornPending = false;
            Vec3d at = b.hornAt, f = b.hornDir;
            String ownerName = b.owner;
            act(s, b, "stop");
            act(s, b, "hotbar " + HORN);
            b.moving = false;
            bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, new Vec3d(bot.getX(), bot.getEyeY(), bot.getZ()).add(f.multiply(8)));
            act(s, b, "use once");
            later(40, () -> nullsArrive(w, at, f, ownerName));
            later(41, () -> { Bot again = BOTS.get(b.name); if (again != null) act(s, again, "hotbar " + WEAPON); }); // horn back down, sword back up
            return;
        }
        if (b.restock) { // asked for supplies: runs over, then hands them out
            if (d2 > 3.5 * 3.5) {
                if (b.walking) { b.walking = false; b.wanderTo = null; b.moving = false; act(s, b, "stop"); }
                smoothLook(bot, eyeOwner, 25f);
                chase(s, b, true);
                hop(s, b, bot, d2 > 36);
                return;
            }
            chase(s, b, false);
            smoothLook(bot, eyeOwner, 20f);
            if (++b.restockWait < 20) return;
            b.restockWait = 0; b.restock = false; b.restockCd = 600;
            bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
            String given;
            if (b.fetchItem != null) { // a "get me a ___" order instead of the usual restock
                run(s, "give " + owner.getNameForScoreboard() + " " + b.fetchItem + " 1");
                given = "one " + b.fetchItem.replace("minecraft:", "").replace('_', ' ');
                b.fetchItem = null;
            } else {
                given = restockOwner(s, owner);
            }
            chat(s, bot, "Here you go: " + given + ".");
            b.chatLook = 40;
            return;
        }
        if (b.chatLook > 0) { // talking: stands still and looks at his owner
            b.chatLook--;
            chase(s, b, false);
            smoothLook(bot, eyeOwner, 12f);
            return;
        }
        if (b.chatCd <= 0 && d2 < 40 * 40) {
            chat(s, bot, pickLine(focus != null ? CHAT_BATTLE : CHAT_IDLE));
            b.chatCd = 1200 + RANDOM.nextInt(2400);
            b.chatLook = 60;
            return;
        }
        boolean sky = bot.isOnGround() && w.isSkyVisible(bot.getBlockPos());
        boolean escort = NullTotem.has(owner); // carrying the totem: he stays glued to your side instead of roaming or flying off
        if (!escort) {
            if (focus != null && d2 < 14 * 14) { // a fight: he watches it, he does not join in
                chase(s, b, false);
                smoothLook(bot, focus.add(0, 1.2, 0), 10f);
                if (b.cFlyCd <= 0 && sky && RANDOM.nextInt(60) == 0) startCompanionFlight(s, b);
                return;
            }
            if (b.cFlyCd <= 0 && sky && d2 < 12 * 12) { startCompanionFlight(s, b); return; }
        }
        if (escort) { escortTick(s, b, bot, owner); return; }
        idle(s, b, bot, w, owner); // walks around the owner, runs over when he gets too far away
    }

    /** Totem Of Null in hand: the commander stops roaming and flying off, and stays right beside you. */
    private static void escortTick(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerPlayerEntity owner) {
        double d2 = bot.squaredDistanceTo(owner);
        if (d2 > 3 * 3) {
            smoothLook(bot, new Vec3d(owner.getX(), owner.getEyeY(), owner.getZ()), 20f);
            chase(s, b, true);
            hop(s, b, bot, d2 > 36);
            return;
        }
        chase(s, b, false);
        idleLook(bot, b);
    }

    private static void startCompanionFlight(MinecraftServer s, Bot b) {
        act(s, b, "stop");
        b.moving = false; b.wanderTo = null; b.walking = false; b.strafe = "";
        slot(s, b, "armor.chest", ELYTRA);
        hotbar(s, b, ROCKET, ROCKETS);
        b.cState = 1; b.cTick = 0; b.rocketCd = 0;
        b.cDir = RANDOM.nextBoolean() ? 1 : -1;
    }

    private static void endCompanionFlight(MinecraftServer s, Bot b) {
        b.cState = 0; b.cTick = 0; b.cGoto = false;
        heraldChest(s, b); // the elytra comes off, the chestplate goes back on
        act(s, b, "stop");
        act(s, b, "hotbar " + WEAPON);
        b.moving = false;
        b.wanderWait = 20;
        b.cFlyCd = 600 + RANDOM.nextInt(1200);
    }

    private static void heraldChest(MinecraftServer s, Bot b) {
        slot(s, b, "armor.chest", "minecraft:netherite_chestplate[enchantments=" + armorEnchants("chest") + "," + nullTrim("chest", true) + "]");
    }

    /** Terrain (a wall, a hill, a tree line) in the way of the glide? Looks ahead along the real flight path with a few rays. */
    private static boolean blockedAhead(ServerWorld w, ServerPlayerEntity bot) {
        Vec3d eye = bot.getEyePos(), vel = bot.getVelocity();
        Vec3d fwd = vel.lengthSquared() > 0.04 ? vel.normalize() : bot.getRotationVec(1f);
        double look = Math.min(64, 14 + vel.length() * 28);
        Vec3d side = new Vec3d(-fwd.z, 0, fwd.x);
        side = side.lengthSquared() < 1.0E-4 ? new Vec3d(1, 0, 0) : side.normalize();
        Vec3d[] offs = { Vec3d.ZERO, side, side.negate(), new Vec3d(0, -1.2, 0) }; // the body is wider and lower than the eyes
        for (Vec3d o : offs) {
            Vec3d a = eye.add(o);
            if (w.raycast(new net.minecraft.world.RaycastContext(a, a.add(fwd.multiply(look)), net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
                    net.minecraft.world.RaycastContext.FluidHandling.NONE, bot)).getType() == net.minecraft.util.hit.HitResult.Type.BLOCK) return true;
        }
        return false;
    }

    /** Where to look to get over what blockedAhead found: forward and steeply up. */
    private static Vec3d climbPoint(ServerPlayerEntity bot) {
        Vec3d v = bot.getVelocity(), h = new Vec3d(v.x, 0, v.z);
        if (h.lengthSquared() < 1.0E-3) { Vec3d r = bot.getRotationVec(1f); h = new Vec3d(r.x, 0, r.z); }
        h = h.lengthSquared() < 1.0E-3 ? new Vec3d(1, 0, 0) : h.normalize();
        return bot.getEyePos().add(h.multiply(16)).add(0, 40, 0);
    }

    /** Real elytra flight with firework rockets: circles over the owner (or over the fight), then glides down and lands next to him. */
    private static void companionFly(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerPlayerEntity owner, boolean ownerHere) {
        b.cTick++;
        boolean down = bot.isOnGround();
        if (b.cState == 1) { // take off
            if (b.cTick == 3) act(s, b, "jump once");
            if (b.cTick > 6 && !down && !bot.isGliding()) act(s, b, "glide");
            if (bot.isGliding()) { b.cState = 2; b.cTick = 0; b.rocketCd = 0; }
            else if (b.cTick > 40) endCompanionFlight(s, b);
            return;
        }
        if (bot.isTouchingWater() || down && b.cTick > 5) { endCompanionFlight(s, b); return; }
        if (b.restock && b.cState == 2) { b.cState = 3; b.cTick = 0; } // asked for supplies: come down
        ServerWorld w = (ServerWorld) bot.getEntityWorld();
        Vec3d focus = ownerHere ? battleFocus(s, owner, w) : null;
        Vec3d c = focus != null ? focus : ownerHere ? new Vec3d(owner.getX(), owner.getY(), owner.getZ()) : new Vec3d(bot.getX(), bot.getY() - 20, bot.getZ());
        Vec3d eye = bot.getEyePos();
        if (b.cState == 2 && b.cGoto && ownerHere) { // fly to the owner: climb, cruise high, then glide down and land beside him
            double hd = Math.hypot(owner.getX() - eye.x, owner.getZ() - eye.z);
            if (hd < 22 || b.cTick > 900) { b.cGoto = false; b.cState = 3; b.cTick = 0; return; }
            double cruise = owner.getY() + (hd > 60 ? 30 : 14);
            boolean blocked = blockedAhead(w, bot); // a hill or a wall ahead: pull up and over it instead of flying into it
            smoothLook(bot, blocked ? climbPoint(bot) : new Vec3d(owner.getX(), cruise, owner.getZ()), blocked ? 14f : 10f);
            if (--b.rocketCd <= 0 && (blocked || bot.getVelocity().lengthSquared() < 0.8 || eye.y < cruise - 8)) { fireRocket(s, b); b.rocketCd = blocked ? 10 : 20; }
            return;
        }
        if (b.cState == 2) { // circle
            double radius = focus != null ? 24 : 15, height = c.y + (focus != null ? 20 : 17);
            double a = Math.atan2(eye.z - c.z, eye.x - c.x) + 0.6 * b.cDir;
            boolean blocked = blockedAhead(w, bot);
            smoothLook(bot, blocked ? climbPoint(bot) : new Vec3d(c.x + Math.cos(a) * radius, height, c.z + Math.sin(a) * radius), blocked ? 14f : 8f);
            if (--b.rocketCd <= 0 && (blocked || bot.getVelocity().lengthSquared() < 0.8 || eye.y < height - 6)) { fireRocket(s, b); b.rocketCd = blocked ? 10 : 24; }
            if (b.chatCd <= 0 && ownerHere && bot.squaredDistanceTo(owner) < 40 * 40) {
                chat(s, bot, pickLine(CHAT_SKY));
                b.chatCd = 1200 + RANDOM.nextInt(2400);
            }
            if (b.cTick > 400 || !ownerHere) { b.cState = 3; b.cTick = 0; }
            return;
        }
        // 3: glide down toward the owner and land (a gentle angle, so the landing does not hurt)
        double hd = Math.hypot(c.x - eye.x, c.z - eye.z);
        double slope = b.cTick > 500 ? 0.9 : 0.45;
        boolean blocked = hd > 6 && blockedAhead(w, bot); // not for the last few blocks: the landing spot may be right beside a wall
        smoothLook(bot, blocked ? climbPoint(bot) : new Vec3d(c.x, eye.y - Math.max(2, hd * slope), c.z), blocked ? 14f : 9f);
        if ((hd > 25 || blocked) && --b.rocketCd <= 0 && (blocked || bot.getVelocity().lengthSquared() < 0.8)) { fireRocket(s, b); b.rocketCd = blocked ? 10 : 24; }
    }

    /** The player the owner was last hit by, or last hit, within the last 10 seconds (like a tamed wolf). */
    private static ServerPlayerEntity dogTarget(ServerPlayerEntity owner, ServerPlayerEntity bot) {
        net.minecraft.entity.LivingEntity[] c = {
            owner.age - owner.getLastAttackedTime() < 200 ? owner.getAttacker() : null,
            owner.age - owner.getLastAttackTime() < 200 ? owner.getAttacking() : null };
        for (net.minecraft.entity.LivingEntity e : c) {
            if (!(e instanceof ServerPlayerEntity p) || p == bot || p == owner || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (p.getEntityWorld() != bot.getEntityWorld() || p.squaredDistanceTo(owner) > 24 * 24) continue;
            Bot other = BOTS.get(p.getNameForScoreboard());
            if (other != null && other.type == Type.NULL) continue;
            return p;
        }
        return null;
    }

    /** True while the player is off the ground (jumping, falling, gliding), not in water and not on a ladder. */
    private static boolean airborne(ServerPlayerEntity p) {
        return !p.isOnGround() && !p.isTouchingWater() && !p.isClimbing();
    }

    private static boolean flier(Bot b) { return b.type == Type.MACE || b.type == Type.WRAITH || b.type == Type.MAFIA && b.rank >= 3; }

    private static void startFlight(MinecraftServer s, Bot b) {
        act(s, b, "stop");
        b.moving = false;
        b.strafe = "";
        slot(s, b, "armor.chest", ELYTRA);
        b.flyTicks = 1; b.fState = 1; b.fTick = 0; b.rocketCd = 0; b.passes = 0; b.minDist = 999;
        b.spearRun = b.type == Type.WRAITH && RANDOM.nextBoolean();
        b.flyCd = 240 + RANDOM.nextInt(120);
    }

    private static void endFlight(MinecraftServer s, Bot b) {
        b.flyTicks = 0; b.fState = 0;
        chestplate(s, b); // the elytra comes off, the chestplate goes back on
        act(s, b, "stop");
        act(s, b, "hotbar " + WEAPON);
        b.moving = false;
        b.swapBack = 3;
        b.attackCd = 13;
    }

    private static void fireRocket(MinecraftServer s, Bot b) {
        act(s, b, "hotbar " + ROCKET);
        act(s, b, "fire");
        if (b.herald) later(3, () -> { Bot again = BOTS.get(b.name); if (again != null) act(s, again, "hotbar " + WEAPON); }); // the commander keeps his sword in hand
    }

    /**
     * Real elytra flight, no scripted velocity: jump, glide, climb with firework rockets by steering the head, then either
     * a spear run (hold the spear while gliding through the target) or a mace dive (steer down, take the elytra off a few blocks
     * out so the fall counts, hit with the mace).
     */
    private static void fly(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerPlayerEntity target, double dist) {
        b.fTick++;
        Vec3d eye = new Vec3d(bot.getX(), bot.getEyeY(), bot.getZ());
        Vec3d tc = new Vec3d(target.getX(), target.getBodyY(0.5), target.getZ());
        boolean down = bot.isOnGround();
        if (b.fTick > 260 || bot.isTouchingWater()) { endFlight(s, b); return; }
        switch (b.fState) {
            case 1 -> { // take off
                if (b.fTick == 3) act(s, b, "jump once");
                if (b.fTick > 6 && !down && !bot.isGliding()) act(s, b, "glide");
                if (bot.isGliding()) { b.fState = 2; b.fTick = 0; }
                else if (b.fTick > 40) endFlight(s, b);
            }
            case 2 -> { // climb with rockets
                double goal = tc.y + (b.spearRun ? 7 : 22);
                if (eye.y >= goal || b.fTick > 90) { b.fState = 3; b.fTick = 0; b.minDist = 999; b.rocketCd = 0; return; }
                if (down) { endFlight(s, b); return; }
                Vec3d flat = new Vec3d(tc.x - eye.x, 0, tc.z - eye.z);
                Vec3d dir = flat.lengthSquared() < 1 ? new Vec3d(0, 0, 1) : flat.normalize();
                smoothLook(bot, eye.add(dir.x * 20, 18, dir.z * 20), 12f);
                if (--b.rocketCd <= 0) { fireRocket(s, b); b.rocketCd = 20 + RANDOM.nextInt(8); }
            }
            case 3 -> { // attack run
                if (down) { endFlight(s, b); return; }
                smoothLook(bot, tc, 14f);
                b.minDist = Math.min(b.minDist, dist);
                if (b.spearRun) {
                    if (dist > 14) {
                        if (--b.rocketCd <= 0 && bot.getVelocity().lengthSquared() < 1.6) { fireRocket(s, b); b.rocketCd = 18; }
                    } else if (bot instanceof BotPlayer bp && bp.webBetween(eye, tc)) {
                        if (bot.isUsingItem()) act(s, b, "stop"); // no spear charge through a cobweb
                    } else if (!bot.isUsingItem()) { // close: spear out, hold the charge while flying through
                        act(s, b, "hotbar " + WEAPON);
                        act(s, b, "use continuous");
                    }
                    if (b.minDist < 7 && dist > b.minDist + 4) { // flew past: another pass or land
                        act(s, b, "stop");
                        b.passes++;
                        b.minDist = 999;
                        if (b.passes >= 2) { b.fState = 5; b.fTick = 0; }
                        else { b.fState = 2; b.fTick = 0; }
                    }
                } else {
                    if (dist > 22 && --b.rocketCd <= 0 && bot.getVelocity().lengthSquared() < 1.2) { fireRocket(s, b); b.rocketCd = 18; }
                    if (dist <= 10) { // elytra off, mace out: the rest of the fall is the smash
                        chestplate(s, b);
                        act(s, b, "hotbar " + (canMace(b) ? MACE : WEAPON));
                        act(s, b, "move forward");
                        b.fState = 4; b.fTick = 0;
                    }
                }
            }
            case 4 -> { // falling at the target
                smoothLook(bot, tc, 20f);
                if (dist <= 3.4 && (bot.fallDistance > 1.7 || !canMace(b))) {
                    swapHit(s, b, canMace(b) ? MACE : WEAPON);
                    endFlight(s, b);
                } else if (down) endFlight(s, b);
            }
            default -> { // 5: gliding down toward the target, land
                smoothLook(bot, tc, 12f);
                if (down || b.fTick > 120) endFlight(s, b);
            }
        }
    }

    private static int cooldown(Type t) {
        return switch (t) { case SPEAR -> 22; case NORMAL, NAKED, REDSTONER -> 15; default -> 13; };
    }

    private static void swapHit(MinecraftServer s, Bot b, int slot) {
        act(s, b, "hotbar " + slot);
        step(b, 1 + RANDOM.nextInt(2), () -> act(s, b, "attack once")); // the swap is seen first, the hit follows a tick or two later
        b.swapBack = 6;
        b.attackCd = 13;
    }

    private static void strafe(MinecraftServer s, Bot b, boolean close, boolean skilled) {
        if (!close) {
            if (!b.strafe.isEmpty()) { act(s, b, "move straight"); b.strafe = ""; }
            return;
        }
        if (--b.strafeTime > 0) return;
        String prev = b.strafe;
        if (RANDOM.nextInt(10) < 2) { // a short pause, a real player does not strafe non-stop
            b.strafe = "";
            b.strafeTime = 4 + RANDOM.nextInt(8);
            act(s, b, "move straight");
            return;
        }
        // mostly switch side (circle strafing), sometimes keep going the same way
        b.strafe = prev.isEmpty() ? (RANDOM.nextBoolean() ? "left" : "right")
            : RANDOM.nextInt(10) < 7 ? (prev.equals("left") ? "right" : "left") : prev;
        b.strafeTime = (skilled ? 8 : 14) + RANDOM.nextInt(skilled ? 14 : 20);
        act(s, b, "move " + b.strafe);
    }

    /** Healing and utility. Returns true if the bot spent this tick on an item. */
    private static boolean useSupplies(MinecraftServer s, Bot b, ServerPlayerEntity bot, ServerWorld w,
                                       ServerPlayerEntity target, double dist, float health) {
        if (health <= 8 * b.nerve && b.windCd <= 0 && bot.isOnGround() && dist < 6) {
            windLaunch(s, b, bot);
            b.windCd = 160;
            return true;
        }
        if (health <= 14 * b.nerve && b.appleCd <= 0 && hasApple(bot) && RANDOM.nextDouble() > 0.12 * sloppy) { // takes a moment to decide to eat // golden apple: back off, eat, go back to the weapon
            eatApple(s, b, bot, target, dist);
            return true;
        }
        if (!pureNull(b) && dist > 14 && health > 8 && b.pearlCd <= 0 && !airborne(target)) { // never pearl at someone who is in the air
            double pe = dist * 0.04; // a thrown pearl is never aimed perfectly
            Vec3d aim = new Vec3d(target.getX() + (RANDOM.nextDouble() - 0.5) * pe, target.getEyeY() + dist * 0.2 + (RANDOM.nextDouble() - 0.5) * pe, target.getZ() + (RANDOM.nextDouble() - 0.5) * pe);
            b.lookGoal = aim; b.lookSpeed = 36f;
            step(b, react(), () -> act(s, b, "hotbar " + PEARL));
            step(b, turnTicks(bot, aim, 36f) + 1, () -> act(s, b, "use once"));
            step(b, 3, () -> act(s, b, "hotbar " + WEAPON));
            b.pearlCd = 200;
            return true;
        }
        // cart PvP: rail at the target's feet, lit TNT minecart on it, back off
        if (b.carts > 0 && b.cartCd <= 0 && dist < 5 && health > 10 && target.isOnGround()) {
            BlockPos feet = target.getBlockPos();
            if (w.getBlockState(feet).isAir() && !w.getBlockState(feet.down()).isAir()) {
                final BlockPos fp = feet.toImmutable();
                Vec3d at = new Vec3d(target.getX(), target.getY(), target.getZ());
                act(s, b, "stop");
                b.moving = false;
                b.strafe = "";
                b.lookGoal = at; b.lookSpeed = 35f;
                hotbar(s, b, HEAL, "minecraft:tnt_minecart");
                step(b, react(), () -> act(s, b, "hotbar " + HEAL));
                step(b, turnTicks(bot, at, 35f) + 3, () -> {
                    if (!w.getBlockState(fp).isAir()) return;
                    w.setBlockState(fp, Blocks.RAIL.getDefaultState());
                    bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                });
                step(b, 3 + RANDOM.nextInt(2), () -> {
                    run(s, String.format(Locale.ROOT, "execute in %s run summon minecraft:tnt_minecart %.2f %.2f %.2f {fuse:20}",
                        w.getRegistryKey().getValue(), fp.getX() + 0.5, fp.getY() + 0.1, fp.getZ() + 0.5));
                    bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                    act(s, b, "move backward");
                });
                step(b, 2 + RANDOM.nextInt(2), () -> act(s, b, "jump once"));
                step(b, 16, () -> { act(s, b, "stop"); act(s, b, "hotbar " + WEAPON); });
                b.carts--;
                b.cartCd = 200;
                return true;
            }
        }
        if (!pureNull(b) && dist < (b.type == Type.NULL ? 4.5 : 3.5) && b.webCd <= 0 && RANDOM.nextInt(b.type == Type.NULL ? 5 : 20) == 0) {
            BlockPos feet = target.getBlockPos();
            // only on the ground: never a web floating in mid-air
            if (target.isOnGround() && w.getBlockState(feet).isAir() && !w.getBlockState(feet.down()).isAir()) {
                if (!bot.getInventory().getStack(WEB - 1).isOf(Items.COBWEB)) { b.webCd = 400; return false; } // no cobwebs left
                act(s, b, "stop");
                b.moving = false;
                b.strafe = "";
                final BlockPos fp = feet.toImmutable();
                Vec3d at = new Vec3d(target.getX(), target.getY(), target.getZ());
                b.lookGoal = at; b.lookSpeed = 35f;
                step(b, react(), () -> act(s, b, "hotbar " + WEB));
                step(b, turnTicks(bot, at, 35f) + 2, () -> {
                    if (!w.getBlockState(fp).isAir()) return;
                    net.minecraft.util.hit.BlockHitResult hit = new net.minecraft.util.hit.BlockHitResult(
                        Vec3d.ofCenter(fp.down()).add(0, 0.5, 0), Direction.UP, fp.down(), false);
                    bot.interactionManager.interactBlock(bot, w, bot.getInventory().getStack(WEB - 1), net.minecraft.util.Hand.MAIN_HAND, hit);
                    bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                });
                step(b, 4, () -> act(s, b, "hotbar " + WEAPON));
                b.webCd = b.type == Type.NULL ? 160 : 240;
                return true;
            }
        }
        if (canMace(b) && b.windCd <= 0 && bot.isOnGround() && dist < (b.type == Type.MACE ? 6 : 4)) {
            // launch up; the mace swap happens on the way down
            windLaunch(s, b, bot);
            b.windCd = b.type == Type.MACE ? 70 : 220;
            return true;
        }
        return false;
    }

    private static void use(MinecraftServer s, Bot b, int slot, String look, int busy) {
        if (slot == WIND) hotbar(s, b, WIND, "minecraft:wind_charge 16"); // never runs out
        act(s, b, "hotbar " + slot);
        act(s, b, look);
        act(s, b, "use once");
        b.busy = busy;
    }

    private static void look(ServerPlayerEntity bot, ServerPlayerEntity at) {
        bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, new Vec3d(at.getX(), at.getEyeY(), at.getZ()));
    }

    private static void chase(MinecraftServer s, Bot b, boolean go) {
        if (go == b.moving) return;
        if (go) { act(s, b, "sprint"); act(s, b, "move forward"); } else act(s, b, "stop");
        b.moving = go;
    }

    private static void tickWater(Bot b) {
        if (b.water != null && --b.waterTicks <= 0) removeWater(b);
    }

    /**
     * The only way a bot empties a bucket on itself or on an enemy: on top of solid ground, never in mid-air, never next to other
     * water (two sources side by side would stay for good), and only one at a time so it is always picked up again.
     */
    private static boolean pourWater(Bot b, ServerWorld w, BlockPos pos, int ticks) {
        if (b.water != null || !canPour(w, pos)) return false;
        w.setBlockState(pos, Blocks.WATER.getDefaultState());
        b.water = pos.toImmutable(); b.waterWorld = w; b.waterTicks = ticks;
        w.playSound(null, pos, net.minecraft.sound.SoundEvents.ITEM_BUCKET_EMPTY, net.minecraft.sound.SoundCategory.BLOCKS, 1f, 1f);
        return true;
    }

    private static boolean canPour(ServerWorld w, BlockPos pos) {
        if (!w.getBlockState(pos).getCollisionShape(w, pos).isEmpty()) return false;
        BlockPos below = pos.down();
        if (w.getBlockState(below).getCollisionShape(w, below).isEmpty()) return false; // nothing under it: that is water in the air
        for (BlockPos n : new BlockPos[]{pos, pos.north(), pos.south(), pos.east(), pos.west()})
            if (w.getFluidState(n).isIn(net.minecraft.registry.tag.FluidTags.WATER)) return false;
        return true;
    }

    private static void removeWater(Bot b) {
        if (b.water == null) return;
        if (b.waterWorld.getBlockState(b.water).isOf(Blocks.WATER)) b.waterWorld.setBlockState(b.water, Blocks.AIR.getDefaultState());
        b.water = null;
        b.waterWorld = null;
    }
}
