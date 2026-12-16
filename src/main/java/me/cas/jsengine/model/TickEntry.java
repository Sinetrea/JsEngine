package me.cas.jsengine.model;

import org.bukkit.inventory.ItemStack;

public final class TickEntry {
    public final String script;
    public final ItemStack item;
    public final String slot;

    public TickEntry(String script, ItemStack item, String slot) {
        this.script = script;
        this.item = item;
        this.slot = slot;
    }
}

