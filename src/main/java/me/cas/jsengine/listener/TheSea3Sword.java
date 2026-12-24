package me.cas.jsengine.listener;

import me.cas.jsengine.JsEngine;
import me.cas.jsengine.bridge.MMOBridge;

import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TheSea3Sword implements Listener {

    private static final String ITEM_ID = "THESEA3_SWORD";

    private static final String DAMAGE_KEY = "thesea3_damage";
    private static final String CRIT_KEY = "thesea3_crit";

    private static final String PLAYER_ARMOR_KEY = "thesea3_armor_debuff";
    private static final String PLAYER_DAMAGE_KEY = "thesea3_attack_debuff";

    private static final long DEBUFF_DURATION = 100L; // 5 giây

    private final JsEngine plugin;
    private final MMOBridge mmo;

    private final Map<UUID, BukkitTask> playerDebuffs = new ConcurrentHashMap<>();

    private final Map<UUID, BukkitTask> mobDebuffs = new ConcurrentHashMap<>();

    private final NamespacedKey mobArmorKey;
    private final java.util.Set<UUID> applied = ConcurrentHashMap.newKeySet();

    public TheSea3Sword(JsEngine plugin, MMOBridge mmo) {
        this.plugin = plugin;
        this.mmo = mmo;
        this.mobArmorKey = new NamespacedKey(plugin, "thesea3_mob_armor");

        Bukkit.getPluginManager().registerEvents(this, plugin);

        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean holding = isHoldingSword(player);
                boolean was = applied.contains(player.getUniqueId());
                if (holding == was) continue;
                syncWeapon(player, holding);
            }
        }, 0L, 20L);
    }

    private void syncWeapon(Player player, boolean holding) {
        plugin.runStatBatch(player, () -> {
            mmo.syncFlat(player, DAMAGE_KEY, holding, "ATTACK_DAMAGE", 24);
            mmo.syncFlat(player, CRIT_KEY, holding, "CRITICAL_STRIKE_POWER", 30);
        });
        if (holding) applied.add(player.getUniqueId());
        else applied.remove(player.getUniqueId());
    }

    private void refreshWeapon(Player player) {
        boolean holding = isHoldingSword(player);
        if (holding != applied.contains(player.getUniqueId()))
            syncWeapon(player, holding);
    }

    @EventHandler
    public void onHeldItemChange(PlayerItemHeldEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> refreshWeapon(event.getPlayer()));
    }

    @EventHandler
    public void onSwapHandItems(PlayerSwapHandItemsEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> refreshWeapon(event.getPlayer()));
    }

    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> refreshWeapon(event.getPlayer()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        BukkitTask playerTask = playerDebuffs.remove(uuid);
        if (playerTask != null) playerTask.cancel();
        mmo.removeStat(player, PLAYER_ARMOR_KEY);
        mmo.removeStat(player, PLAYER_DAMAGE_KEY);
        mmo.removeStat(player, DAMAGE_KEY);
        mmo.removeStat(player, CRIT_KEY);
        applied.remove(uuid);
    }

    private boolean isHoldingSword(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        return ITEM_ID.equalsIgnoreCase(mmo.getId(item));
    }

    private void applyPlayerDebuff(Player target) {
        UUID uuid = target.getUniqueId();

        BukkitTask oldTask = playerDebuffs.remove(uuid);
        if (oldTask != null)
            oldTask.cancel();

        mmo.removeStat(target, PLAYER_ARMOR_KEY);
        mmo.removeStat(target, PLAYER_DAMAGE_KEY);

        mmo.syncRelative(
                target, PLAYER_ARMOR_KEY,
                true, "ARMOR", -15);

        mmo.syncRelative(
                target, PLAYER_DAMAGE_KEY,
                true, "ATTACK_DAMAGE", -10);

        BukkitTask task = Bukkit.getScheduler().runTaskLater(
                plugin,
                () -> {
                    mmo.removeStat(target, PLAYER_ARMOR_KEY);
                    mmo.removeStat(target, PLAYER_DAMAGE_KEY);
                    playerDebuffs.remove(uuid);
                },
                DEBUFF_DURATION);

        playerDebuffs.put(uuid, task);
    }

    private void applyMobDebuff(LivingEntity target) {
        UUID uuid = target.getUniqueId();

        BukkitTask oldTask = mobDebuffs.remove(uuid);
        if (oldTask != null) {
            oldTask.cancel();
        }

        removeMobArmor(target);

        AttributeInstance armor = target.getAttribute(Attribute.ARMOR);

        if (armor != null) {
            armor.removeModifier(mobArmorKey);
            armor.addModifier(new AttributeModifier(
                    mobArmorKey,
                    -0.15,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1,
                    EquipmentSlotGroup.ANY));
        }

        BukkitTask task = Bukkit.getScheduler().runTaskLater(
                plugin,
                () -> {
                    removeMobArmor(target);
                    mobDebuffs.remove(uuid);
                },
                DEBUFF_DURATION);

        mobDebuffs.put(uuid, task);
    }

    private void removeMobArmor(LivingEntity target) {
        AttributeInstance armor = target.getAttribute(Attribute.ARMOR);

        if (armor == null)
            return;

        armor.removeModifier(mobArmorKey);
    }

    private LivingEntity getAttacker(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();

        if (damager instanceof LivingEntity living) {
            return living;
        }

        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof LivingEntity living) {
            return living;
        }

        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target))
            return;

        LivingEntity attacker = getAttacker(event);
        if (attacker == null)
            return;

        if (!(attacker instanceof Player)
                && mobDebuffs.containsKey(attacker.getUniqueId())) {
            event.setDamage(event.getDamage() * 0.90);
        }

        if (!(attacker instanceof Player player))
            return;
        if (!isHoldingSword(player))
            return;

        if (target instanceof Player targetPlayer) {
            applyPlayerDebuff(targetPlayer);
        } else {
            applyMobDebuff(target);
        }

        if (player.getHealth() < player.getMaxHealth() * 0.5) {
            double originalDamage = event.getDamage();

            event.setDamage(originalDamage * 1.25);

            target.addPotionEffect(new PotionEffect(
                    PotionEffectType.WEAKNESS,
                    20,
                    1,
                    false,
                    true,
                    true));
        }
    }

}
