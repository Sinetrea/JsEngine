package me.cas.jsengine;

import io.lumine.mythic.lib.api.item.NBTItem;
import me.cas.jsengine.bridge.MMOBridge;
import me.cas.jsengine.runtime.ScriptRuntime;
import me.cas.jsengine.model.CachedInventory;
import me.cas.jsengine.model.TickEntry;
import me.cas.jsengine.listener.Ocean;
import me.cas.jsengine.listener.TheSea3Sword;
import me.cas.jsengine.listener.SeraphicPassive;
import org.bukkit.Bukkit;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.LivingEntity;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.block.Action;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.graalvm.polyglot.*;
import io.lumine.mythic.lib.api.player.MMOPlayerData;
import io.lumine.mythic.lib.api.stat.modifier.StatModifier;
import io.lumine.mythic.lib.player.modifier.ModifierType;
import net.Indyuce.mmoitems.MMOItems;
import net.Indyuce.mmoitems.api.Type;
import net.Indyuce.mmoitems.api.item.mmoitem.MMOItem;
import net.Indyuce.mmoitems.api.player.PlayerData;
import net.Indyuce.mmoitems.api.player.PlayerStats;
import net.Indyuce.mmoitems.stat.data.DoubleData;
import net.Indyuce.mmoitems.stat.type.DoubleStat;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

import org.bukkit.event.entity.EntityPickupItemEvent;

import org.bukkit.event.player.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.entity.*;
import org.graalvm.polyglot.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.oracle.truffle.api.Truffle;

public class JsEngine extends JavaPlugin implements Listener {

    private final Map<String, ScriptRuntime> scripts = new ConcurrentHashMap<>();
    private NamespacedKey jsKey;
    private final MMOBridge mmo;
    private Engine polyglotEngine;

    public JsEngine() {
        this.mmo = new MMOBridge(this);
    }

    private final Map<UUID, Map<String, Boolean>> marks = new ConcurrentHashMap<>();
    private final Map<UUID, CachedInventory> inventoryCache = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> holdingCache = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> actionBarVisible = new ConcurrentHashMap<>();

    @Override
    public void onDisable() {

        mmo.clearAll();
        inventoryCache.clear();
        for (ScriptRuntime runtime : scripts.values()) {
            try {
                runtime.ctx.close();
            } catch (Exception e) {
                getLogger().warning("Không thể đóng JS context: " + e.getMessage());
            }
        }
        scripts.clear();
        if (polyglotEngine != null) {
            try {
                polyglotEngine.close();
            } catch (Exception ignored) {
            }
            polyglotEngine = null;
        }
    }

    public String test() {
        return "OK";
    }

