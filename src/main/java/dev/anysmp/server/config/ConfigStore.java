package dev.anysmp.server.config;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Persistent JSON config. Atomic writes; corrupt files are backed up, never silently discarded. */
public final class ConfigStore {
    private static final Logger LOG = LoggerFactory.getLogger("anysmp/config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("anysmp").resolve("config.json");
    private JsonObject root = defaults();

    private static JsonObject defaults() {
        JsonObject o = new JsonObject();
        o.add("owners", new JsonArray());   // UUID strings
        JsonObject f = new JsonObject();
        f.addProperty("unstable_smp", true); // game modes default on; toggle in the GUI
        o.add("features", f); // feature id -> boolean
        o.add("settings", new JsonObject()); // feature id -> object of values
        o.add("players", new JsonObject());  // uuid -> object of ints
        return o;
    }

    public synchronized void load() {
        try {
            if (!Files.exists(file)) { save(); return; }
            JsonElement e = JsonParser.parseString(Files.readString(file));
            if (!e.isJsonObject()) throw new JsonParseException("root is not an object");
            root = e.getAsJsonObject();
            for (Map.Entry<String, JsonElement> d : defaults().entrySet())
                if (!root.has(d.getKey())) root.add(d.getKey(), d.getValue());
            LOG.info("Loaded config from {}", file);
        } catch (IOException | JsonParseException ex) {
            LOG.error("Config unreadable ({}); backing up and starting from defaults", ex.getMessage());
            try { Files.move(file, file.resolveSibling("config.json.broken-" + System.currentTimeMillis())); } catch (IOException ignored) {}
            root = defaults();
            save();
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("config.json.tmp");
            Files.writeString(tmp, GSON.toJson(root));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            LOG.error("Failed to save config", ex);
        }
    }

    public synchronized Set<String> owners() {
        Set<String> s = new LinkedHashSet<>();
        root.getAsJsonArray("owners").forEach(e -> s.add(e.getAsString()));
        return s;
    }

    public synchronized boolean addOwner(UUID id) {
        if (owners().contains(id.toString())) return false;
        root.getAsJsonArray("owners").add(id.toString());
        save();
        return true;
    }

    public synchronized boolean removeOwner(UUID id) {
        JsonArray old = root.getAsJsonArray("owners"), neu = new JsonArray();
        boolean removed = false;
        for (JsonElement e : old) { if (e.getAsString().equals(id.toString())) removed = true; else neu.add(e); }
        if (removed) { root.add("owners", neu); save(); }
        return removed;
    }

    public synchronized boolean isFeatureEnabled(String id) {
        JsonElement e = root.getAsJsonObject("features").get(id);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    /** Applies "features.<id>" (boolean) or "settings.<id>.<key>" (JSON primitive). Owner-gated by caller. Returns error or null. */
    public synchronized String applyUpdate(String path, String valueJson) {
        String[] p = path.split("\\.");
        JsonElement v;
        try { v = JsonParser.parseString(valueJson); } catch (JsonParseException ex) { return "invalid JSON value"; }
        if (!v.isJsonPrimitive()) return "value must be a primitive";
        if (p.length == 2 && p[0].equals("features") && v.getAsJsonPrimitive().isBoolean()) {
            root.getAsJsonObject("features").add(p[1], v);
        } else if (p.length == 3 && p[0].equals("settings")) {
            JsonObject s = root.getAsJsonObject("settings");
            if (!s.has(p[1])) s.add(p[1], new JsonObject());
            s.getAsJsonObject(p[1]).add(p[2], v);
        } else return "unknown path";
        save();
        return null;
    }

    public synchronized double getSetting(String featureId, String key, double def) {
        JsonObject st = root.getAsJsonObject("settings");
        if (st.has(featureId) && st.getAsJsonObject(featureId).has(key)) {
            try { return st.getAsJsonObject(featureId).get(key).getAsDouble(); } catch (RuntimeException ignored) {}
        }
        return def;
    }

    public synchronized int getPlayerInt(UUID id, String key, int def) {
        JsonObject pl = root.getAsJsonObject("players");
        if (pl.has(id.toString()) && pl.getAsJsonObject(id.toString()).has(key)) {
            try { return pl.getAsJsonObject(id.toString()).get(key).getAsInt(); } catch (RuntimeException ignored) {}
        }
        return def;
    }

    public synchronized void setPlayerInt(UUID id, String key, int value) {
        JsonObject pl = root.getAsJsonObject("players");
        if (!pl.has(id.toString())) pl.add(id.toString(), new JsonObject());
        pl.getAsJsonObject(id.toString()).addProperty(key, value);
        save();
    }

    public synchronized String snapshotJson() {
        JsonObject copy = root.deepCopy();
        copy.remove("owners"); // never leak owner list over the wire
        copy.remove("players");
        return GSON.toJson(copy);
    }
}
