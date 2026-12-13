package dev.anysmp.feature;

import dev.anysmp.feature.Feature.Setting;

import java.util.*;

/**
 * Single source of truth for features the GUI lists and the server implements.
 * Only features seen in the reference videos are listed. Entries whose behavior is not
 * yet implemented server-side are tracked in docs/FEATURES.md.
 */
public final class FeatureRegistry {
    public static final List<Feature> ALL = List.of(
        // Combat
        new Feature("combat_log", Category.COMBAT, "Combat Log", "Hitting a player tags you for a while; logging out while tagged kills you.",
            List.of(new Setting("tag_seconds", "Tag time", 5, 60, 5, 15, " seconds"))),
        new Feature("attribute_swaps", Category.COMBAT, "Attribute Swaps", "Controls attribute swapping in combat."),
        // Items
        new Feature("item_limits", Category.ITEMS, "Item limits", "How many of an item one player may carry; extra copies drop at their feet.",
            List.of(new Setting("ender_pearls", "Ender pearls", 0, 64, 1, 16, ""), new Setting("totems", "Totems of Undying", 0, 36, 1, 6, ""),
                new Setting("enchanted_golden_apples", "Enchanted golden apples", 0, 64, 1, 8, ""))),
        new Feature("damage_limits", Category.ITEMS, "Damage Limits", "Cap how much damage a player can take per source.",
            List.of(new Setting("max_damage", "Max damage per hit", 1, 40, 1, 10, " hp"))),
        new Feature("damage_multipliers", Category.ITEMS, "Damage Multipliers", "Make each kind of hit stronger or weaker.",
            List.of(new Setting("percent", "Damage taken", 10, 300, 10, 100, " %"))),
        new Feature("tnt_minecart_ban", Category.ITEMS, "TNT Minecart Ban", "TNT minecarts don't explode, so they can't be used to blow players up."),
        new Feature("no_explosion_block_damage", Category.ITEMS, "No Explosion Block Damage", "Explosions still hurt, but they don't break blocks."),
        // Players
        new Feature("afk_protection", Category.PLAYERS, "AFK Protection", "Protects players who are away from the keyboard.",
            List.of(new Setting("afk_seconds", "AFK after", 10, 600, 10, 120, " seconds"))),
        new Feature("back", Category.PLAYERS, "Back", "Return to your last location."),
        new Feature("chat_mentions", Category.PLAYERS, "Chat Mentions", "Highlight and notify players mentioned in chat."),
        new Feature("discord", Category.PLAYERS, "Discord", "Discord link and relay."),
        // Staff
        new Feature("announce", Category.STAFF, "Announce", "/announce <message>: a title on everyone's screen with a sound."),
        new Feature("anti_admin_abuse", Category.STAFF, "Anti Admin Abuse", "Only operators can use admin commands or creative; others stay in survival."),
        new Feature("anti_ping_spoofing", Category.STAFF, "Anti Ping Spoofing", "Kicks players whose ping goes over a limit (faked lag).",
            List.of(new Setting("max_ping", "Max ping", 100, 5000, 100, 1500, " ms"))),
        new Feature("anti_spam", Category.STAFF, "Anti Spam", "Chat spam rules: time between messages, messages per window.",
            List.of(new Setting("seconds_between", "Seconds between messages", 0, 10, 1, 1, " seconds"), new Setting("messages_per_10s", "Messages per 10 seconds", 1, 20, 1, 6, ""))),
        new Feature("anti_swear", Category.STAFF, "Anti Swear", "Chat messages with a blocked word are stopped."),
        new Feature("anti_vpn", Category.STAFF, "Anti VPN", "Refuses players joining through a VPN or proxy."),
        new Feature("anti_water_bucket_glitch", Category.STAFF, "Anti Water-Bucket Glitch", "Fixes the placed bucket ending up empty."),
        // Plugins (game modes, kept separate)
        new Feature("unstable_smp", Category.PLUGINS, "Unstable SMP",
            "Orbital strike cannons on fishing rods (nuke, stab, wither cannon, ender pearl), Far Lands and the Underworld."),
        new Feature("strength_smp", Category.PLUGINS, "Strength SMP",
            "Strength scaling with Bow, Phantom Daggers, Ward Sword, Wild Sword, Heart and Voodoo.",
            List.of(
                new Setting("ward_cooldown", "Ward Sword cooldown", 0, 600, 5, 120, " seconds"),
                new Setting("ward_damage", "Ward beam damage", 0, 40, 1, 4, " hp"),
                new Setting("ward_air_time", "Ward air time", 0, 60, 1, 10, " seconds"),
                new Setting("ward_blocks_up", "Ward blocks up", 0, 20, 0.5, 5.5, " blocks"),
                new Setting("ward_beam_length", "Ward beam length", 5, 200, 5, 50, " blocks"),
                new Setting("ward_fire", "Ward beam sets fire (0 off, 1 on)", 0, 1, 1, 0, "")))
    );

    private static final Map<String, Feature> BY_ID = new HashMap<>();
    static { for (Feature f : ALL) BY_ID.put(f.id(), f); }

    private FeatureRegistry() {}

    public static Feature get(String id) { return BY_ID.get(id); }

    public static List<Feature> in(Category c) {
        List<Feature> out = new ArrayList<>();
        for (Feature f : ALL) if (f.category() == c) out.add(f);
        return out;
    }
}
