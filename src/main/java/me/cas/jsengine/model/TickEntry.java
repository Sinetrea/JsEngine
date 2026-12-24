package me.cas.jsengine.model;

import org.bukkit.inventory.ItemStack;

import me.cas.jsengine.runtime.ScriptRuntime;
import org.graalvm.polyglot.Value;

public final class TickEntry {
    public final String script;
    public final ItemStack item;
    public final String slot;
    public final ScriptRuntime runtime;
    public final Value onTick;

    public TickEntry(String script, ItemStack item, String slot, ScriptRuntime runtime, Value onTick) {
        this.script = script;
        this.item = item;
        this.slot = slot;
        this.runtime = runtime;
        this.onTick = onTick;
    }
}
