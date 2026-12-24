package me.cas.jsengine.listener;

import me.cas.jsengine.JsEngine;
import me.cas.jsengine.bridge.MMOBridge;

import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Ocean implements Listener {

    private final JsEngine plugin;
    private final MMOBridge mmo;

    private static final String ITEM_ID = "THE_OCEAN";

    private static final long AURA_DURATION = 30000L;
    private static final long PROTECTION_DURATION = 10000L;

    private final Map<UUID, Boolean> holdingCache = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> stacks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> auraExpire = new ConcurrentHashMap<>();

    private final Map<UUID, Long> protectionTime = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> protectionReady = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> applied = new ConcurrentHashMap<>();
    private final Map<UUID, Long> refreshTokens = new ConcurrentHashMap<>();

    public Ocean(JsEngine plugin, MMOBridge mmo) {
        this.plugin = plugin;
        this.mmo = mmo;

        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            updateHoldingCache(player);
            refresh(player);
        }
        startScheduler();
    }

    private void updateHoldingCache(Player player) {
        if (player == null || !player.isOnline())
            return;

        boolean holding = ITEM_ID.equals(
                mmo.getId(player.getInventory().getItemInOffHand()));
        holdingCache.put(player.getUniqueId(), holding);
    }

    private void refresh(Player p) {
        boolean holding = isHolding(p);
        boolean was = Boolean.TRUE.equals(applied.get(p.getUniqueId()));
        if (holding == was)
            return;
        syncStats(p, holding);
    }

    private void syncStats(Player p, boolean holding) {
        plugin.runStatBatch(p, () -> {
            mmo.syncRelative(p, "ocean_atk", holding, "ATTACK_DAMAGE", 16);
            mmo.syncRelative(p, "ocean_crit", holding, "CRITICAL_STRIKE_CHANCE", 12);
        });
        if (holding) applied.put(p.getUniqueId(), true);
        else applied.remove(p.getUniqueId());
    }

    private void markPending(Player p) {
        UUID uuid = p.getUniqueId();
        long token = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        refreshTokens.put(uuid, token);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!refreshTokens.remove(uuid, token) || !p.isOnline()) return;
            updateHoldingCache(p);
            refresh(p);
        });
    }

    private boolean isHolding(Player player) {
        UUID uuid = player.getUniqueId();
        Boolean cached = holdingCache.get(uuid);
        if (cached != null) return cached;
        updateHoldingCache(player);
        return holdingCache.getOrDefault(uuid, false);
    }

    private int getStacks(Player p) {
        return stacks.getOrDefault(p.getUniqueId(), 0);
    }

    private void clearAura(Player p) {
        UUID uuid = p.getUniqueId();
        stacks.remove(uuid);
        auraExpire.remove(uuid);
    }

    private void addStack(Player p) {
        UUID uuid = p.getUniqueId();

        int stack = Math.min(4, getStacks(p) + 1);

        stacks.put(uuid, stack);
        auraExpire.put(uuid, System.currentTimeMillis() + AURA_DURATION);
    }

    private void startScheduler() {
        Bukkit.getScheduler().runTaskTimer(
                plugin,
                () -> {
                    long now = System.currentTimeMillis();

                    for (Player p : Bukkit.getOnlinePlayers()) {
                        UUID uuid = p.getUniqueId();

                        boolean holding = isHolding(p);

                        if (!holding) {
                            clearAura(p);
                        } else {
                            Long expire = auraExpire.get(uuid);
                            if (expire != null && now >= expire) {
                                clearAura(p);
                            }
                        }

                        Long protectionExpire = protectionTime.get(uuid);
                        if (protectionExpire != null && now >= protectionExpire) {
                            protectionTime.remove(uuid);
                        }

                        if (p.getHealth() > p.getMaxHealth() * 0.3) {
                            protectionReady.put(uuid, true);
                        }
                    }
                },
                20L,
                20L);
    }

    // Hào Quang Đại Dương
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {

        if (!(e.getDamager() instanceof Player p))
            return;
        if (!isHolding(p))
            return;

        int stack = getStacks(p);

        if (stack > 0) {
            e.setDamage(e.getDamage() * (1 + stack * 0.06));
        }

        addStack(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTakeDamage(EntityDamageEvent e) {

        if (!(e.getEntity() instanceof Player p))
            return;
        if (!isHolding(p))
            return;

        UUID uuid = p.getUniqueId();
        long now = System.currentTimeMillis();

        Long activeUntil = protectionTime.get(uuid);

        if (activeUntil != null && now < activeUntil) {
            e.setDamage(e.getDamage() * 0.5);
            return;
        }

        double hpAfter = p.getHealth() - e.getFinalDamage();

        if (hpAfter >= p.getMaxHealth() * 0.3)
            return;

        if (!protectionReady.getOrDefault(uuid, true))
            return;

        protectionReady.put(uuid, false);
        protectionTime.put(uuid, now + PROTECTION_DURATION);

        p.sendMessage("§b✦ Biển Bảo Vệ §7→ §eSức Mạnh Biển Sâu!");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            markPending(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            markPending(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            markPending(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        markPending(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHeldItemChange(PlayerItemHeldEvent event) {
        markPending(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent event) {
        markPending(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            markPending(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        markPending(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        markPending(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID uuid = p.getUniqueId();

        clearAura(p);

        protectionTime.remove(uuid);
        protectionReady.remove(uuid);
        holdingCache.remove(uuid);
        applied.remove(uuid);
        refreshTokens.remove(uuid);

        mmo.removeStat(p, "ocean_atk");
        mmo.removeStat(p, "ocean_crit");
    }
}
