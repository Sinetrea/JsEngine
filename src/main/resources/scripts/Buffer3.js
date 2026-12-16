function onTick(p, item) {

    var offhand =
        p.getInventory()
         .getItemInOffHand();

    var active =
        MMO.getId(offhand) === "SUONGMAI";

    // Vừa cầm vào
    if (active && !MMO.hasMark(p, "sm_active")) {

        MMO.setMark(
            p,
            "sm_active",
            true
        );

        // +15% Max HP
        MMO.addStat(
            p,
            "MAX_HEALTH",
            15,
            "sm_hp"
        );
    }

    // Vừa bỏ ra
    if (!active
            && MMO.hasMark(
                p,
                "sm_active")) {

        MMO.setMark(
            p,
            "sm_active",
            false
        );

        MMO.removeStat(
            p,
            "sm_hp"
        );

        MMO.removeStat(
            p,
            "sm_as"
        );
    }

    if (!active)
        return;

    // Check Max HP Minecraft
    var maxHp =
        p.getAttribute(
            org.bukkit.attribute.Attribute.GENERIC_MAX_HEALTH
        ).getValue();

    // Nếu Max HP >= 350
    if (maxHp >= 350) {

        if (!MMO.hasBuff(
                p,
                "sm_as")) {

            MMO.addStat(
                p,
                "ATTACK_SPEED",
                5,
                "sm_as"
            );
        }

    } else {

        MMO.removeStat(
            p,
            "sm_as"
        );
    }
}

function onDamage(e, p, item) {

    var offhand =
        p.getInventory()
         .getItemInOffHand();

    if (MMO.getId(offhand) !== "SUONGMAI")
        return;

    var maxHp =
        p.getAttribute(
            org.bukkit.attribute.Attribute.GENERIC_MAX_HEALTH
        ).getValue();

    var currentHp =
        p.getHealth();

    // Chỉ kích khi dưới 35%
    if (currentHp / maxHp > 0.35)
        return;

    // 25% tỉ lệ
    if (Math.random() > 0.25)
        return;

    var heal =
        maxHp * 0.015;

    p.setHealth(
        Math.min(
            maxHp,
            currentHp + heal
        )
    );
}