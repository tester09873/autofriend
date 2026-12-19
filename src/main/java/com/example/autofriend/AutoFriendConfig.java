package com.example.autofriend;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public class AutoFriendConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("autofriend.json");

    public boolean enabled = true;
    /** Seconds between each /friends add command. Keep it high enough to avoid spam kicks. */
    public int delaySeconds = 5;
    /** Per-server list of names already sent (lowercase), so nobody gets added twice. */
    public Map<String, Set<String>> handled = new HashMap<>();

    public static AutoFriendConfig load() {
        try {
            if (Files.exists(PATH)) {
                AutoFriendConfig cfg = GSON.fromJson(Files.readString(PATH), AutoFriendConfig.class);
                if (cfg != null) {
                    if (cfg.handled == null) cfg.handled = new HashMap<>();
                    if (cfg.delaySeconds < 1) cfg.delaySeconds = 5;
                    return cfg;
                }
            }
        } catch (Exception e) {
            AutoFriendMod.LOGGER.warn("Could not read config, using defaults", e);
        }
        AutoFriendConfig cfg = new AutoFriendConfig();
        cfg.save();
        return cfg;
    }

    public void save() {
        try {
            Files.writeString(PATH, GSON.toJson(this));
        } catch (IOException e) {
            AutoFriendMod.LOGGER.warn("Could not save config", e);
        }
    }

    public Set<String> handledFor(String server) {
        return handled.computeIfAbsent(server, k -> new LinkedHashSet<>());
    }
}
