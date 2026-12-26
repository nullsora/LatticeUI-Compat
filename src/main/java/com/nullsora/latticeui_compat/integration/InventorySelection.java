package com.nullsora.latticeui_compat.integration;

import java.util.function.Predicate;

/** Shared outside the Mixin packages: selection is not proof of a completed weave. */
public final class InventorySelection<T> {
    private final Predicate<T> supports;
    private record Early<T>(T versions, boolean selected) {}
    private volatile Early<T> early = new Early<>(null, false);
    private volatile boolean registered;

    public InventorySelection(Predicate<T> supports) {
        this.supports = supports;
    }

    public boolean select(T versions) {
        boolean selected = versions != null && supports.test(versions);
        early = new Early<>(versions, selected);
        return selected;
    }

    public T early() {
        return early.versions();
    }

    public boolean matches(T runtime) {
        var initial = early;
        return initial.selected() && initial.versions().equals(runtime) && supports.test(runtime);
    }

    public boolean register(T runtime, Runnable register) {
        if (!matches(runtime)) return false;
        register.run();
        registered = true;
        return true;
    }

    public boolean registered() {
        return registered;
    }
}
