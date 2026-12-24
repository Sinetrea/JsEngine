package me.cas.jsengine.stats;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import net.Indyuce.mmoitems.MMOItems;
import net.Indyuce.mmoitems.stat.type.BooleanStat;
import net.Indyuce.mmoitems.stat.type.DoubleStat;
import net.Indyuce.mmoitems.stat.type.StringListStat;
import net.Indyuce.mmoitems.stat.type.StringStat;

/** Registers custom MMOItems stat definitions from custom-stats.yml. */
public final class StatRegister {
    private StatRegister() {}

    public static void registerCustomStats(JavaPlugin plugin, FileConfiguration config) {
        if (MMOItems.plugin == null) {
            throw new IllegalStateException("MMOItems is not initialized; cannot register custom stats.");
        }

        ConfigurationSection stats = config.getConfigurationSection("stats");
        if (stats == null) {
            plugin.getLogger().warning("No 'stats' section found in custom-stats.yml.");
            return;
        }

        for (String statId : stats.getKeys(false)) {
            ConfigurationSection section = stats.getConfigurationSection(statId);
            if (section == null) continue;

            String materialName = section.getString("displayed-material", "PAPER");
            Material material = Material.matchMaterial(materialName == null ? "PAPER" : materialName);
            String type = section.getString("type", "STRING");
            String displayName = section.getString("displayed-name", statId);
            String[] lore = section.getStringList("displayed-lore").toArray(new String[0]);

            if (material == null) {
                plugin.getLogger().warning("Cannot register " + statId + ": invalid material '" + materialName + "'.");
                continue;
            }

            Set<String> disallowed = new HashSet<>();
            for (String blockedType : section.getStringList("disallowed-types")) {
                if (blockedType != null && !blockedType.isBlank()) {
                    disallowed.add("!" + blockedType.toLowerCase(Locale.ROOT));
                }
            }
            // Keep the original CustomMMOItemsStats behavior.
            disallowed.add("all");
            String[] disallowedTypes = disallowed.toArray(new String[0]);
            String normalizedType = type == null ? "" : type.toUpperCase(Locale.ROOT);

            try {
                switch (normalizedType) {
                    case "DOUBLE" -> MMOItems.plugin.getStats().register(
                            new DoubleStat(statId, material, displayName, lore, disallowedTypes, new Material[0]));
                    case "STRING" -> MMOItems.plugin.getStats().register(
                            new StringStat(statId, material, displayName, lore, disallowedTypes, new Material[0]));
                    case "BOOLEAN" -> MMOItems.plugin.getStats().register(
                            new BooleanStat(statId, material, displayName, lore, disallowedTypes, new Material[0]));
                    case "STRING_LIST" -> MMOItems.plugin.getStats().register(
                            new StringListStat(statId, material, displayName, lore, disallowedTypes, new Material[0]));
                    default -> {
                        plugin.getLogger().warning("Unknown stat type '" + type + "' for " + statId + ".");
                        continue;
                    }
                }
                plugin.getLogger().info("Registered custom stat " + statId + " (" + normalizedType + ").");
            } catch (Exception ex) {
                plugin.getLogger().severe("Failed to register stat " + statId + ": " + ex.getMessage());
                ex.printStackTrace();
            }
        }
    }
}
