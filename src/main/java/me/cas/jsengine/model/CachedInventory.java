package me.cas.jsengine.model;

import org.bukkit.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;

public final class CachedInventory {

    public ItemStack mainHand;
    public ItemStack offHand;

    public ItemStack helmet;
    public ItemStack chest;
    public ItemStack legs;
    public ItemStack boots;

    public String mainScript;
    public String offScript;

    public String helmetScript;
    public String chestScript;
    public String legsScript;
    public String bootsScript;

    public final List<TickEntry> tickEntries = new ArrayList<>();
}

