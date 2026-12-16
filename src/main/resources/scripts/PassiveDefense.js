// Khiên Vô Sở: chỉ kích hoạt khi trang bị ở tay phụ.
REQUIRE_SLOT = "off";
TICK_RATE = 10;

function onEquip(p, item) {
    // Engine tự gắn modifier với slot hiện tại và tự gỡ khi tháo item.
    MMO.bindStat(p, "DEFENSE", 15, "relative", "vsth_defense");
}

function onTick(p, item) {
    // DEFENSE >= 60 thì +15 DAMAGE_REDUCTION, thấp hơn thì tự tắt.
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
