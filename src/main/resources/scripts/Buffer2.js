function onTick(p, item) {

    var offhand =
        p.getInventory()
         .getItemInOffHand();

    var active =
        MMO.getId(offhand) === "VO_SOTHANHO";

    if (active && !MMO.hasMark(p, "vsth_active")) {

        MMO.setMark(
            p,
            "vsth_active",
            true
        );

        MMO.addStat(
            p,
            "DEFENSE",
            15,
            "vsth_armor"
        );
    }

    if (!active
            && MMO.hasMark(
                p,
                "vsth_active")) {

        MMO.setMark(
            p,
            "vsth_active",
            false
        );

        MMO.removeStat(
            p,
            "vsth_armor"
        );

        MMO.removeStat(
            p,
            "vsth_dr"
        );
    }

    if (!active)
        return;

    var armor =
        MMO.getStat(
            p,
            "DEFENSE"
        );

    if (armor >= 60) {

        if (!MMO.hasBuff(
                p,
                "vsth_dr")) {

            MMO.addStat(
                p,
                "DAMAGE_REDUCTION",
                15,
                "vsth_dr"
            );
        }

    } else {

        MMO.removeStat(
            p,
            "vsth_dr"
        );
    }
}