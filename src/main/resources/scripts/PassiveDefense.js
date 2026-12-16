REQUIRE_SLOT = "off";
TICK_RATE = 10;

function onEquip(p, item) {
    MMO.bindStat(p, "DEFENSE", 15, "relative", "vsth_defense");
}

function onTick(p, item) {
    MMO.conditionStat(
        p,
        "vsth_damage_reduction",
        "DAMAGE_REDUCTION",
        15,
        "DEFENSE",
        60,
        "gte",
        "relative"
    );
}
