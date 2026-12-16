function onTick(p, item) {

    var offhand =
        p.getInventory()
         .getItemInOffHand();

    var active =
        MMO.getId(offhand) === "NGUHANH_SWORD";

    // Vừa cầm vào
    if (active && !MMO.hasMark(p, "thienphat_active")) {

        MMO.setMark(
            p,
            "thienphat_active",
            true
        );

        MMO.addStat(
            p,
            "ATTACK_DAMAGE",
            35,
            "thienphat_atk"
        );
    }

    // Vừa bỏ ra
    if (!active
            && MMO.hasMark(
                p,
                "thienphat_active")) {

        MMO.setMark(
            p,
            "thienphat_active",
            false
        );

        MMO.removeStat(
            p,
            "thienphat_atk"
        );

        MMO.removeStat(
            p,
            "thienphat_phys"
        );
    }

    if (!active)
        return;

    var atk =
        MMO.getStat(
            p,
            "ATTACK_DAMAGE"
        );

    if (atk >= 250) {

        if (!MMO.hasBuff(
                p,
                "thienphat_phys")) {

            MMO.addStat(
                p,
                "PHYSICAL_DAMAGE",
                5,
                "thienphat_phys"
            );
        }

    } else {

        MMO.removeStat(
            p,
            "thienphat_phys"
        );
    }
}