package me.cas.jsengine.stats;

import java.io.File;
import java.io.IOException;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bstats.bukkit.Metrics;

/**
 * Internal replacement for the old CustomMMOItemsStats plugin.
 * Uses JsEngine as the owning plugin; no second JavaPlugin is created.
 */
public final class CustomStatsModule {
    private static final int BSTATS_PLUGIN_ID = 18246;
    private static final String CONFIG_RESOURCE = "custom-stats.yml";

    private final JavaPlugin plugin;
    private FileConfiguration config;
    private Metrics metrics;

    public CustomStatsModule(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Called from JsEngine.onLoad(), after its declared dependencies have loaded. */
    public void loadAndRegister() {
        loadConfig();
        StatRegister.registerCustomStats(plugin, config);
    }

    /** Called from JsEngine.onEnable(). */
    public void startMetrics() {
        if (config == null) return;
        if (config.getBoolean("options.bstats", true)) {
            metrics = new Metrics(plugin, BSTATS_PLUGIN_ID);
            plugin.getLogger().info("bStats is enabled.");
        } else {
            plugin.getLogger().info("bStats is disabled by custom-stats.yml.");
        }
    }

    public void reloadConfigOnly() {
        loadConfig();
    }

    private void loadConfig() {
        File file = new File(plugin.getDataFolder(), CONFIG_RESOURCE);
        if (!file.exists()) {
            plugin.getDataFolder().mkdirs();
            plugin.saveResource(CONFIG_RESOURCE, false);
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            config = yaml;
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException("Cannot load " + CONFIG_RESOURCE, ex);
        }
    }
}
