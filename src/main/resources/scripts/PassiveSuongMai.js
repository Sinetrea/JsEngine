// Sương Mai: chỉ kích hoạt khi trang bị ở tay phụ.
REQUIRE_SLOT = "off";
TICK_RATE = 10;

function onEquip(p, item) {
    MMO.bindStat(p, "MAX_HEALTH", 15, "relative", "sm_bonus_health");
}

function onTick(p, item) {
    // Max HP đạt 350 thì +5 ATTACK_SPEED.
    if (MMO.getMaxHp(p) >= 350) {
        MMO.syncRelative(p, "sm_attack_speed", true, "ATTACK_SPEED", 5);
    } else {
        MMO.syncRelative(p, "sm_attack_speed", false, "ATTACK_SPEED", 5);
    }
}

function onDamage(event, p, item) {
    var maxHp = MMO.getMaxHp(p);
    if (maxHp <= 0 || MMO.getHealth(p) / maxHp > 0.35) return;
    if (MMO.isOnCooldown(p, "sm_emergency_heal")) return;
    if (Math.random() > 0.25) return;

    MMO.setCooldown(p, "sm_emergency_heal", 8);
    MMO.heal(p, maxHp * 0.015);
}
