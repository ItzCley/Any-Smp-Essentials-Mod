package dev.anysmp.client;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Client-only persistent preferences (favorites). */
public final class ClientPrefs {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("anysmp").resolve("client.json");
    private static final Set<String> FAVORITES = new LinkedHashSet<>();
    private static boolean loaded;

    private ClientPrefs() {}

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            JsonObject o = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
            if (o.has("favorites")) o.getAsJsonArray("favorites").forEach(e -> FAVORITES.add(e.getAsString()));
        } catch (IOException | RuntimeException ex) {
            AnySmpClient.LOG.warn("Could not read client prefs: {}", ex.getMessage());
        }
    }

    public static synchronized boolean isFavorite(String id) { load(); return FAVORITES.contains(id); }

    public static synchronized void toggleFavorite(String id) {
        load();
        if (!FAVORITES.remove(id)) FAVORITES.add(id);
        try {
            Files.createDirectories(FILE.getParent());
            JsonObject o = new JsonObject();
            JsonArray a = new JsonArray();
            FAVORITES.forEach(a::add);
            o.add("favorites", a);
            Files.writeString(FILE, o.toString());
        } catch (IOException ex) {
            AnySmpClient.LOG.warn("Could not save client prefs: {}", ex.getMessage());
        }
    }
}
