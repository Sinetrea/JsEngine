package me.cas.jsengine.listener;

import me.cas.jsengine.JsEngine;
import me.cas.jsengine.bridge.MMOBridge;

import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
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

    public Ocean(JsEngine plugin, MMOBridge mmo) {
        this.plugin = plugin;
        this.mmo = mmo;

        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            updateHoldingCache(player);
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

    private void scheduleHoldingCacheUpdate(Player player) {
        if (player == null)
            return;

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                updateHoldingCache(player);
            }
        });
    }

    private boolean isHolding(Player player) {
        UUID uuid = player.getUniqueId();
        Boolean cached = holdingCache.get(uuid);

        if (cached != null)
            return cached;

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

                        // +16% Công kích
                        mmo.syncRelative(
                                p, "ocean_atk", holding,
                                "ATTACK_DAMAGE", 16);

                        // +12% Tỉ lệ bạo kích
                        mmo.syncRelative(
                                p, "ocean_crit", holding,
                                "CRITICAL_STRIKE_CHANCE", 12);

                        // Bỏ vật phẩm thì xóa tầng
                        if (!holding) {
                            clearAura(p);
                        } else {
                            Long expire = auraExpire.get(uuid);
                            if (expire != null && now >= expire) {
                                clearAura(p);
                            }
                        }

                        // Biển Bảo Vệ hết hạn
                        Long protectionExpire = protectionTime.get(uuid);
                        if (protectionExpire != null && now >= protectionExpire) {
                            protectionTime.remove(uuid);
                        }

                        // Hồi khả năng kích hoạt khi HP trên 30%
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

        // Mỗi tầng tăng 6% sát thương
        if (stack > 0) {
            e.setDamage(e.getDamage() * (1 + stack * 0.06));
        }

        // Gây sát thương xong mới tích tầng
        addStack(p);
    }

    // Biển Bảo Vệ
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTakeDamage(EntityDamageEvent e) {

        if (!(e.getEntity() instanceof Player p))
            return;
        if (!isHolding(p))
            return;

        UUID uuid = p.getUniqueId();
        long now = System.currentTimeMillis();

        Long activeUntil = protectionTime.get(uuid);

        // Đang được bảo vệ: giảm trực tiếp 50% sát thương
        if (activeUntil != null && now < activeUntil) {
            e.setDamage(e.getDamage() * 0.5);
            return;
        }

        // HP dự kiến sau khi nhận sát thương
        double hpAfter = p.getHealth() - e.getFinalDamage();

        if (hpAfter >= p.getMaxHealth() * 0.3)
            return;

        // Chỉ kích hoạt một lần mỗi đợt HP thấp
        if (!protectionReady.getOrDefault(uuid, true))
            return;

        protectionReady.put(uuid, false);
        protectionTime.put(uuid, now + PROTECTION_DURATION);

        // Đòn đánh kích hoạt vẫn nhận sát thương bình thường.
        // Những đòn tiếp theo mới được giảm 50%.
        p.sendMessage("§b✦ Biển Bảo Vệ §7→ §eSức Mạnh Biển Sâu!");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            scheduleHoldingCacheUpdate(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            scheduleHoldingCacheUpdate(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            scheduleHoldingCacheUpdate(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        scheduleHoldingCacheUpdate(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent event) {
        scheduleHoldingCacheUpdate(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            scheduleHoldingCacheUpdate(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        scheduleHoldingCacheUpdate(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        scheduleHoldingCacheUpdate(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        Player p = e.getPlayer();
        UUID uuid = p.getUniqueId();

        clearAura(p);

        protectionTime.remove(uuid);
        protectionReady.remove(uuid);
        holdingCache.remove(uuid);

        mmo.removeStat(p, "ocean_atk");
        mmo.removeStat(p, "ocean_crit");
    }
}
