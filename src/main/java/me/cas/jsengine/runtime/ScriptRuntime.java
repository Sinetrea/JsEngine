package me.cas.jsengine.runtime;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;
import java.util.HashMap;
import java.util.Map;

public final class ScriptRuntime {
    public final Context ctx;
    public final Map<String, Value> cachedFunctions = new HashMap<>();

    public ScriptRuntime(Context ctx) {
        this.ctx = ctx;
        Value bindings = ctx.getBindings("js");
        String[] events = {
                "onTick", "onDamage", "onTakeDamage", "onDeath",
                "onUnequip", "onEquip", "onKill", "onInteract",
                "onShoot", "onProjectileHit", "onHeal"
        };
        for (String event : events) {
            Value fn = bindings.getMember(event);
            if (fn != null && fn.canExecute()) cachedFunctions.put(event, fn);
        }
        int rate = 20;
        try {
            Value configured = bindings.getMember("TICK_RATE");
            if (configured != null && configured.isNumber()) rate = configured.asInt();
        } catch (Exception ignored) {}
        this.tickRate = Math.max(1, Math.min(1200, rate));
        Value requiredSlot = bindings.getMember("REQUIRE_SLOT");
        this.requireSlot = requiredSlot != null && requiredSlot.isString()
                ? requiredSlot.asString().toLowerCase() : null;
    }
    public final int tickRate;
    public final String requireSlot;
    private int consecutiveErrors;
    private boolean disabled;

    public synchronized boolean recordFailure() {
        consecutiveErrors++;
        if (consecutiveErrors >= 5) disabled = true;
        return disabled;
    }

    public synchronized void recordSuccess() { consecutiveErrors = 0; }
    public synchronized int getConsecutiveErrors() { return consecutiveErrors; }
    public synchronized boolean isDisabled() { return disabled; }
}
