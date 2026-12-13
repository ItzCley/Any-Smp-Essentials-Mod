package dev.anysmp.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anysmp.Protocol;
import dev.anysmp.client.ClientPrefs;
import dev.anysmp.client.AnySmpClient;
import dev.anysmp.feature.*;
import dev.anysmp.feature.Feature.Setting;
import dev.anysmp.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;

import java.util.*;

/**
 * Any SMP Essentials control center. Acrylic glass look: translucent tinted panels over the game's own blur, lit edges, soft glow.
 */
public class AnySmpScreen extends Screen {
    // Acrylic: dark tinted glass with white overlays at low alpha, over the blurred world behind it.
    private static final int PANEL = 0xC4101320, SIDEBAR = 0x18FFFFFF, DIVIDER = 0x26FFFFFF, ROW = 0x12FFFFFF, ROW_HOVER = 0x26FFFFFF,
            TILE = 0x20FFFFFF, SEARCH = 0x26000000, SEARCH_BORDER = 0x38FFFFFF, PILL = 0x707C5CFF, BAR = 0xFFB4A0FF, ACCENT = 0xFF7C5CFF,
            ACCENT_LIGHT = 0xFFA58BFF, TEXT = 0xFFF5F7FB, MUTED = 0xFFA6ADBF, BADGE = 0x2AFFFFFF, BADGE_TEXT = 0xFFCBD0DE, OFF = 0x48FFFFFF,
            TOOLTIP_BG = 0xEE170D2B, TOOLTIP_EDGE = 0xAA9B7DFF;
    private static float FADE = 1f; // open animation: everything fades in
    private static final int W = 460, H = 240, SIDE = 102, LIST_TOP = 58, FOOT = 22, ROW_H = 22;

    private enum Filter { ALL("All"), ON("On"), OFF("Off"), STARRED("Starred"); final String label; Filter(String l) { label = l; } }

    private static final Map<Category, Item> CAT_ICON = new EnumMap<>(Category.class);
    private static final Map<String, Item> FEATURE_ICON = new HashMap<>();
    static {
        CAT_ICON.put(Category.HOME, Items.OAK_DOOR); CAT_ICON.put(Category.COMBAT, Items.GOLDEN_HELMET);
        CAT_ICON.put(Category.ITEMS, Items.CHEST_MINECART); CAT_ICON.put(Category.WORLD, Items.GRASS_BLOCK);
        CAT_ICON.put(Category.PLAYERS, Items.LEVER); CAT_ICON.put(Category.STAFF, Items.PLAYER_HEAD);
        CAT_ICON.put(Category.PLUGINS, Items.BLAZE_ROD);
        FEATURE_ICON.put("combat_log", Items.DIAMOND_SWORD); FEATURE_ICON.put("attribute_swaps", Items.NETHERITE_SWORD);
        FEATURE_ICON.put("item_limits", Items.HOPPER); FEATURE_ICON.put("damage_limits", Items.SHIELD);
        FEATURE_ICON.put("damage_multipliers", Items.GOLDEN_APPLE); FEATURE_ICON.put("tnt_minecart_ban", Items.TNT_MINECART);
        FEATURE_ICON.put("no_explosion_block_damage", Items.TNT); FEATURE_ICON.put("announce", Items.BELL);
        FEATURE_ICON.put("anti_admin_abuse", Items.COMMAND_BLOCK); FEATURE_ICON.put("anti_ping_spoofing", Items.REPEATER);
        FEATURE_ICON.put("anti_spam", Items.WRITABLE_BOOK); FEATURE_ICON.put("anti_swear", Items.BARRIER);
        FEATURE_ICON.put("anti_vpn", Items.ENDER_EYE); FEATURE_ICON.put("anti_water_bucket_glitch", Items.WATER_BUCKET);
        FEATURE_ICON.put("afk_protection", Items.CLOCK); FEATURE_ICON.put("back", Items.COMPASS);
        FEATURE_ICON.put("chat_mentions", Items.NAME_TAG); FEATURE_ICON.put("discord", Items.PAPER);
        FEATURE_ICON.put("unstable_smp", Items.FISHING_ROD); FEATURE_ICON.put("strength_smp", Items.NETHERITE_SWORD);
    }

    private final long openedAt = System.currentTimeMillis();
    private final Map<String, Float> knob = new HashMap<>();
    private final Map<String, Double> pending = new HashMap<>();

