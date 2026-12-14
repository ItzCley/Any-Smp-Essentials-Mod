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
    private static final int PANEL = 0xB80B0D14, SIDEBAR = 0x0EFFFFFF, DIVIDER = 0x1CFFFFFF, ROW = 0x0FFFFFFF, ROW_HOVER = 0x1FFFFFFF,
            TILE = 0x1AFFFFFF, SEARCH = 0x30000000, SEARCH_BORDER = 0x30FFFFFF, PILL = 0x486366F1, BAR = 0xFF818CF8, ACCENT = 0xFF6366F1,
            ACCENT_LIGHT = 0xFF818CF8, TEXT = 0xFFF4F6FB, MUTED = 0xFF98A1B5, BADGE = 0x20FFFFFF, BADGE_TEXT = 0xFFC3C9DA, OFF = 0x40FFFFFF,
            VALUE = 0xFFA5B4FC, TOOLTIP_BG = 0xF0121420, TOOLTIP_EDGE = 0x90818CF8;
    private static float FADE = 1f; // open animation: everything fades in
    private static final int W = 500, H = 280, SIDE = 118, LIST_TOP = 66, FOOT = 26, ROW_H = 26, NAV_H = 24, SET_H = 28;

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
    // animation state
    private final Map<String, Float> anim = new HashMap<>();
    private float navPos = -1f, chipX = -1f, chipW = 0f, contentT = 0f, baseFade = 1f;
    private String contentKey = "", hoverId = null;
    private long hoverSince = 0L;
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
        search = new TextFieldWidget(textRenderer, x0 + SIDE + 30, y0 + 43, W - SIDE - 74, 12, Text.literal("Search features"));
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
    private int prevX() { return x0 + W - 14 - 36; }
    private int nextX() { return x0 + W - 14 - 16; }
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
    private static float ease(float t) { t = Math.max(0f, Math.min(1f, t)); float u = 1f - t; return 1f - u * u * u; }
    /** A value that glides toward 1 while `on` and back to 0 otherwise (hover glows, button highlights). */
    private float hv(String key, boolean on) {
        float v = anim.getOrDefault(key, 0f);
        v += ((on ? 1f : 0f) - v) * 0.28f;
        if (Math.abs((on ? 1f : 0f) - v) < 0.01f) v = on ? 1f : 0f;
        anim.put(key, v);
        return v;
    }
    private Item iconFor(Feature f) { return FEATURE_ICON.getOrDefault(f.id(), CAT_ICON.get(f.category())); }
    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    private void iconRow(DrawContext c, int x, int y, int w, Item icon, String name, String desc, float h) {
        int rh = ROW_H - 3;
        rr(c, x, y, w, rh, 6, lerp(ROW, ROW_HOVER, h));
        outline(c, x, y, w, rh, 6, lerp(0x12FFFFFF, 0x40FFFFFF, h));
        if (h > 0.04f) rr(c, x, y + 5, 2, rh - 10, 1, ((int) (0xD0 * h) << 24) | 0x818CF8); // accent edge that fades in on hover
        rr(c, x + 4, y + 3, 20, 20, 5, lerp(TILE, 0x2AFFFFFF, h));
        if (FADE > 0.45f) c.drawItem(new ItemStack(icon), x + 6, y + 5);
        text(c, name, x + 31 + Math.round(h * 2), y + 4, TEXT, true);
        text(c, fit(desc, w - 40, false), x + 31 + Math.round(h * 2), y + 14, MUTED, false);
    }

    // ---------- render ----------
    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        float t = Math.min(1f, (System.currentTimeMillis() - openedAt) / 220f);
        FADE = 1f - (1f - t) * (1f - t); // ease-out
        baseFade = FADE;
        super.renderBackground(ctx, mx, my, delta); // the game's own blur behind the panel is what makes the glass look like acrylic
        final int baseY = y0;
        y0 = baseY + Math.round((1f - FADE) * 18); // the panel glides up into place while it fades in
        if (search != null) search.setY(y0 + 43);
        String ckey = category + "|" + page + "|" + filter + "|" + (settingsOf != null ? settingsOf.id() : "");
        if (!ckey.equals(contentKey)) { contentKey = ckey; contentT = 0f; }
        contentT = Math.min(1f, contentT + 0.07f);

        for (int i = 8; i >= 1; i--) outline(ctx, x0 - i, y0 - i + 2, W + 2 * i, H + 2 * i, 10 + i, ((0x16 / Math.max(1, i / 2)) << 24)); // soft drop shadow
        rr(ctx, x0, y0, W, H, 10, PANEL);
        ctx.fillGradient(x0 + 2, y0 + 1, x0 + W - 2, y0 + 70, a(0x1CFFFFFF), a(0x00FFFFFF)); // sheen across the top
        ctx.fillGradient(x0 + 2, y0 + H - 44, x0 + W - 2, y0 + H - 1, a(0x00000000), a(0x28000000)); // a little depth at the bottom
        ctx.fillGradient(x0 + 2, y0 + 1, x0 + W - 2, y0 + 96, a(0x2A6366F1), a(0x006366F1)); // indigo glow from the top
        ctx.fillGradient(x0 + SIDE, y0 + H - 90, x0 + W - 2, y0 + H - 1, a(0x0022D3EE), a(0x1622D3EE)); // cyan glow bottom right
        outline(ctx, x0, y0, W, H, 10, 0x30FFFFFF);
        ctx.fill(x0 + 12, y0, x0 + W - 12, y0 + 1, a(0x50FFFFFF));
        int shimmer = (int) ((System.currentTimeMillis() / 9) % (W + 160)) - 80; // a slow highlight sweeping along the top edge
        for (int i = 0; i < 80; i++) {
            int px = x0 + shimmer + i;
            if (px < x0 + 12 || px >= x0 + W - 12) continue;
            ctx.fill(px, y0, px + 1, y0 + 1, a(((int) (0xA0 * (1f - Math.abs(i - 40) / 40f)) << 24) | 0xC7D2FE));
        }

        // sidebar
        rr(ctx, x0 + 6, y0 + 6, SIDE - 8, H - 12, 8, SIDEBAR);
        outline(ctx, x0 + 6, y0 + 6, SIDE - 8, H - 12, 8, 0x16FFFFFF);

        // logo + title
        rr(ctx, x0 + 14, y0 + 14, 18, 18, 6, ACCENT);
        ctx.fillGradient(x0 + 15, y0 + 15, x0 + 31, y0 + 24, a(0x55FFFFFF), a(0x00FFFFFF));
        outline(ctx, x0 + 14, y0 + 14, 18, 18, 6, 0x55FFFFFF);
        text(ctx, "A", x0 + 20, y0 + 19, TEXT, true);
        text(ctx, "AnySMP", x0 + 38, y0 + 19, TEXT, true);

        int navTop = y0 + 42;
        int selIdx = settingsOf == null ? category.ordinal() : -1;
        if (navPos < 0) navPos = Math.max(0, selIdx);
        if (selIdx >= 0) navPos += (selIdx - navPos) * 0.28f;
        if (selIdx >= 0) { // one pill that slides to the selected tab
            int py = navTop + Math.round(navPos * NAV_H);
            rr(ctx, x0 + 10, py, SIDE - 16, NAV_H - 3, 7, PILL);
            outline(ctx, x0 + 10, py, SIDE - 16, NAV_H - 3, 7, 0x55818CF8);
            rr(ctx, x0 + 10, py + 5, 3, NAV_H - 13, 1, BAR);
        }
        int sy = navTop;
        for (Category cat : Category.values()) {
            boolean sel = cat == category && settingsOf == null;
            boolean navOver = mx >= x0 + 8 && mx < x0 + SIDE - 4 && my >= sy && my < sy + NAV_H - 2;
            float nh = hv("nav" + cat, !sel && navOver);
            if (nh > 0.02f) rr(ctx, x0 + 10, sy, SIDE - 16, NAV_H - 3, 7, lerp(0x00FFFFFF, 0x16FFFFFF, nh));
            ctx.drawItem(new ItemStack(CAT_ICON.get(cat)), x0 + 15 + Math.round(nh * 2), sy + 2);
            text(ctx, cat.label, x0 + 36 + Math.round(nh * 2), sy + 7, sel ? TEXT : lerp(0xFFB4BACB, TEXT, nh), sel);
            int n = cat == Category.HOME ? 0 : FeatureRegistry.in(cat).size();
            if (n > 0) {
                String ns = String.valueOf(n); int bw = tw(ns, false) + 9;
                rr(ctx, x0 + SIDE - 14 - bw, sy + 5, bw, 12, 6, sel ? 0x40FFFFFF : BADGE);
                text(ctx, ns, x0 + SIDE - 14 - bw + 4, sy + 7, BADGE_TEXT, false);
            }
            sy += NAV_H;
        }
        for (String locked : new String[]{"Bosses", "Structures"}) { text(ctx, locked, x0 + 36, sy + 7, 0xFF626A80, false); sy += NAV_H; }

        // header
        List<Feature> list = visible();
        String title = settingsOf != null ? settingsOf.name() : !query.isBlank() ? "Search: " + query : category.label;
        text(ctx, title, x0 + SIDE + 12, y0 + 11, TEXT, true);
        if (settingsOf == null) {
            int total = FeatureRegistry.ALL.size(), on = (int) FeatureRegistry.ALL.stream().filter(this::enabled).count();
            String sub = !query.isBlank() ? list.size() + " features match"
                    : category == Category.HOME ? "Any SMP Essentials " + "0.1.0" + " · " + on + " of " + total + " features on"
                    : list.size() + " features, " + list.stream().filter(this::enabled).count() + " switched on";
            text(ctx, sub, x0 + SIDE + 12, y0 + 24, MUTED, false);
        }
        boolean overClose = mx >= x0 + W - 26 && mx < x0 + W - 10 && my >= y0 + 8 && my < y0 + 24;
        boolean overRefresh = mx >= x0 + W - 44 && mx < x0 + W - 28 && my >= y0 + 8 && my < y0 + 24;
        float hr = hv("refresh", overRefresh), hc = hv("close", overClose);
        rr(ctx, x0 + W - 44, y0 + 8, 16, 16, 8, lerp(0x10FFFFFF, 0x30FFFFFF, hr));
        rr(ctx, x0 + W - 26, y0 + 8, 16, 16, 8, lerp(0x10FFFFFF, 0x90EF4444, hc));
        text(ctx, "↻", x0 + W - 40, y0 + 12, lerp(MUTED, TEXT, hr), false);
        text(ctx, "✕", x0 + W - 22, y0 + 12, lerp(MUTED, TEXT, hc), false);
        rr(ctx, x0 + SIDE + 10, y0 + 38, W - SIDE - 22, 20, 10, SEARCH);
        outline(ctx, x0 + SIDE + 10, y0 + 38, W - SIDE - 22, 20, 10, search != null && search.isFocused() ? 0x90818CF8 : SEARCH_BORDER);
        text(ctx, "⌕", x0 + SIDE + 20, y0 + 44, MUTED, false);

        Feature hover = null; int hoverY = 0;
        int rx = x0 + SIDE + 10, rw = W - SIDE - 22;
        if (!AnySmpClient.authorized) {
            text(ctx, "Not authorized. Owners only.", rx, listTop() + 6, 0xFFE05555, false);
        } else if (settingsOf != null) {
            renderSettings(ctx);
        } else {
            if (category == Category.HOME && query.isBlank()) {
                int y = listTop();
                iconRow(ctx, rx, y, rw, Items.DIAMOND, "Any SMP Essentials 0.1.0", "Everything your SMP needs, in one place.", 0f);
                iconRow(ctx, rx, y + ROW_H, rw, Items.NETHER_STAR, "Add favorites", "Star a feature from the list, or open one and star the settings you want.", 0f);
                if (list.isEmpty()) iconRow(ctx, rx, y + ROW_H * 2, rw, Items.IRON_INGOT, "No favorites yet", "Star the features and settings you use most: click the star beside a feature.", 0f);
            }
            int rowsTop = category == Category.HOME && query.isBlank() ? listTop() + ROW_H * (list.isEmpty() ? 3 : 2) : listTop();
            int first = page * perPage();
            int avail = (y0 + H - FOOT - 4 - rowsTop) / ROW_H;
            for (int i = 0; i < avail && first + i < list.size(); i++) {
                Feature f = list.get(first + i);
                int ry = rowsTop + i * ROW_H;
                boolean over = mx >= rx && mx < rx + rw && my >= ry && my < ry + ROW_H;
                if (over) { hover = f; hoverY = ry; }
                float tr = ease(contentT * 1.7f - i * 0.09f); // rows cascade in one after another
                FADE = baseFade * tr;
                int oy = ry + Math.round((1f - tr) * 10);
                iconRow(ctx, rx, oy, rw - 74, iconFor(f), f.name(), f.description(), hv("row" + f.id(), over));
                text(ctx, ClientPrefs.isFavorite(f.id()) ? "★" : "☆", rx + rw - 64, oy + 8, ClientPrefs.isFavorite(f.id()) ? 0xFFFFC53D : MUTED, false);
                if (!f.settings().isEmpty()) text(ctx, "⚙", rx + rw - 48, oy + 8, MUTED, false);
                float target = enabled(f) ? 1f : 0f;
                float k = knob.merge(f.id(), target, (cur, tgt) -> cur + (tgt - cur) * 0.3f);
                rr(ctx, rx + rw - 34, oy + 5, 28, 14, 7, lerp(OFF, ACCENT, k));
                outline(ctx, rx + rw - 34, oy + 5, 28, 14, 7, 0x30FFFFFF);
                int stretch = Math.round((float) Math.sin(Math.PI * k) * 3f); // the knob stretches while it travels
                int kx = rx + rw - 32 + Math.round(k * (14 - stretch));
                rr(ctx, kx, oy + 7, 10 + stretch, 10, 5, 0xFFFFFFFF);
                FADE = baseFade;
            }
        }

        // footer
        int fy = y0 + H - FOOT + 6;
        if (settingsOf == null) {
            Filter[] fls = Filter.values();
            int[] cx = new int[fls.length], cw = new int[fls.length];
            int fx = x0 + SIDE + 12;
            for (int i = 0; i < fls.length; i++) { cw[i] = tw(fls[i].label, false) + 14; cx[i] = fx; fx += cw[i] + 4; }
            int sel = filter.ordinal();
            if (chipX < 0) { chipX = cx[sel]; chipW = cw[sel]; }
            chipX += (cx[sel] - chipX) * 0.3f; chipW += (cw[sel] - chipW) * 0.3f; // the highlight glides between chips
            rr(ctx, Math.round(chipX), fy - 4, Math.round(chipW), 16, 8, 0xCC6366F1);
            outline(ctx, Math.round(chipX), fy - 4, Math.round(chipW), 16, 8, 0x55FFFFFF);
            for (int i = 0; i < fls.length; i++) {
                boolean over = mx >= cx[i] && mx < cx[i] + cw[i] && my >= fy - 4 && my < fy + 12;
                float h = hv("chip" + i, over && i != sel);
                if (h > 0.02f) rr(ctx, cx[i], fy - 4, cw[i], 16, 8, lerp(0x00FFFFFF, 0x16FFFFFF, h));
                text(ctx, fls[i].label, cx[i] + 7, fy, i == sel ? TEXT : lerp(MUTED, TEXT, h), false);
            }
            String pg = (page + 1) + " / " + pages(list.size());
            boolean overPrev = mx >= prevX() && mx < prevX() + 16 && my >= fy - 4 && my < fy + 12;
            boolean overNext = mx >= nextX() && mx < nextX() + 16 && my >= fy - 4 && my < fy + 12;
            rr(ctx, prevX(), fy - 4, 16, 16, 8, lerp(0x12FFFFFF, 0x30FFFFFF, hv("prev", overPrev))); text(ctx, "‹", prevX() + 5, fy, MUTED, true);
            rr(ctx, nextX(), fy - 4, 16, 16, 8, lerp(0x12FFFFFF, 0x30FFFFFF, hv("next", overNext))); text(ctx, "›", nextX() + 5, fy, MUTED, true);
            text(ctx, pg, prevX() - 8 - tw(pg, false), fy, MUTED, false);
        }

        super.render(ctx, mx, my, delta);

        String hid = hover != null ? hover.id() : null;
        long now = System.currentTimeMillis();
        if (!Objects.equals(hid, hoverId)) { hoverId = hid; hoverSince = now; }
        float tf = hover == null ? 0f : ease((now - hoverSince - 400) / 180f); // the tooltip waits a moment, then fades in
        if (hover != null && tf > 0f) {
            FADE = baseFade * tf;
            String tip = "Click: " + (hover.settings().isEmpty() ? "toggle" : "open settings");
            String body = fit(hover.description(), 220, false);
            int tw = Math.max(Math.max(tw(hover.name(), true), tw(tip, false)), tw(body, false)) + 12;
            int tx = Math.min(mx + 8, width - tw - 2), ty = Math.min(hoverY + ROW_H, height - 46) + Math.round((1f - tf) * 5);
            rr(ctx, tx, ty, tw, 36, 6, TOOLTIP_BG);
            outline(ctx, tx, ty, tw, 36, 6, TOOLTIP_EDGE);
            ctx.fill(tx + 4, ty, tx + tw - 4, ty + 1, a(0x66FFFFFF));
            text(ctx, hover.name(), tx + 6, ty + 4, TEXT, true);
            text(ctx, body, tx + 6, ty + 14, 0xFFB9BECC, false);
            text(ctx, tip, tx + 6, ty + 24, 0xFFC4A1FF, false);
            FADE = baseFade;
        }
        y0 = baseY;
    }

    private void renderSettings(DrawContext ctx) {
        int x = x0 + SIDE + 12, w = W - SIDE - 24, y = listTop();
        text(ctx, fit(settingsOf.description(), w, false), x, y - 2, MUTED, false);
        y += 14;
        int idx = 0;
        for (Setting s : settingsOf.settings()) {
            float tr = ease(contentT * 1.7f - idx++ * 0.1f);
            FADE = baseFade * tr;
            int yy = y + Math.round((1f - tr) * 8);
            double v = settingValue(settingsOf, s);
            String val = fmt(v) + s.unit();
            text(ctx, fit(s.label(), w - tw(val, true) - 12, true), x, yy, TEXT, true);
            text(ctx, val, x + w - tw(val, true), yy, VALUE, true);
            int ty = yy + 12;
            rr(ctx, x, ty, 14, 14, 7, TILE); text(ctx, "-", x + 5, ty + 3, MUTED, true);
            rr(ctx, x + w - 14, ty, 14, 14, 7, TILE); text(ctx, "+", x + w - 10, ty + 3, MUTED, true);
            int tx0 = x + 20, tx1 = x + w - 20;
            rr(ctx, tx0, ty + 5, tx1 - tx0, 4, 2, 0x2CFFFFFF);
            float frac = (float) ((v - s.min()) / (s.max() - s.min()));
            String ak = "sl" + settingsOf.id() + s.key();
            float shown = anim.getOrDefault(ak, frac);
            shown += (frac - shown) * 0.35f; anim.put(ak, shown); // the knob glides to its value
            int kx = tx0 + (int) (shown * (tx1 - tx0));
            if (kx > tx0) rr(ctx, tx0, ty + 5, kx - tx0, 4, 2, ACCENT);
            rr(ctx, kx - 5, ty + 2, 10, 10, 5, 0xFFFFFFFF);
            outline(ctx, kx - 5, ty + 2, 10, 10, 5, 0x40818CF8);
            y += SET_H;
        }
        FADE = baseFade;
        int by = y0 + H - FOOT - 2;
        button(ctx, x, by, 96, "Reset to default", MUTED, OFF);
        button(ctx, x + w - 62, by, 62, "Save", TEXT, ACCENT);
        button(ctx, x + w - 122, by, 52, "Back", MUTED, OFF);
    }
    private void button(DrawContext ctx, int x, int y, int w, String label, int fg, int bg) {
        rr(ctx, x, y, w, 16, 8, bg);
        outline(ctx, x, y, w, 16, 8, 0x40FFFFFF);
        text(ctx, label, x + w / 2 - tw(label, true) / 2, y + 4, fg, true);
    }

    // ---------- input (1.21.9+ Click signatures; verify against your mappings) ----------
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (System.currentTimeMillis() - openedAt < 220) return true; // still gliding in
        if (super.mouseClicked(click, doubled)) return true;
        double mx = click.x(), my = click.y();
        if (click.button() != 0 || mx < x0 || mx > x0 + W || my < y0 || my > y0 + H) return false;

        if (my >= y0 + 8 && my < y0 + 24) {
            if (mx >= x0 + W - 26 && mx < x0 + W - 10) { close(); return true; }
            if (mx >= x0 + W - 44 && mx < x0 + W - 28) {
                if (ClientPlayNetworking.canSend(Payloads.HandshakeC2S.ID)) ClientPlayNetworking.send(new Payloads.HandshakeC2S(Protocol.VERSION));
                return true;
            }
        }
        if (mx < x0 + SIDE) {
            int idx = (int) ((my - (y0 + 42)) / NAV_H);
            if (idx >= 0 && idx < Category.values().length) { category = Category.values()[idx]; settingsOf = null; page = 0; search.setText(""); query = ""; }
            return true;
        }
        if (!AnySmpClient.authorized) return true;
        if (settingsOf != null) return clickSettings(mx, my);

        List<Feature> list = visible();
        if (my >= y0 + H - FOOT) {
            int fx = x0 + SIDE + 12;
            for (Filter fl : Filter.values()) {
                int w = tw(fl.label, false) + 14;
                if (mx >= fx && mx < fx + w) { filter = fl; page = 0; return true; }
                fx += w + 4;
            }
            if (mx >= prevX() && mx < prevX() + 16) page = Math.max(0, page - 1);
            else if (mx >= nextX() && mx < nextX() + 16) page = Math.min(pages(list.size()) - 1, page + 1);
            return true;
        }
        int rx = x0 + SIDE + 10, rw = W - SIDE - 22;
        int rowsTop = category == Category.HOME && query.isBlank() ? listTop() + ROW_H * (list.isEmpty() ? 3 : 2) : listTop();
        int i = (int) ((my - rowsTop) / ROW_H);
        int idx = page * perPage() + i;
        if (my >= rowsTop && idx < list.size()) {
            Feature f = list.get(idx);
            if (mx >= rx + rw - 36) { send("features." + f.id(), String.valueOf(!enabled(f))); return true; }
            if (mx >= rx + rw - 66 && mx < rx + rw - 52) { ClientPrefs.toggleFavorite(f.id()); return true; }
            if (!f.settings().isEmpty()) { settingsOf = f; pending.clear(); } else send("features." + f.id(), String.valueOf(!enabled(f)));
        }
        return true;
    }

    private boolean clickSettings(double mx, double my) {
        int x = x0 + SIDE + 12, w = W - SIDE - 24, y = listTop() + 14;
        for (Setting s : settingsOf.settings()) {
            if (my >= y + 10 && my < y + 28) {
                if (mx >= x && mx < x + 14) { step(s, -1); return true; }
                if (mx >= x + w - 14) { step(s, +1); return true; }
                if (mx >= x + 20 && mx < x + w - 20) { dragging = s.key(); setFromMouse(s, mx); return true; }
            }
            y += SET_H;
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
        int tx0 = x0 + SIDE + 12 + 20, tx1 = x0 + W - 12 - 20;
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