    @Override
    public void onEnable() {

        createFolder();
        saveDefaultConfig();

        jsKey = new NamespacedKey(this, "js-skill");

        if (polyglotEngine == null) {
            polyglotEngine = Engine.newBuilder()
                    .option("engine.WarnInterpreterOnly", "true")
                    .build();
        }
        loadScripts();

        for (Player p : Bukkit.getOnlinePlayers()) {
            updateCache(p);
        }

        Bukkit.getPluginManager().registerEvents(this, this);

        // One-tick dispatcher; each script controls its own TICK_RATE.
        Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            private long tick;

            @Override
            public void run() {
                tick++;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    CachedInventory cache = inventoryCache.get(p.getUniqueId());
                    if (cache == null)
                        continue;
                    for (TickEntry entry : cache.tickEntries) {
                        ScriptRuntime runtime = scripts.get(entry.script);
                        if (runtime != null && !runtime.isDisabled() && tick % runtime.tickRate == 0L) {
                            callSlot(entry.script, "onTick", p, entry.slot, p, entry.item);
                        }
                    }
                }
            }
        }, 1L, 1L);

        // Lightweight safety net: compare live equipment to cached snapshots.
        // NBT parsing, cloning and script resolution only happen when a slot actually
        // changes.
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (hasEquipmentChanged(p))
                    updateCache(p);
            }
        }, 20L, 10L);

        // Keep existing passives active while their behavior is migrated to JS.
        new Ocean(this, mmo);
        new TheSea3Sword(this, mmo);
        new SeraphicPassive(this, mmo);
        // ===== RELOAD =====
        if (getCommand("jsreload") != null) {
            getCommand("jsreload").setExecutor((sender, cmd, label, args) -> {
                sender.sendMessage("§eReloading JS...");
                mmo.clearAll();
                inventoryCache.clear();
                reloadConfig();
                loadScripts();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    updateCache(p);
                }
                sender.sendMessage("§aDone! Loaded: " + scripts.size());
                return true;
            });
        }

        // ===== ADD SKILL (OPTIONAL) =====
        if (getCommand("jsadd") != null) {
            getCommand("jsadd").setExecutor((sender, cmd, label, args) -> {

                if (!(sender instanceof Player p))
                    return true;

                if (args.length == 0) {
                    p.sendMessage("§c/jsadd <script>");
                    return true;
                }

                ItemStack item = p.getInventory().getItemInMainHand();
                if (item == null || item.getType().isAir()) {
                    p.sendMessage("§cCầm item đi!");
                    return true;
                }

                String script = args[0].replace(".js", "").toUpperCase();

                if (!scripts.containsKey(script)) {
                    p.sendMessage("§cScript không tồn tại!");
                    return true;
                }

                ItemMeta meta = item.getItemMeta();
                meta.getPersistentDataContainer().set(jsKey, PersistentDataType.STRING, script);
                item.setItemMeta(meta);
                updateCache(p);

                p.sendMessage("§a✔ Đã gắn skill: " + script);
                return true;
            });
        }

        if (getCommand("jsadd") != null) {
            getCommand("jsadd").setTabCompleter((sender, command, alias, args) -> {
                if (args.length != 1)
                    return java.util.Collections.emptyList();
                String prefix = args[0].toUpperCase();
                return scripts.keySet().stream().filter(name -> name.startsWith(prefix)).sorted().toList();
            });
        }

        if (getCommand("jsinfo") != null)
            getCommand("jsinfo").setExecutor((sender, command, label, args) -> {
                if (!(sender instanceof Player p))
                    return true;
                CachedInventory c = inventoryCache.get(p.getUniqueId());
                p.sendMessage("§b[JsEngine] §fScripts đang gắn:");
                if (c != null) {
                    String[] names = { c.mainScript, c.offScript, c.helmetScript, c.chestScript, c.legsScript,
                            c.bootsScript };
                    String[] slots = { "Main hand", "Off hand", "Helmet", "Chest", "Legs", "Boots" };
                    for (int i = 0; i < names.length; i++)
                        if (names[i] != null)
                            p.sendMessage("§7- " + slots[i] + ": §a" + names[i]);
                }
                p.sendMessage("§7Loaded scripts: §f" + scripts.keySet());
                return true;
            });
        if (getCommand("jsdebug") != null)
            getCommand("jsdebug").setExecutor((sender, command, label, args) -> {
                if (!(sender instanceof Player p))
                    return true;
                p.sendMessage("§b[JsEngine] §fModifiers đang được engine quản lý:");
                Map<String, String> details = mmo.modifierDetails.get(p.getUniqueId());
                if (details == null || details.isEmpty())
                    p.sendMessage("§7Không có modifier nào.");
                else
                    for (Map.Entry<String, String> entry : details.entrySet())
                        p.sendMessage("§7- §e" + entry.getKey() + " §f" + entry.getValue());
                return true;
            });

        getLogger().info("JsEngine + ItemSkill enabled.");
    }

    private void rebuildTickEntries(CachedInventory cache) {
        cache.tickEntries.clear();

        addTickEntry(cache, cache.mainScript, cache.mainHand, "main");
        addTickEntry(cache, cache.offScript, cache.offHand, "off");
        addTickEntry(cache, cache.helmetScript, cache.helmet, "helmet");
        addTickEntry(cache, cache.chestScript, cache.chest, "chest");
        addTickEntry(cache, cache.legsScript, cache.legs, "legs");
        addTickEntry(cache, cache.bootsScript, cache.boots, "boots");
    }

    private void addTickEntry(
            CachedInventory cache,
            String script,
            ItemStack item,
            String slot) {

        if (script == null || item == null || item.getType().isAir())
            return;

        ScriptRuntime runtime = scripts.get(script);

        if (runtime == null)
            return;

        if (!runtime.cachedFunctions.containsKey("onTick"))
            return;

        cache.tickEntries.add(new TickEntry(script, item, slot));
    }
    // ================= SCRIPT =================

    private void createFolder() {
        File folder = new File(getDataFolder(), "scripts");
        if (!folder.exists())
            folder.mkdirs();
        for (String script : new String[] { "PassiveDefense.js", "PassiveSuongMai.js" }) {
            if (!new File(folder, script).exists()) {
                try {
                    saveResource("scripts/" + script, false);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    private void loadScripts() {
        for (ScriptRuntime rt : scripts.values()) {
            try {
                rt.ctx.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        scripts.clear();

        File folder = new File(getDataFolder(), "scripts");
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase().endsWith(".js"));

        if (files == null)
            return;

        for (File file : files) {
            String key = file.getName().replace(".js", "").toUpperCase();

            try {
                String code = Files.readString(file.toPath(), StandardCharsets.UTF_8);

                Context ctx = Context.newBuilder("js")
                        .engine(polyglotEngine)
                        .allowAllAccess(true)
                        .allowHostAccess(HostAccess.ALL)
                        .allowHostClassLookup(s -> true)
                        .option("js.nashorn-compat", "true")
                        .build();
                ctx.getBindings("js").putMember("print", (java.util.function.Consumer<Object>) message -> {
                    getLogger().info("[JS] " + message);
                });

                ctx.getBindings("js").putMember("log", (java.util.function.Consumer<Object>) message -> {
                    getLogger().info("[JS] " + message);
                });

                ctx.getBindings("js").putMember("Bukkit", Bukkit.class);
                ctx.getBindings("js").putMember("MMO", mmo);
                ctx.eval("js", code);

                scripts.put(key, new ScriptRuntime(ctx));

                getLogger().info("✔ Loaded: " + key);

            } catch (Exception e) {
                getLogger().warning("❌ Error: " + file.getName());
                e.printStackTrace();
            }
        }
    }

    private void call(String key, String fnName, Object... args) {
        ScriptRuntime rt = scripts.get(key);
        if (rt == null || rt.isDisabled())
            return;

        try {
            Value fn = rt.cachedFunctions.get(fnName);
            if (fn == null)
                return;
            fn.execute(args);
            rt.recordSuccess();
        } catch (Exception e) {
            if (rt.recordFailure()) {
                getLogger().severe("Script " + key + " bị tắt sau 5 lỗi liên tiếp. Lỗi gần nhất ở " + fnName + ": "
                        + e.getMessage());
            } else {
                getLogger().warning("JS error: " + key + "." + fnName + " (" + rt.getConsecutiveErrors() + "/5): "
                        + e.getMessage());
            }
        }
    }

    // ================= GET SCRIPT =================

    private String getItemScript(ItemStack item) {
        if (item == null || item.getType().isAir())
            return null;

        if (item.hasItemMeta()) {
            String tagged = item.getItemMeta().getPersistentDataContainer()
                    .get(jsKey, PersistentDataType.STRING);
            if (tagged != null && scripts.containsKey(tagged.toUpperCase()))
                return tagged.toUpperCase();
        }
        // config.yml: item-scripts.<MMOItems_ID>: <SCRIPT_NAME>
        String itemId = mmo.getId(item);
        if (itemId == null)
            return null;
        String mapped = getConfig().getString("item-scripts." + itemId);
        if (mapped == null || mapped.isBlank())
            return null;
        mapped = mapped.replace(".js", "").toUpperCase();
        return scripts.containsKey(mapped) ? mapped : null;
    }

    // ================= EVENTS =================

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent e) {
        Player attacker = null;
        if (e.getDamager() instanceof Player player)
            attacker = player;
        else if (e.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player player)
            attacker = player;
        if (attacker != null)
            executeCached(attacker, "onDamage", e);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        Bukkit.getScheduler().runTask(
                this,
                () -> updateCache(e.getPlayer()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        inventoryCache.remove(e.getPlayer().getUniqueId());
        mmo.clearAll(
                e.getPlayer());
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) {
            Bukkit.getScheduler().runTask(
                    this,
                    () -> updateCache(p));
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> updateCache(p));
    }

    @EventHandler
    public void onHeldItemChange(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> updateCache(p));
    }

    @EventHandler
    public void onSwapHandItems(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> updateCache(p));
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p) {
            Bukkit.getScheduler().runTask(this, () -> updateCache(p));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        updateCache(e.getPlayer());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player p) {
            Bukkit.getScheduler().runTask(this, () -> updateCache(p));
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p) {
            Bukkit.getScheduler().runTask(this, () -> updateCache(p));
        }
    }

    @EventHandler
    public void onTakeDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p))
            return;

        executeCached(
                p,
                "onTakeDamage",
                e);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();

        executeCached(
                p,
                "onDeath",
                e);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player player = e.getPlayer();
        CachedInventory cache = inventoryCache.get(player.getUniqueId());
        if (cache == null) {
            updateCache(player);
            cache = inventoryCache.get(player.getUniqueId());
        }
        if (cache == null)
            return;
        boolean offHand = e.getHand() == EquipmentSlot.OFF_HAND;
        String script = offHand ? cache.offScript : cache.mainScript;
        ItemStack item = offHand ? cache.offHand : cache.mainHand;
        if (script != null)
            callSlot(script, "onInteract", player, offHand ? "off" : "main", e, player, item);
    }

    @EventHandler
    public void onShoot(ProjectileLaunchEvent e) {
        ProjectileSource source = e.getEntity().getShooter();
        if (source instanceof Player p)
            executeCached(p, "onShoot", e);
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent e) {
        Projectile projectile = e.getEntity();
        ProjectileSource shooter = projectile.getShooter();
        if (shooter instanceof Player p)
            executeCached(p, "onProjectileHit", e);
    }

    @EventHandler
    public void onHeal(EntityRegainHealthEvent e) {
        if (e.getEntity() instanceof Player p)
            executeCached(p, "onHeal", e);
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer != null)
            executeCached(killer, "onKill", e);
    }

    private void executeCached(Player p, String event, Object eventObj) {

        CachedInventory cache = inventoryCache.get(
                p.getUniqueId());

        if (cache == null) {
            updateCache(p);
            cache = inventoryCache.get(p.getUniqueId());

            if (cache == null)
                return;
        }

        if (cache.mainScript != null)
            callSlot(cache.mainScript, event, p, "main", eventObj, p, cache.mainHand);

        if (cache.offScript != null)
            callSlot(cache.offScript, event, p, "off", eventObj, p, cache.offHand);

        if (cache.helmetScript != null)
            callSlot(cache.helmetScript, event, p, "helmet", eventObj, p, cache.helmet);

        if (cache.chestScript != null)
            callSlot(cache.chestScript, event, p, "chest", eventObj, p, cache.chest);

        if (cache.legsScript != null)
            callSlot(cache.legsScript, event, p, "legs", eventObj, p, cache.legs);

        if (cache.bootsScript != null)
            callSlot(cache.bootsScript, event, p, "boots", eventObj, p, cache.boots);
    }

    private ItemStack cloneItem(ItemStack item) {
        return item == null ? null : item.clone();
    }

    private boolean sameItem(ItemStack a, ItemStack b) {
        if (a == null || a.getType().isAir())
            return b == null || b.getType().isAir();
        if (b == null || b.getType().isAir())
            return false;
        return a.getAmount() == b.getAmount() && a.isSimilar(b);
    }

    private void callSlot(String script, String function, Player player, String slot, Object... args) {
        ScriptRuntime runtime = scripts.get(script);
        if (runtime == null)
            return;
        if (runtime.requireSlot != null && !runtime.requireSlot.equalsIgnoreCase(slot))
            return;
        mmo.beginSlot(player, slot);
        try {
            call(script, function, args);
        } finally {
            mmo.endSlot();
        }
    }

    private boolean hasEquipmentChanged(Player player) {
        CachedInventory cache = inventoryCache.get(player.getUniqueId());
        if (cache == null)
            return true;
        PlayerInventory inv = player.getInventory();
        return !sameItem(cache.mainHand, inv.getItemInMainHand())
                || !sameItem(cache.offHand, inv.getItemInOffHand())
                || !sameItem(cache.helmet, inv.getHelmet())
                || !sameItem(cache.chest, inv.getChestplate())
                || !sameItem(cache.legs, inv.getLeggings())
                || !sameItem(cache.boots, inv.getBoots());
    }

    private void updateCache(Player p) {
        CachedInventory existing = inventoryCache.get(p.getUniqueId());
        if (existing != null && !hasEquipmentChanged(p))
            return;
        CachedInventory cache = inventoryCache.computeIfAbsent(
                p.getUniqueId(),
                k -> new CachedInventory());

        PlayerInventory inv = p.getInventory();

        String oldMainScript = cache.mainScript;
        String oldOffScript = cache.offScript;
        String oldHelmetScript = cache.helmetScript;
        String oldChestScript = cache.chestScript;
        String oldLegsScript = cache.legsScript;
        String oldBootsScript = cache.bootsScript;

        ItemStack oldMain = cache.mainHand;
        ItemStack oldOff = cache.offHand;
        ItemStack oldHelmet = cache.helmet;
        ItemStack oldChest = cache.chest;
        ItemStack oldLegs = cache.legs;
        ItemStack oldBoots = cache.boots;

        cache.mainHand = cloneItem(inv.getItemInMainHand());
        cache.offHand = cloneItem(inv.getItemInOffHand());
        cache.helmet = cloneItem(inv.getHelmet());
        cache.chest = cloneItem(inv.getChestplate());
        cache.legs = cloneItem(inv.getLeggings());
        cache.boots = cloneItem(inv.getBoots());

        cache.mainScript = getItemScript(cache.mainHand);
        cache.offScript = getItemScript(cache.offHand);
        cache.helmetScript = getItemScript(cache.helmet);
        cache.chestScript = getItemScript(cache.chest);
        cache.legsScript = getItemScript(cache.legs);
        cache.bootsScript = getItemScript(cache.boots);

        rebuildTickEntries(cache);

        if (!Objects.equals(oldMainScript, cache.mainScript) || !sameItem(oldMain, cache.mainHand)) {
            if (oldMainScript != null) {
                callSlot(oldMainScript, "onUnequip", p, "main", p, oldMain);
                mmo.clearSlotModifiers(p, "main");
            }
            if (cache.mainScript != null)
                callSlot(cache.mainScript, "onEquip", p, "main", p, cache.mainHand);
        }

        if (!Objects.equals(oldOffScript, cache.offScript) || !sameItem(oldOff, cache.offHand)) {
            if (oldOffScript != null) {
                callSlot(oldOffScript, "onUnequip", p, "off", p, oldOff);
                mmo.clearSlotModifiers(p, "off");
            }
            if (cache.offScript != null)
                callSlot(cache.offScript, "onEquip", p, "off", p, cache.offHand);
        }

        if (!Objects.equals(oldHelmetScript, cache.helmetScript) || !sameItem(oldHelmet, cache.helmet)) {
            if (oldHelmetScript != null) {
                callSlot(oldHelmetScript, "onUnequip", p, "helmet", p, oldHelmet);
                mmo.clearSlotModifiers(p, "helmet");
            }
            if (cache.helmetScript != null)
                callSlot(cache.helmetScript, "onEquip", p, "helmet", p, cache.helmet);
        }
        if (!Objects.equals(oldChestScript, cache.chestScript) || !sameItem(oldChest, cache.chest)) {
            if (oldChestScript != null) {
                callSlot(oldChestScript, "onUnequip", p, "chest", p, oldChest);
                mmo.clearSlotModifiers(p, "chest");
            }
            if (cache.chestScript != null)
                callSlot(cache.chestScript, "onEquip", p, "chest", p, cache.chest);
        }
        if (!Objects.equals(oldLegsScript, cache.legsScript) || !sameItem(oldLegs, cache.legs)) {
            if (oldLegsScript != null) {
                callSlot(oldLegsScript, "onUnequip", p, "legs", p, oldLegs);
                mmo.clearSlotModifiers(p, "legs");
            }
            if (cache.legsScript != null)
                callSlot(cache.legsScript, "onEquip", p, "legs", p, cache.legs);
        }
        if (!Objects.equals(oldBootsScript, cache.bootsScript) || !sameItem(oldBoots, cache.boots)) {
            if (oldBootsScript != null) {
                callSlot(oldBootsScript, "onUnequip", p, "boots", p, oldBoots);
                mmo.clearSlotModifiers(p, "boots");
            }
            if (cache.bootsScript != null)
                callSlot(cache.bootsScript, "onEquip", p, "boots", p, cache.boots);
        }
    }

}