    private int x0, y0;
    private TextFieldWidget search;
    private Category category = Category.HOME;
    private Filter filter = Filter.ALL;
    private String query = "";
    private int page = 0;
    private Feature settingsOf = null;
    private String dragging = null;

    public AnySmpScreen() { super(Text.literal("Any SMP Essentials")); }

    @Override
    protected void init() {
        x0 = (width - W) / 2; y0 = (height - H) / 2;
        search = new TextFieldWidget(textRenderer, x0 + SIDE + 28, y0 + 40, W - SIDE - 70, 12, Text.literal("Search features"));
        search.setDrawsBackground(false);
        search.setPlaceholder(UiFont.t("Search features"));
        search.setText(query);
        search.setChangedListener(s -> { query = s; page = 0; });
        addDrawableChild(search);
    }
    @Override public boolean shouldPause() { return false; }
    @Override public void renderBackground(DrawContext ctx, int mx, int my, float delta) { }

    // ---------- state ----------
    private JsonObject cfg() {
        try { return JsonParser.parseString(AnySmpClient.configJson).getAsJsonObject(); } catch (RuntimeException e) { return new JsonObject(); }
    }
    private boolean enabled(Feature f) {
        JsonObject o = cfg();
        JsonElement e = o.has("features") ? o.getAsJsonObject("features").get(f.id()) : null;
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }
    private double settingValue(Feature f, Setting s) {
        Double p = pending.get(f.id() + "." + s.key());
        if (p != null) return p;
        JsonObject o = cfg();
        if (o.has("settings") && o.getAsJsonObject("settings").has(f.id())) {
            JsonObject fs = o.getAsJsonObject("settings").getAsJsonObject(f.id());
            if (fs.has(s.key())) return fs.get(s.key()).getAsDouble();
        }
        return s.def();
    }
    private void send(String path, String json) {
        if (ClientPlayNetworking.canSend(Payloads.ConfigUpdateC2S.ID)) ClientPlayNetworking.send(new Payloads.ConfigUpdateC2S(path, json));
    }
    private List<Feature> visible() {
        List<Feature> src = !query.isBlank() ? FeatureRegistry.ALL
                : category == Category.HOME ? FeatureRegistry.ALL.stream().filter(f -> ClientPrefs.isFavorite(f.id())).toList()
                : FeatureRegistry.in(category);
        String q = query.toLowerCase(Locale.ROOT);
        List<Feature> out = new ArrayList<>();
        for (Feature f : src) {
            if (!q.isBlank() && !f.name().toLowerCase(Locale.ROOT).contains(q) && !f.description().toLowerCase(Locale.ROOT).contains(q)) continue;
            switch (filter) {
                case ON -> { if (!enabled(f)) continue; }
                case OFF -> { if (enabled(f)) continue; }
                case STARRED -> { if (!ClientPrefs.isFavorite(f.id())) continue; }
                default -> {}
            }
            out.add(f);
        }
        return out;
    }
    private int listTop() { return y0 + LIST_TOP; }
    private int perPage() { return (H - LIST_TOP - FOOT - 4) / ROW_H; }
    private int pages(int n) { return Math.max(1, (n + perPage() - 1) / perPage()); }

