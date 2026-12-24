package me.cas.jsengine.bridge;

import me.cas.jsengine.JsEngine;
import io.lumine.mythic.lib.api.item.NBTItem;
import io.lumine.mythic.lib.api.player.MMOPlayerData;
import io.lumine.mythic.lib.api.stat.modifier.StatModifier;
import io.lumine.mythic.lib.player.modifier.ModifierType;
import net.Indyuce.mmoitems.MMOItems;
import net.Indyuce.mmoitems.api.Type;
import net.Indyuce.mmoitems.api.item.mmoitem.MMOItem;
import net.Indyuce.mmoitems.api.player.PlayerData;
import net.Indyuce.mmoitems.stat.data.DoubleData;
import net.Indyuce.mmoitems.stat.type.DoubleStat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.plugin.java.JavaPlugin;
import org.graalvm.polyglot.Value;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class MMOBridge {

    private final JsEngine plugin;
    private final Map<UUID, Map<String, StatModifier>> modifiers = new ConcurrentHashMap<>();
    public final Map<UUID, Map<String, String>> modifierDetails = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Boolean>> marks = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, StackValue>> stacks = new ConcurrentHashMap<>();
    private final java.util.Set<BukkitTask> scheduledTasks = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> pendingStatUpdates = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<SlotContext> activeSlot = new ThreadLocal<>();
    private final Map<UUID, Map<String, java.util.Set<String>>> slotKeys = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, java.util.Set<BukkitTask>>> slotTasks = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> pendingFullUpdates = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Map<String, Boolean>> pendingStatRefresh = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> statBatchDepth = new ConcurrentHashMap<>();

    private static final class SlotContext {
        final UUID player;
        final String slot;
        SlotContext(UUID player, String slot) { this.player = player; this.slot = slot; }
    }
    private static final class StackValue {
        volatile int count;
        volatile long expiresAt;
        BukkitTask task;
    }

public MMOBridge(JsEngine plugin) { this.plugin = plugin; }
    public void beginSlot(Player player, String slot) {
        if (player != null) activeSlot.set(new SlotContext(player.getUniqueId(), slot));
    }
    public void endSlot() { activeSlot.remove(); }
    private String scopedKey(Player player, String key) {
        SlotContext context = activeSlot.get();
        if (player != null && context != null && context.player.equals(player.getUniqueId()))
            return context.slot + ":" + key;
        return key;
    }

    public void clearSlotModifiers(Player player, String slot) {
        if (player == null || slot == null) return;
        Map<String, java.util.Set<String>> bySlot = slotKeys.get(player.getUniqueId());
        if (bySlot != null) {
            java.util.Set<String> keys = bySlot.remove(slot);
            if (keys != null) for (String key : new java.util.HashSet<>(keys)) removeStat(player, key);
            if (bySlot.isEmpty()) slotKeys.remove(player.getUniqueId(), bySlot);
        }
        Map<String, java.util.Set<BukkitTask>> tasksBySlot = slotTasks.get(player.getUniqueId());
        if (tasksBySlot != null) {
            java.util.Set<BukkitTask> tasks = tasksBySlot.remove(slot);
            if (tasks != null) for (BukkitTask task : tasks) { task.cancel(); scheduledTasks.remove(task); }
            if (tasksBySlot.isEmpty()) slotTasks.remove(player.getUniqueId(), tasksBySlot);
        }
    }
    private void trackTask(BukkitTask task, SlotContext context) {
        if (task == null) return;
        scheduledTasks.add(task);
        if (context != null) slotTasks.computeIfAbsent(context.player, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(context.slot, k -> ConcurrentHashMap.newKeySet()).add(task);
    }
    private void untrackTask(BukkitTask task, SlotContext context) {
        if (task == null) return;
        scheduledTasks.remove(task);
        if (context == null) return;
        Map<String, java.util.Set<BukkitTask>> bySlot = slotTasks.get(context.player);
        if (bySlot == null) return;
        java.util.Set<BukkitTask> tasks = bySlot.get(context.slot);
        if (tasks != null) { tasks.remove(task); if (tasks.isEmpty()) bySlot.remove(context.slot); }
        if (bySlot.isEmpty()) slotTasks.remove(context.player, bySlot);
    }

    // ===== ITEM ID =====
    public boolean hasModifier(
            Player player,
            String key) {

        if (player == null
                || key == null
                || key.isBlank()) {
            return false;
        }

        Map<String, StatModifier> map = modifiers.get(player.getUniqueId());
        return map != null && map.containsKey(scopedKey(player, key));
    }

    // Backward-compatible alias used by Buffer.js / Buffer2.js / Buffer3.js.
    public boolean hasBuff(Player player, String key) { return hasModifier(player, key); }

    public boolean syncModifier(
            Player player,
            String key,
            boolean enabled,
            String stat,
            double value) {

        if (enabled) {

            if (!hasModifier(player, key)) {
                addRelative(player, stat, value, key);
                return true;
            }

        } else {

            if (hasModifier(player, key)) {
                removeStat(player, key);
                return true;
            }
        }

        return false;
    }

    public String getId(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        try {
            NBTItem nbt = NBTItem.get(item);
            if (nbt == null) {
                return null;
            }
            return MMOItems.getID(nbt);
        } catch (Exception ignored) {
            return null;
        }
    }

    // ===== READ ITEM STAT =====
    public double getStat(ItemStack item, String statName) {
        if (item == null || item.getType().isAir() || statName == null || statName.isBlank()) {
            return 0D;
        }

        try {
            NBTItem nbt = NBTItem.get(item);
            if (nbt == null) {
                return 0D;
            }

            Type type = MMOItems.getType(nbt);
            String id = MMOItems.getID(nbt);

            if (type == null || id == null) {
                return 0D;
            }

            MMOItem mmoItem = MMOItems.plugin.getMMOItem(type, id);
            if (mmoItem == null) {
                return 0D;
            }

            Object rawStat = MMOItems.plugin.getStats().get(statName);
            if (!(rawStat instanceof DoubleStat stat)) {
                return 0D;
            }

            var data = mmoItem.getData(stat);
            if (data instanceof DoubleData doubleData) {
                return doubleData.getValue();
            }

            return 0D;
        } catch (Exception ignored) {
            return 0D;
        }
    }

    // ===== READ PLAYER STAT =====
    public double getStat(Player player, String statName) {
        if (player == null || statName == null || statName.isBlank()) {
            return 0D;
        }

        try {
            PlayerData data = PlayerData.get(player);
            if (data == null) {
                return 0D;
            }

            Object rawStat = MMOItems.plugin.getStats().get(statName);
            if (!(rawStat instanceof DoubleStat stat)) {
                return 0D;
            }

            return data.getStats().getStat(stat);
        } catch (Exception ignored) {
            return 0D;
        }
    }

    // ===== ADD PERMANENT PLAYER STAT =====
    public void addStat(Player player, String statName, double amount, String key) {
        addStatInternal(player, statName, amount, key, ModifierType.RELATIVE);
    }

    public void addRelative(Player player,
            String statName,
            double amount,
            String key) {

        addStatInternal(
                player,
                statName,
                amount,
                key,
                ModifierType.RELATIVE);
    }

    public boolean syncRelative(
            Player player,
            String key,
            boolean enabled,
            String stat,
            double amount) {

        return syncModifierInternal(
                player,
                key,
                enabled,
                stat,
                amount,
                ModifierType.RELATIVE);
    }

    public boolean syncFlat(
            Player player,
            String key,
            boolean enabled,
            String stat,
            double amount) {

        return syncModifierInternal(
                player,
                key,
                enabled,
                stat,
                amount,
                ModifierType.FLAT);
    }

    public boolean syncMultiplier(
            Player player,
            String key,
            boolean enabled,
            String stat,
            double amount) {

        return syncModifierInternal(
                player,
                key,
                enabled,
                stat,
                amount,
                ModifierType.ADDITIVE_MULTIPLIER);
    }

    public void addFlat(Player player,
            String statName,
            double amount,
            String key) {

        addStatInternal(
                player,
                statName,
                amount,
                key,
                ModifierType.FLAT);
    }

    public void addMultiplier(Player player,
            String statName,
            double amount,
            String key) {

        addStatInternal(
                player,
                statName,
                amount,
                key,
                ModifierType.ADDITIVE_MULTIPLIER);
    }

    private void requestStatUpdate(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        if (!pendingFullUpdates.add(uuid)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            pendingFullUpdates.remove(uuid);
            if (!player.isOnline()) return;
            try {
                PlayerData data = PlayerData.get(player);
                if (data != null) data.getStats().updateStats();
            } catch (Exception ex) {
                plugin.getLogger().warning("Could not refresh stats for " + player.getName() + ": " + ex.getMessage());
            }
        });
    }

    public void beginStatBatch(Player player) {
        if (player != null) statBatchDepth.merge(player.getUniqueId(), 1, Integer::sum);
    }

    public void endStatBatch(Player player) {
        if (player == null) return;
        statBatchDepth.computeIfPresent(player.getUniqueId(), (uuid, depth) -> depth <= 1 ? null : depth - 1);
    }

    public void requestStatRefresh(Player player, String statName) {
        if (player == null || statName == null || statName.isBlank() || !player.isOnline()) return;
        UUID uuid = player.getUniqueId();
        Map<String, Boolean> pending = pendingStatRefresh.computeIfAbsent(uuid, id -> new ConcurrentHashMap<>());
        if (pending.putIfAbsent(statName, Boolean.TRUE) != null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            Map<String, Boolean> current = pendingStatRefresh.get(uuid);
            if (current == null || current.remove(statName) == null) return;
            try {
                if (player.isOnline()) {
                    MMOPlayerData data = MMOPlayerData.get(player);
                    if (data != null) data.getStatMap().update(statName);
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("Could not refresh " + statName + " for " + player.getName() + ": " + ex.getMessage());
            } finally {
                if (current.isEmpty()) pendingStatRefresh.remove(uuid, current);
            }
        });
    }

    public void refreshAllStats(Player player) {
        requestStatUpdate(player);
    }

    private void addStatInternal(Player player, String statName, double amount, String key, ModifierType type) {
        if (player == null || statName == null || key == null || key.isBlank()) {
            return;
        }

        if (Math.abs(amount) < 1.0E-9) {
            return;
        }
        key = scopedKey(player, key);

        try {
            Object rawStat = MMOItems.plugin.getStats().get(statName);
            if (!(rawStat instanceof DoubleStat)) {
                return;
            }

            MMOPlayerData data = MMOPlayerData.get(player);
            if (data == null) {
                return;
            }

            UUID uuid = player.getUniqueId();
            Map<String, StatModifier> map = modifiers.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());

            StatModifier old = map.remove(key);
            if (old != null) {
                try {
                    old.unregister(data);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            StatModifier modifier = new StatModifier(
                    "js_" + key + "_" + uuid.toString().replace("-", ""),
                    statName,
                    amount,
                    type);

            modifier.register(data);
            map.put(key, modifier);
            modifierDetails.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(key, statName + " = " + amount + " (" + type.name() + ")");
            SlotContext context = activeSlot.get();
            if (context != null && context.player.equals(uuid)) {
                slotKeys.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>())
                        .computeIfAbsent(context.slot, k -> ConcurrentHashMap.newKeySet()).add(key);
            }

            if (plugin.isTicking(player) || statBatchDepth.getOrDefault(uuid, 0) > 0) requestStatRefresh(player, statName);
            else requestStatUpdate(player);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private boolean syncModifierInternal(
            Player player,
            String key,
            boolean enabled,
            String stat,
            double amount,
            ModifierType type) {

        if (enabled) {

            if (!hasModifier(player, key)) {

                addStatInternal(
                        player,
                        stat,
                        amount,
                        key,
                        type);

                return true;
            }

        } else {

            if (hasModifier(player, key)) {

                removeStat(player, key);

                return true;
            }
        }

        return false;
    }

    // ===== REMOVE ONE PLAYER STAT =====
    public void removeStat(Player player, String key) {
        if (player == null || key == null || key.isBlank()) return;
        key = scopedKey(player, key);
        try {
            MMOPlayerData data = MMOPlayerData.get(player);
            if (data == null) {
                return;
            }

            UUID uuid = player.getUniqueId();

            Map<String, StatModifier> map = modifiers.get(uuid);

            if (map == null)
                return;

            StatModifier mod = map.remove(key);
            Map<String, String> details = modifierDetails.get(uuid);
            if (details != null) { details.remove(key); if (details.isEmpty()) modifierDetails.remove(uuid, details); }
            Map<String, java.util.Set<String>> bySlot = slotKeys.get(uuid);
            if (bySlot != null) {
                for (java.util.Set<String> keys : bySlot.values()) keys.remove(key);
                bySlot.values().removeIf(java.util.Set::isEmpty);
                if (bySlot.isEmpty()) slotKeys.remove(uuid, bySlot);
            }

            if (mod == null)
                return;
            try {
                mod.unregister(data);
            } catch (Exception e) {
                e.printStackTrace();
            }

            if (plugin.isTicking(player) || statBatchDepth.getOrDefault(uuid, 0) > 0) requestStatRefresh(player, mod.getStat());
            else requestStatUpdate(player);
            if (map.isEmpty()) {
                modifiers.remove(uuid);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ===== MODIFIERS (1 lần kích hoạt) =====

    public void setMark(Player player, String key, boolean value) {
        if (player == null || key == null || key.isBlank()) {
            return;
        }

        UUID uuid = player.getUniqueId();
        Map<String, Boolean> map = marks.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());

        if (value) {
            map.put(key, true);
        } else {
            map.remove(key);
        }
    }

    public boolean hasMark(Player player, String key) {

        if (player == null || key == null || key.isBlank()) {
            return false;
        }

        Map<String, Boolean> map = marks.get(player.getUniqueId());

        return map != null && Boolean.TRUE.equals(map.get(key));
    }

    public void clearMark(Player player, String key) {

        if (player == null || key == null)
            return;

        Map<String, Boolean> map = marks.get(player.getUniqueId());

        if (map == null)
            return;

        map.remove(key);

        if (map.isEmpty()) {
            marks.remove(player.getUniqueId());
        }
    }

    // ===== COOLDOWN =====
    public void setCooldown(Player player, String key, double seconds) {
        if (player == null || key == null || key.isBlank()) return;
        long until = System.currentTimeMillis() + Math.max(0L, (long)(seconds * 1000D));
        cooldowns.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>()).put(key, until);
    }
    public boolean isOnCooldown(Player player, String key) { return getRemainingCooldown(player, key) > 0D; }
    public double getRemainingCooldown(Player player, String key) {
        if (player == null || key == null) return 0D;
        Map<String, Long> map = cooldowns.get(player.getUniqueId());
        if (map == null) return 0D;
        Long until = map.get(key);
        if (until == null) return 0D;
        long remaining = until - System.currentTimeMillis();
        if (remaining <= 0L) { map.remove(key); return 0D; }
        return remaining / 1000D;
    }

    // ===== STACKS =====
    public int addStack(Entity entity, String key, int amount, int max, double resetSeconds) {
        if (entity == null || key == null || key.isBlank()) return 0;
        UUID id = entity.getUniqueId();
        Map<String, StackValue> map = stacks.computeIfAbsent(id, k -> new ConcurrentHashMap<>());
        StackValue value = map.computeIfAbsent(key, k -> new StackValue());
        synchronized (value) {
            value.count = Math.max(0, Math.min(Math.max(1, max), value.count + amount));
            value.expiresAt = System.currentTimeMillis() + Math.max(1L, (long)(resetSeconds * 1000D));
            if (value.task != null) value.task.cancel();
            value.task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                map.remove(key, value);
                if (map.isEmpty()) stacks.remove(id, map);
            }, Math.max(1L, (long)(resetSeconds * 20D)));
            return value.count;
        }
    }
    public int getStack(Entity entity, String key) {
        if (entity == null || key == null) return 0;
        Map<String, StackValue> map = stacks.get(entity.getUniqueId());
        if (map == null) return 0;
        StackValue value = map.get(key);
        if (value == null || value.expiresAt <= System.currentTimeMillis()) return 0;
        return value.count;
    }

    // ===== JS SCHEDULER =====
    public BukkitTask delay(long ticks, Value callback) {
        if (callback == null || !callback.canExecute()) return null;
        SlotContext context = activeSlot.get();
        final BukkitTask[] holder = new BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try { safeExecute(callback, context); }
            finally { untrackTask(holder[0], context); }
        }, Math.max(0L, ticks));
        trackTask(holder[0], context);
        return holder[0];
    }
    public BukkitTask timer(long intervalTicks, long maxTicks, Value callback) {
        if (callback == null || !callback.canExecute()) return null;
        long interval = Math.max(1L, intervalTicks);
        long maxRuns = maxTicks <= 0 ? Long.MAX_VALUE : Math.max(1L, (maxTicks + interval - 1L) / interval);
        SlotContext context = activeSlot.get();
        final long[] runs = {0L};
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            safeExecute(callback, context);
            if (++runs[0] >= maxRuns && task[0] != null) {
                task[0].cancel();
                untrackTask(task[0], context);
            }
        }, interval, interval);
        trackTask(task[0], context);
        return task[0];
    }
    private void safeExecute(Value callback, SlotContext context) {
        if (context != null) activeSlot.set(context);
        try { callback.execute(); }
        catch (Exception ex) { plugin.getLogger().warning("JS scheduled callback failed: " + ex.getMessage()); }
        finally { if (context != null) activeSlot.remove(); }
    }

    // ===== MOB ATTRIBUTES =====
    public boolean addMobAttribute(Entity entity, String stat, double amount, double durationSeconds, String key) {
        if (!(entity instanceof LivingEntity living) || stat == null || key == null || key.isBlank()) return false;
        try {
            String normalized = stat.toUpperCase().replaceFirst("^GENERIC_", "");
            Attribute selectedAttribute = Attribute.valueOf(normalized);
            AttributeInstance instance = living.getAttribute(selectedAttribute);
            if (instance == null) return false;

            // Paper 1.21.x uses NamespacedKey-based AttributeModifiers.
            String safeKey = ("mob_" + entity.getUniqueId().toString().replace("-", "") + "_" + key)
                    .toLowerCase().replaceAll("[^a-z0-9/._-]", "_");
            NamespacedKey modifierKey = new NamespacedKey(plugin, safeKey);
            instance.removeModifier(modifierKey);
            AttributeModifier modifier = new AttributeModifier(
                    modifierKey, amount, AttributeModifier.Operation.ADD_NUMBER,
                    org.bukkit.inventory.EquipmentSlotGroup.ANY);
            instance.addModifier(modifier);
            UUID entityId = living.getUniqueId();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Entity currentEntity = Bukkit.getEntity(entityId);
                if (!(currentEntity instanceof LivingEntity currentLiving)) return;
                AttributeInstance current = currentLiving.getAttribute(selectedAttribute);
                if (current != null) current.removeModifier(modifierKey);
            }, Math.max(1L, (long)(durationSeconds * 20D)));
            return true;
        } catch (Exception ex) { plugin.getLogger().warning("addMobAttribute: " + ex.getMessage()); return false; }
    }

    // ===== SCRIPT-FIRST PASSIVE HELPERS =====
    /** Adds a modifier owned by the currently executing equipment slot. */
    public void bindStat(Player player, String stat, double amount, String type, String key) {
        if (player == null || stat == null || key == null) return;
        ModifierType modifierType = parseModifierType(type);
        addStatInternal(player, stat, amount, key, modifierType);
    }

    /** Enables/disables a slot-scoped modifier according to a stat threshold. */
    public boolean conditionStat(Player player, String key, String stat, double amount,
                                 String compareStat, double threshold, String operator, String type) {
        if (player == null || key == null || stat == null || compareStat == null) return false;
        double current = getStat(player, compareStat);
        String op = operator == null ? "gte" : operator.toLowerCase();
        boolean enabled = switch (op) {
            case "gt" -> current > threshold;
            case "lt" -> current < threshold;
            case "lte" -> current <= threshold;
            case "eq" -> Math.abs(current - threshold) < 1.0E-6;
            case "neq" -> Math.abs(current - threshold) >= 1.0E-6;
            default -> current >= threshold;
        };
        return syncModifierInternal(player, key, enabled, stat, amount, parseModifierType(type));
    }

    private ModifierType parseModifierType(String type) {
        if (type == null) return ModifierType.RELATIVE;
        return switch (type.toLowerCase()) {
            case "flat" -> ModifierType.FLAT;
            case "multiplier", "additive_multiplier" -> ModifierType.ADDITIVE_MULTIPLIER;
            default -> ModifierType.RELATIVE;
        };
    }

    public double getMaxHp(Player player) {
        if (player == null) return 0D;
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        return attribute == null ? player.getHealth() : attribute.getValue();
    }

    public double getHealth(Player player) { return player == null ? 0D : player.getHealth(); }

    public void heal(Player player, double amount) {
        if (player == null || amount <= 0D || !player.isOnline()) return;
        double max = getMaxHp(player);
        player.setHealth(Math.min(max, player.getHealth() + amount));
    }

    // ===== VISUAL HELPERS =====
    public void particle(Location loc, String type, int count, double dx, double dy, double dz, double speed) {
        if (loc == null || loc.getWorld() == null || type == null) return;
        try { loc.getWorld().spawnParticle(Particle.valueOf(type.toUpperCase()), loc, Math.max(0, count), dx, dy, dz, speed); }
        catch (Exception ex) { plugin.getLogger().warning("Unknown particle: " + type); }
    }
    public void sound(Location loc, String sound, float volume, float pitch) {
        if (loc == null || loc.getWorld() == null || sound == null) return;
        try { loc.getWorld().playSound(loc, Sound.valueOf(sound.toUpperCase()), volume, pitch); }
        catch (Exception ex) { plugin.getLogger().warning("Unknown sound: " + sound); }
    }
    public void actionBar(Player player, String text) { if (player != null && text != null) player.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(text)); }

    // ===== CLEANUP =====
    public void clearAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            clearAll(p);
        }
        modifiers.clear();
        modifierDetails.clear();
        pendingStatUpdates.clear();
        pendingFullUpdates.clear();
        pendingStatRefresh.clear();
        statBatchDepth.clear();
        marks.clear();
        cooldowns.clear();
        for (Map<String, StackValue> map : stacks.values()) for (StackValue value : map.values()) if (value.task != null) value.task.cancel();
        stacks.clear();
        for (BukkitTask task : scheduledTasks) task.cancel();
        scheduledTasks.clear();
        slotTasks.clear();
    }

    public void clearAll(Player player) {
        if (player == null) {
            return;
        }

        UUID uuid = player.getUniqueId();
        statBatchDepth.remove(uuid);

        try {
            MMOPlayerData data = MMOPlayerData.get(player);

            Map<String, StatModifier> map = modifiers.remove(uuid);
            modifierDetails.remove(uuid);

            if (map != null) {

                for (StatModifier mod : map.values()) {

                    try {
                        mod.unregister(data);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }

            try {
                PlayerData pdata = PlayerData.get(player);

                if (pdata != null) {
                    pdata.getStats().updateStats();
                }

            } catch (Exception e) {
                e.printStackTrace();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        marks.remove(uuid);
        pendingStatUpdates.remove(uuid);
        pendingFullUpdates.remove(uuid);
        pendingStatRefresh.remove(uuid);
        slotKeys.remove(uuid);
        Map<String, java.util.Set<BukkitTask>> playerTasks = slotTasks.remove(uuid);
        if (playerTasks != null) for (java.util.Set<BukkitTask> tasks : playerTasks.values()) for (BukkitTask task : tasks) { task.cancel(); scheduledTasks.remove(task); }
        cooldowns.remove(uuid);
        Map<String, StackValue> stackMap = stacks.remove(uuid);
        if (stackMap != null) for (StackValue value : stackMap.values()) if (value.task != null) value.task.cancel();
    }
}
