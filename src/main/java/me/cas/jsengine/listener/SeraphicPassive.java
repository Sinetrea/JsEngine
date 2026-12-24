package me.cas.jsengine.listener;

import me.cas.jsengine.JsEngine;
import me.cas.jsengine.bridge.MMOBridge;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class SeraphicPassive implements Listener {

    // MMOItems ID của Items
    private static final String ITEM_ID = "MANH274";

    private static final String HIGH_HP_DAMAGE_KEY = "seraphic_high_hp_damage";
    private static final String HIGH_HP_SPEED_KEY = "seraphic_high_hp_speed";

    // Second Ascension
    private static final long REVIVE_COOLDOWN_MS = 240_000L;
    private static final long REVIVE_IMMUNITY_MS = 2_000L;
    private static final double REVIVE_HEALTH = 0.30;

    // Halo of Phases
    private static final double HIGH_HP_THRESHOLD = 0.70;
    private static final double HIGH_HP_DAMAGE_BONUS = 10.0;
    private static final double HIGH_HP_SPEED_BONUS = 7.5;
    private static final double LOW_HP_THRESHOLD = 0.30;
    private static final double LOW_HP_DAMAGE_REDUCTION = 0.15;
    private static final double LOW_HP_HEAL_PER_SECOND = 0.05;
    private static final int LOW_HP_HEAL_SECONDS = 4;
    private static final long LOW_HP_HEAL_COOLDOWN_MS = 30_000L;
    private static final int PASSIVE_CHECK_INTERVAL = 10;

    // Lumen Mark
    private static final int MARK_MAX_STACKS = 10;
    private static final long MARK_DURATION_MS = 5_000L;
    private static final double MARK_DAMAGE_TAKEN_PER_STACK = 0.015;
    private static final double MARK_KILL_HEAL = 0.05;

    // Seraphic Judgment
    private static final int JUDGMENT_REQUIRED_STACKS = 5;
    private static final long JUDGMENT_COOLDOWN_MS = 25_000L;
    private static final double JUDGMENT_ADDITIONAL_BASE_DAMAGE = 1.25;
    private static final double JUDGMENT_DAMAGE_PER_STACK = 0.075;
    private static final double JUDGMENT_MAX_STACK_BONUS = 0.75;
    private static final double JUDGMENT_DAMAGE_PER_HP_LOST_PERCENT = 0.0025;
    private static final double JUDGMENT_MAX_HP_LOST_BONUS = 0.25;
    private static final double JUDGMENT_KILL_HEAL = 0.08;
    private static final double JUDGMENT_COOLDOWN_REDUCTION_ON_KILL = 0.30;
    private static final double JUDGMENT_DAMAGE_REDUCTION = 0.075;
    private static final long JUDGMENT_DAMAGE_REDUCTION_MS = 3_000L;

    private final JsEngine plugin;
    private final MMOBridge mmo;

    private final Map<UUID, Long> reviveCooldownUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> reviveImmunityUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lowHpHealCooldownUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> judgmentCooldownUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> judgmentDamageReductionUntil = new ConcurrentHashMap<>();
    private final Map<UUID, MarkData> marks = new ConcurrentHashMap<>();
    private final Map<UUID, PendingJudgment> pendingJudgments = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> regenTasks = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> highHpApplied = ConcurrentHashMap.newKeySet();

    private static final class MarkData {
        private final UUID owner;
        private final int stacks;
        private final long expireAt;

        private MarkData(UUID owner, int stacks, long expireAt) {
            this.owner = owner;
            this.stacks = stacks;
            this.expireAt = expireAt;
        }
    }

    private static final class PendingJudgment {
        private final UUID owner;

        private PendingJudgment(UUID owner) {
            this.owner = owner;
        }
    }

    public SeraphicPassive(JsEngine plugin, MMOBridge mmo) {
        this.plugin = plugin;
        this.mmo = mmo;
        Bukkit.getPluginManager().registerEvents(this, plugin);

        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean highHp = isHolding(player)
                        && player.getHealth() > player.getMaxHealth() * HIGH_HP_THRESHOLD;
                boolean was = highHpApplied.contains(player.getUniqueId());
                if (highHp != was) syncHighHp(player, highHp);
            }

            long now = System.currentTimeMillis();
            marks.entrySet().removeIf(entry -> now >= entry.getValue().expireAt);
            judgmentDamageReductionUntil.entrySet().removeIf(entry -> now >= entry.getValue());
        }, 0L, PASSIVE_CHECK_INTERVAL);
    }

    private void syncHighHp(Player player, boolean highHp) {
        plugin.runStatBatch(player, () -> {
            mmo.syncRelative(player, HIGH_HP_DAMAGE_KEY, highHp,
                    "ATTACK_DAMAGE", HIGH_HP_DAMAGE_BONUS);
            mmo.syncRelative(player, HIGH_HP_SPEED_KEY, highHp,
                    "ATTACK_SPEED", HIGH_HP_SPEED_BONUS);
        });
        if (highHp) highHpApplied.add(player.getUniqueId());
        else highHpApplied.remove(player.getUniqueId());
    }

    private void refreshHighHp(Player player) {
        boolean highHp = isHolding(player)
                && player.getHealth() > player.getMaxHealth() * HIGH_HP_THRESHOLD;
        if (highHp != highHpApplied.contains(player.getUniqueId()))
            syncHighHp(player, highHp);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> refreshHighHp(event.getPlayer()));
    }

    @EventHandler
    public void onHeldItemChange(PlayerItemHeldEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> refreshHighHp(event.getPlayer()));
    }

    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> refreshHighHp(event.getPlayer()));
    }


    private boolean isHolding(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        return item != null && !item.getType().isAir()
                && ITEM_ID.equalsIgnoreCase(mmo.getId(item));
    }

    private LivingEntity getAttacker(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof LivingEntity living)
            return living;
        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof LivingEntity living)
            return living;
        return null;
    }

    private MarkData getActiveMark(LivingEntity target) {
        MarkData mark = marks.get(target.getUniqueId());
        if (mark == null)
            return null;
        if (System.currentTimeMillis() >= mark.expireAt) {
            marks.remove(target.getUniqueId(), mark);
            return null;
        }
        return mark;
    }

    private void applyMark(Player owner, LivingEntity target, int oldStacks) {
        int nextStacks = Math.min(MARK_MAX_STACKS, oldStacks + 1);
        marks.put(target.getUniqueId(), new MarkData(
                owner.getUniqueId(), nextStacks,
                System.currentTimeMillis() + MARK_DURATION_MS));
        owner.sendActionBar(Component.text("✦ Lumen Mark: " + nextStacks + "/" + MARK_MAX_STACKS));
    }

    private boolean tryRevive(Player player, EntityDamageEvent event) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now < reviveCooldownUntil.getOrDefault(id, 0L))
            return false;

        double lethalDamage = event.getFinalDamage();
        if (lethalDamage < player.getHealth() + player.getAbsorptionAmount())
            return false;

        event.setCancelled(true);
        reviveCooldownUntil.put(id, now + REVIVE_COOLDOWN_MS);
        reviveImmunityUntil.put(id, now + REVIVE_IMMUNITY_MS);

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || player.isDead())
                return;
            player.setAbsorptionAmount(0.0);
            player.setHealth(Math.min(player.getMaxHealth(), player.getMaxHealth() * REVIVE_HEALTH));
            clearDebuffs(player);
            player.sendTitle("§b✦ SECOND ASCENSION", "§fThứ Nguyên Tái Sinh", 5, 35, 10);
            player.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.2f);
            player.getWorld().spawnParticle(Particle.END_ROD,
                    player.getLocation().add(0, 1, 0), 45, 0.6, 0.8, 0.6, 0.15);
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Long until = reviveImmunityUntil.get(id);
            if (until != null && until <= System.currentTimeMillis())
                reviveImmunityUntil.remove(id);
        }, 40L);
        return true;
    }

    private void clearDebuffs(Player player) {
        Set<String> harmful = Set.of(
                "POISON", "WITHER", "WEAKNESS", "SLOWNESS", "BLINDNESS", "HUNGER",
                "NAUSEA", "LEVITATION", "DARKNESS", "MINING_FATIGUE", "UNLUCK");
        for (PotionEffect effect : player.getActivePotionEffects()) {
            if (harmful.contains(effect.getType().getKey().getKey().toUpperCase())) {
                player.removePotionEffect(effect.getType());
            }
        }
    }

    private void startLowHpRegen(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now < lowHpHealCooldownUntil.getOrDefault(id, 0L) || regenTasks.containsKey(id))
            return;

        lowHpHealCooldownUntil.put(id, now + LOW_HP_HEAL_COOLDOWN_MS);
        final int[] elapsed = { 0 };
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline() || player.isDead() || !isHolding(player)
                    || elapsed[0] >= LOW_HP_HEAL_SECONDS) {
                BukkitTask current = regenTasks.remove(id);
                if (current != null)
                    current.cancel();
                return;
            }
            double heal = player.getMaxHealth() * LOW_HP_HEAL_PER_SECOND;
            player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + heal));
            elapsed[0]++;
            player.sendActionBar(Component.text("§aHalo of Phases §7· §f+"
                    + String.format(java.util.Locale.US, "%.1f", heal) + " HP"));
        }, 20L, 20L);
        regenTasks.put(id, task);
    }

    private double getJudgmentMultiplier(LivingEntity target, int stacks) {
        double stackBonus = Math.min(JUDGMENT_MAX_STACK_BONUS,
                stacks * JUDGMENT_DAMAGE_PER_STACK);
        double hpLostPercent = 0.0;
        if (target.getMaxHealth() > 0.0) {
            hpLostPercent = Math.max(0.0, Math.min(100.0,
                    (1.0 - target.getHealth() / target.getMaxHealth()) * 100.0));
        }
        double hpBonus = Math.min(JUDGMENT_MAX_HP_LOST_BONUS,
                hpLostPercent * JUDGMENT_DAMAGE_PER_HP_LOST_PERCENT);

        return 1.0 + JUDGMENT_ADDITIONAL_BASE_DAMAGE + stackBonus + hpBonus;
    }

    private void activateJudgment(Player player, LivingEntity target,
            EntityDamageEvent event, int stacks) {
        UUID playerId = player.getUniqueId();
        UUID targetId = target.getUniqueId();
        long now = System.currentTimeMillis();

        double judgmentMultiplier = getJudgmentMultiplier(target, stacks);
        event.setDamage(event.getDamage() * judgmentMultiplier);

        marks.remove(targetId);
        applyMark(player, target, 0);

        judgmentCooldownUntil.put(playerId, now + JUDGMENT_COOLDOWN_MS);
        judgmentDamageReductionUntil.put(playerId, now + JUDGMENT_DAMAGE_REDUCTION_MS);

        player.sendActionBar(Component.text("§b✦ SERAPHIC JUDGMENT §f— §e" + stacks + " tầng"));
        player.showTitle(Title.title(
                Component.text("§b✦ SERAPHIC JUDGMENT"),
                Component.text("§fPhán Xét Lục Thiên"),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(900), Duration.ofMillis(250))));
        player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.4f);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.6f);
        player.getWorld().spawnParticle(Particle.END_ROD,
                target.getLocation().add(0, 1, 0), 55, 0.7, 0.8, 0.7, 0.08);
        player.getWorld().spawnParticle(Particle.FLASH, target.getLocation().add(0, 1, 0), 1);

        double healthPool = target.getHealth();
        if (target instanceof Player targetPlayer)
            healthPool += targetPlayer.getAbsorptionAmount();
        if (event.getFinalDamage() >= healthPool) {
            PendingJudgment pending = new PendingJudgment(playerId);
            pendingJudgments.put(targetId, pending);
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> pendingJudgments.remove(targetId, pending), 1L);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target))
            return;

        if (target instanceof Player victim) {
            UUID victimId = victim.getUniqueId();
            long now = System.currentTimeMillis();

            Long immuneUntil = reviveImmunityUntil.get(victimId);
            if (immuneUntil != null) {
                if (now < immuneUntil) {
                    event.setCancelled(true);
                    return;
                }
                reviveImmunityUntil.remove(victimId);
            }

            if (isHolding(victim) && tryRevive(victim, event))
                return;

            if (isHolding(victim)
                    && victim.getHealth() <= victim.getMaxHealth() * LOW_HP_THRESHOLD) {
                event.setDamage(event.getDamage() * (1.0 - LOW_HP_DAMAGE_REDUCTION));
            }

            if (isHolding(victim)
                    && victim.getHealth() - event.getFinalDamage() <= victim.getMaxHealth() * LOW_HP_THRESHOLD) {
                startLowHpRegen(victim);
            }

            Long judgmentDrUntil = judgmentDamageReductionUntil.get(victimId);
            if (judgmentDrUntil != null && now < judgmentDrUntil) {
                event.setDamage(event.getDamage() * (1.0 - JUDGMENT_DAMAGE_REDUCTION));
            }
        }

        MarkData activeMark = getActiveMark(target);
        int activeStacks = activeMark == null ? 0 : activeMark.stacks;

        if (activeStacks > 0) {
            event.setDamage(event.getDamage()
                    * (1.0 + MARK_DAMAGE_TAKEN_PER_STACK * activeStacks));
        }

        if (!(event instanceof EntityDamageByEntityEvent damageEvent))
            return;
        LivingEntity attacker = getAttacker(damageEvent);
        if (!(attacker instanceof Player player) || !isHolding(player))
            return;

        UUID playerId = player.getUniqueId();
        UUID targetId = target.getUniqueId();
        long now = System.currentTimeMillis();

        int ownStacks = activeMark != null && activeMark.owner.equals(playerId)
                ? activeMark.stacks
                : 0;

        boolean judgmentReady = ownStacks >= JUDGMENT_REQUIRED_STACKS
                && now >= judgmentCooldownUntil.getOrDefault(playerId, 0L);

        if (judgmentReady) {
            activateJudgment(player, target, event, ownStacks);
            return;
        }

        applyMark(player, target, ownStacks);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        UUID targetId = event.getEntity().getUniqueId();
        MarkData mark = marks.remove(targetId);
        PendingJudgment judgment = pendingJudgments.remove(targetId);

        if (judgment != null) {
            Player owner = Bukkit.getPlayer(judgment.owner);
            if (owner != null && owner.isOnline() && !owner.isDead()) {
                double heal = owner.getMaxHealth() * JUDGMENT_KILL_HEAL;
                owner.setHealth(Math.min(owner.getMaxHealth(), owner.getHealth() + heal));
                long now = System.currentTimeMillis();
                long cooldownUntil = judgmentCooldownUntil.getOrDefault(judgment.owner, now);
                long remaining = Math.max(0L, cooldownUntil - now);
                judgmentCooldownUntil.put(judgment.owner,
                        now + Math.round(remaining * (1.0 - JUDGMENT_COOLDOWN_REDUCTION_ON_KILL)));
                owner.sendActionBar(Component.text("§aJudgment kết liễu! +8% HP · giảm 30% hồi chiêu"));
                owner.playSound(owner.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.8f);
            }
            return;
        }

        if (mark != null && System.currentTimeMillis() < mark.expireAt) {
            Player owner = Bukkit.getPlayer(mark.owner);
            if (owner != null && owner.isOnline() && !owner.isDead()) {
                double heal = owner.getMaxHealth() * MARK_KILL_HEAL;
                owner.setHealth(Math.min(owner.getMaxHealth(), owner.getHealth() + heal));
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        mmo.removeStat(player, HIGH_HP_DAMAGE_KEY);
        mmo.removeStat(player, HIGH_HP_SPEED_KEY);
        highHpApplied.remove(id);
        reviveImmunityUntil.remove(id);
        judgmentDamageReductionUntil.remove(id);
        BukkitTask task = regenTasks.remove(id);
        if (task != null)
            task.cancel();
    }
}