    // ---------- drawing helpers ----------
    private static int a(int color) {
        int al = (int) (((color >>> 24) & 255) * FADE);
        return (al << 24) | (color & 0xFFFFFF);
    }
    /** 1 px rounded outline (glass edge). */
    private static void outline(DrawContext c, int x, int y, int w, int h, int r, int color) {
        color = a(color);
        c.fill(x + r, y, x + w - r, y + 1, color);
        c.fill(x + r, y + h - 1, x + w - r, y + h, color);
        c.fill(x, y + r, x + 1, y + h - r, color);
        c.fill(x + w - 1, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - dy * dy));
            c.fill(x + inset, y + i, x + inset + 1, y + i + 1, color);
            c.fill(x + w - 1 - inset, y + i, x + w - inset, y + i + 1, color);
            c.fill(x + inset, y + h - 1 - i, x + inset + 1, y + h - i, color);
            c.fill(x + w - 1 - inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }
    private static void rr(DrawContext c, int x, int y, int w, int h, int r, int color) {
        color = a(color);
        c.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - dy * dy));
            c.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            c.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }
    private void text(DrawContext c, String s, int x, int y, int color, boolean bold) {
        c.drawText(textRenderer, bold ? UiFont.b(s) : UiFont.t(s), x, y, a(color), false);
    }
    private int tw(String s, boolean bold) { return textRenderer.getWidth(bold ? UiFont.b(s) : UiFont.t(s)); }
    private String fit(String s, int max, boolean bold) {
        if (tw(s, bold) <= max) return s;
        while (s.length() > 1 && tw(s + "…", bold) > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }
    private static int lerp(int c0, int c1, float t) {
        int r = 0;
        for (int sh = 0; sh <= 24; sh += 8) r |= ((int) (((c0 >>> sh) & 255) + (((c1 >>> sh) & 255) - ((c0 >>> sh) & 255)) * t) & 255) << sh;
        return r;
    }
    private Item iconFor(Feature f) { return FEATURE_ICON.getOrDefault(f.id(), CAT_ICON.get(f.category())); }
    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    private void iconRow(DrawContext c, int x, int y, int w, Item icon, String name, String desc, boolean hover) {
        rr(c, x, y, w, ROW_H - 2, 3, hover ? ROW_HOVER : ROW);
        c.fill(x + 3, y, x + w - 3, y + 1, a(hover ? 0x30FFFFFF : 0x16FFFFFF)); // light catching the top edge
        if (hover) outline(c, x, y, w, ROW_H - 2, 3, 0x50FFFFFF);
        rr(c, x + 3, y + 2, 18, 18, 3, TILE);
        c.drawItem(new ItemStack(icon), x + 4, y + 3);
        text(c, name, x + 26, y + 3, TEXT, true);
        text(c, fit(desc, w - 120, false), x + 26, y + 12, MUTED, false);
    }

    // ---------- render ----------
    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        float t = Math.min(1f, (System.currentTimeMillis() - openedAt) / 220f);
        FADE = 1f - (1f - t) * (1f - t); // ease-out
        super.renderBackground(ctx, mx, my, delta); // the game's own blur behind the panel is what makes the glass look like acrylic

        for (int i = 3; i >= 1; i--) outline(ctx, x0 - i, y0 - i, W + 2 * i, H + 2 * i, 6 + i, ((0x22 / i) << 24) | 0x7C5CFF); // soft violet glow
        rr(ctx, x0, y0, W, H, 6, PANEL);
        ctx.fillGradient(x0 + 2, y0 + 1, x0 + W - 2, y0 + 64, a(0x26FFFFFF), a(0x00FFFFFF)); // sheen across the top
        ctx.fillGradient(x0 + 2, y0 + H - 40, x0 + W - 2, y0 + H - 1, a(0x00000000), a(0x30000000)); // a little depth at the bottom
        outline(ctx, x0, y0, W, H, 6, 0x48FFFFFF);
        ctx.fill(x0 + 7, y0, x0 + W - 7, y0 + 1, a(0x80FFFFFF));

        // floating glass sidebar
        rr(ctx, x0 + 4, y0 + 4, SIDE - 6, H - 8, 5, SIDEBAR);
        outline(ctx, x0 + 4, y0 + 4, SIDE - 6, H - 8, 5, 0x24FFFFFF);

        // logo + title
        rr(ctx, x0 + 11, y0 + 11, 15, 15, 4, ACCENT);
        ctx.fillGradient(x0 + 12, y0 + 12, x0 + 25, y0 + 19, a(0x55FFFFFF), a(0x00FFFFFF));
        outline(ctx, x0 + 11, y0 + 11, 15, 15, 4, 0x66FFFFFF);
        text(ctx, "A", x0 + 16, y0 + 15, TEXT, true);
        text(ctx, "AnySMP", x0 + 31, y0 + 14, TEXT, true);

        int sy = y0 + 38;
        for (Category cat : Category.values()) {
            boolean sel = cat == category && settingsOf == null;
            if (sel) { rr(ctx, x0 + 7, sy, SIDE - 14, 18, 4, PILL); outline(ctx, x0 + 7, sy, SIDE - 14, 18, 4, 0x55B4A0FF); ctx.fill(x0 + 8, sy + 4, x0 + 10, sy + 14, a(BAR)); }
            ctx.drawItem(new ItemStack(CAT_ICON.get(cat)), x0 + 12, sy + 1);
            text(ctx, cat.label, x0 + 32, sy + 5, sel ? TEXT : 0xFFB9BECC, sel);
            int n = cat == Category.HOME ? 0 : FeatureRegistry.in(cat).size();
            if (n > 0) {
                String ns = String.valueOf(n); int bw = tw(ns, false) + 8;
                rr(ctx, x0 + SIDE - 12 - bw, sy + 4, bw, 11, 5, BADGE);
                text(ctx, ns, x0 + SIDE - 12 - bw + 4, sy + 6, BADGE_TEXT, false);
            }
            sy += 20;
        }
        for (String locked : new String[]{"Bosses", "Structures"}) { text(ctx, locked, x0 + 32, sy + 5, 0xFF6A7084, false); sy += 20; }

        // header
        List<Feature> list = visible();
        String title = settingsOf != null ? settingsOf.name() : !query.isBlank() ? "Search: " + query : category.label;
        text(ctx, title, x0 + SIDE + 12, y0 + 8, TEXT, true);
        if (settingsOf == null) {
            int total = FeatureRegistry.ALL.size(), on = (int) FeatureRegistry.ALL.stream().filter(this::enabled).count();
            String sub = !query.isBlank() ? list.size() + " features match"
                    : category == Category.HOME ? "Any SMP Essentials " + "0.1.0" + " · " + on + " of " + total + " features on"
                    : list.size() + " features, " + list.stream().filter(this::enabled).count() + " switched on";
            text(ctx, sub, x0 + SIDE + 12, y0 + 22, MUTED, false);
        }
        text(ctx, "↻", x0 + W - 34, y0 + 9, MUTED, false);
        text(ctx, "✕", x0 + W - 18, y0 + 9, MUTED, false);
        rr(ctx, x0 + SIDE + 10, y0 + 36, W - SIDE - 22, 18, 5, SEARCH);
        outline(ctx, x0 + SIDE + 10, y0 + 36, W - SIDE - 22, 18, 5, 0x38FFFFFF);
        text(ctx, "⌕", x0 + SIDE + 18, y0 + 40, MUTED, false);

        Feature hover = null; int hoverY = 0;
        int rx = x0 + SIDE + 10, rw = W - SIDE - 22;
        if (!AnySmpClient.authorized) {
            text(ctx, "Not authorized. Owners only.", rx, listTop() + 6, 0xFFE05555, false);
        } else if (settingsOf != null) {
            renderSettings(ctx);
        } else {
            if (category == Category.HOME && query.isBlank()) {
                int y = listTop();
                iconRow(ctx, rx, y, rw, Items.DIAMOND, "Any SMP Essentials 0.1.0", "Everything your SMP needs, in one place.", false);
                iconRow(ctx, rx, y + ROW_H, rw, Items.NETHER_STAR, "Add favorites", "Star a feature from the list, or open one and star the settings you want.", false);
                if (list.isEmpty()) iconRow(ctx, rx, y + ROW_H * 2, rw, Items.IRON_INGOT, "No favorites yet", "Star the features and settings you use most: click the star beside a feature.", false);
            }
            int rowsTop = category == Category.HOME && query.isBlank() ? listTop() + ROW_H * (list.isEmpty() ? 3 : 2) : listTop();
            int first = page * perPage();
            int avail = (y0 + H - FOOT - 4 - rowsTop) / ROW_H;
            for (int i = 0; i < avail && first + i < list.size(); i++) {
                Feature f = list.get(first + i);
                int ry = rowsTop + i * ROW_H;
                boolean over = mx >= rx && mx < rx + rw && my >= ry && my < ry + ROW_H;
                if (over) { hover = f; hoverY = ry; }
                iconRow(ctx, rx, ry, rw - 70, iconFor(f), f.name(), f.description(), over);
                text(ctx, ClientPrefs.isFavorite(f.id()) ? "★" : "☆", rx + rw - 62, ry + 6, ClientPrefs.isFavorite(f.id()) ? 0xFFFFC53D : MUTED, false);
                if (!f.settings().isEmpty()) text(ctx, "⚙", rx + rw - 46, ry + 6, MUTED, false);
                float target = enabled(f) ? 1f : 0f;
                float k = knob.merge(f.id(), target, (cur, tgt) -> cur + (tgt - cur) * 0.35f);
                rr(ctx, rx + rw - 30, ry + 5, 24, 11, 5, lerp(OFF, ACCENT_LIGHT, k));
                outline(ctx, rx + rw - 30, ry + 5, 24, 11, 5, 0x30FFFFFF);
                int kx = rx + rw - 29 + Math.round(k * 13);
                rr(ctx, kx, ry + 6, 9, 9, 4, 0xFFFFFFFF);
            }
        }

        // footer
        int fy = y0 + H - FOOT + 5;
        if (settingsOf == null) {
            int fx = x0 + SIDE + 12;
            for (Filter fl : Filter.values()) {
                int w = tw(fl.label, false) + 12;
                if (fl == filter) { rr(ctx, fx, fy - 3, w, 14, 5, 0xCC7C5CFF); outline(ctx, fx, fy - 3, w, 14, 5, 0x55FFFFFF); }
                text(ctx, fl.label, fx + 6, fy, fl == filter ? TEXT : MUTED, false);
                fx += w + 3;
            }
            String pg = "Page " + (page + 1) + " of " + pages(list.size());
            text(ctx, pg, x0 + W - 14 - tw(pg, false), fy, MUTED, false);
        }

        super.render(ctx, mx, my, delta);

        if (hover != null) {
            String tip = "Click: " + (hover.settings().isEmpty() ? "toggle" : "open settings");
            String body = fit(hover.description(), 220, false);
            int tw = Math.max(Math.max(tw(hover.name(), true), tw(tip, false)), tw(body, false)) + 12;
            int tx = Math.min(mx + 8, width - tw - 2), ty = Math.min(hoverY + ROW_H, height - 46);
            rr(ctx, tx, ty, tw, 36, 4, TOOLTIP_BG);
            outline(ctx, tx, ty, tw, 36, 4, TOOLTIP_EDGE);
            ctx.fill(tx + 4, ty, tx + tw - 4, ty + 1, a(0x66FFFFFF));
            text(ctx, hover.name(), tx + 6, ty + 4, TEXT, true);
            text(ctx, body, tx + 6, ty + 14, 0xFFB9BECC, false);
            text(ctx, tip, tx + 6, ty + 24, 0xFFC4A1FF, false);
        }
    }

    private void renderSettings(DrawContext ctx) {
        int x = x0 + SIDE + 12, w = W - SIDE - 24, y = listTop();
        text(ctx, fit(settingsOf.description(), w, false), x, y - 2, MUTED, false);
        y += 12;
        for (Setting s : settingsOf.settings()) {
            double v = settingValue(settingsOf, s);
            rr(ctx, x, y, 14, 16, 3, TILE); text(ctx, "▼", x + 3, y + 4, MUTED, false);
            rr(ctx, x + w - 14, y, 14, 16, 3, TILE); text(ctx, "▲", x + w - 11, y + 4, MUTED, false);
            int tx0 = x + 18, tx1 = x + w - 18;
            rr(ctx, tx0, y, tx1 - tx0, 16, 3, SEARCH);
            int kx = tx0 + (int) ((v - s.min()) / (s.max() - s.min()) * (tx1 - tx0 - 4));
            rr(ctx, kx, y, 4, 16, 2, ACCENT_LIGHT);
            String label = s.label() + ": " + fmt(v) + s.unit();
            text(ctx, label, (tx0 + tx1) / 2 - tw(label, true) / 2, y + 4, TEXT, true);
            y += 21;
        }
        int by = y0 + H - FOOT - 2;
        button(ctx, x, by, 96, "Reset to default", MUTED, OFF);
        button(ctx, x + w - 62, by, 62, "Save", TEXT, ACCENT);
        button(ctx, x + w - 122, by, 52, "Back", MUTED, OFF);
    }
    private void button(DrawContext ctx, int x, int y, int w, String label, int fg, int bg) {
        rr(ctx, x, y, w, 16, 4, bg);
        outline(ctx, x, y, w, 16, 4, 0x40FFFFFF);
        text(ctx, label, x + w / 2 - tw(label, true) / 2, y + 4, fg, true);
    }

    // ---------- input (1.21.9+ Click signatures; verify against your mappings) ----------
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        double mx = click.x(), my = click.y();
        if (click.button() != 0 || mx < x0 || mx > x0 + W || my < y0 || my > y0 + H) return false;

        if (my >= y0 + 4 && my < y0 + 20) {
            if (mx >= x0 + W - 22) { close(); return true; }
            if (mx >= x0 + W - 40 && mx < x0 + W - 24) {
                if (ClientPlayNetworking.canSend(Payloads.HandshakeC2S.ID)) ClientPlayNetworking.send(new Payloads.HandshakeC2S(Protocol.VERSION));
                return true;
            }
        }
        if (mx < x0 + SIDE) {
            int idx = (int) ((my - (y0 + 38)) / 20);
            if (idx >= 0 && idx < Category.values().length) { category = Category.values()[idx]; settingsOf = null; page = 0; search.setText(""); query = ""; }
            return true;
        }
        if (!AnySmpClient.authorized) return true;
        if (settingsOf != null) return clickSettings(mx, my);

        List<Feature> list = visible();
        if (my >= y0 + H - FOOT) {
            int fx = x0 + SIDE + 12;
            for (Filter fl : Filter.values()) {
                int w = tw(fl.label, false) + 12;
                if (mx >= fx && mx < fx + w) { filter = fl; page = 0; return true; }
                fx += w + 3;
            }
            if (mx > x0 + W - 90) page = (mx < x0 + W - 55) ? Math.max(0, page - 1) : Math.min(pages(list.size()) - 1, page + 1);
            return true;
        }
        int rx = x0 + SIDE + 10, rw = W - SIDE - 22;
        int rowsTop = category == Category.HOME && query.isBlank() ? listTop() + ROW_H * (list.isEmpty() ? 3 : 2) : listTop();
        int i = (int) ((my - rowsTop) / ROW_H);
        int idx = page * perPage() + i;
        if (my >= rowsTop && idx < list.size()) {
            Feature f = list.get(idx);
            if (mx >= rx + rw - 32) { send("features." + f.id(), String.valueOf(!enabled(f))); return true; }
            if (mx >= rx + rw - 64 && mx < rx + rw - 50) { ClientPrefs.toggleFavorite(f.id()); return true; }
            if (!f.settings().isEmpty()) { settingsOf = f; pending.clear(); } else send("features." + f.id(), String.valueOf(!enabled(f)));
        }
        return true;
    }

    private boolean clickSettings(double mx, double my) {
        int x = x0 + SIDE + 12, w = W - SIDE - 24, y = listTop() + 12;
        for (Setting s : settingsOf.settings()) {
            if (my >= y && my < y + 16) {
                if (mx >= x && mx < x + 14) { step(s, -1); return true; }
                if (mx >= x + w - 14) { step(s, +1); return true; }
                if (mx >= x + 18 && mx < x + w - 18) { dragging = s.key(); setFromMouse(s, mx); return true; }
            }
            y += 21;
        }
        int by = y0 + H - FOOT - 2;
        if (my >= by && my < by + 16) {
            if (mx >= x && mx < x + 96) { for (Setting s : settingsOf.settings()) pending.put(settingsOf.id() + "." + s.key(), s.def()); return true; }
            if (mx >= x + w - 122 && mx < x + w - 70) { settingsOf = null; pending.clear(); return true; }
            if (mx >= x + w - 62) {
                for (Map.Entry<String, Double> e : pending.entrySet()) send("settings." + e.getKey(), fmt(e.getValue()));
                pending.clear();
                return true;
            }
        }
        return true;
    }
    private void step(Setting s, int dir) {
        double v = settingValue(settingsOf, s) + dir * s.step();
        pending.put(settingsOf.id() + "." + s.key(), Math.max(s.min(), Math.min(s.max(), Math.round(v / s.step()) * s.step())));
    }
    private void setFromMouse(Setting s, double mx) {
        int tx0 = x0 + SIDE + 12 + 18, tx1 = x0 + W - 12 - 18;
        double f = Math.max(0, Math.min(1, (mx - tx0) / (double) (tx1 - tx0)));
        double v = s.min() + f * (s.max() - s.min());
        pending.put(settingsOf.id() + "." + s.key(), Math.max(s.min(), Math.min(s.max(), Math.round(v / s.step()) * s.step())));
    }
    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (dragging != null && settingsOf != null)
            for (Setting s : settingsOf.settings()) if (s.key().equals(dragging)) { setFromMouse(s, click.x()); return true; }
        return super.mouseDragged(click, dx, dy);
    }
    @Override public boolean mouseReleased(Click click) { dragging = null; return super.mouseReleased(click); }
}
