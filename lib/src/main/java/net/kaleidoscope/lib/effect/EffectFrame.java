package net.kaleidoscope.lib.effect;

import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Buffers mutations triggered inside an effect tick callback and replays them after decay completes.
 */
public final class EffectFrame {
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private boolean active;

    public boolean active() {
        return this.active;
    }

    public void defer(Runnable update) {
        if (!this.active) {
            throw new IllegalStateException("Effect update outside a tick");
        }
        this.pending.addLast(update);
    }

    public void run(Runnable tick, Runnable decay, BooleanSupplier valid, Consumer<RuntimeException> errors) {
        if (this.active) {
            throw new IllegalStateException("Recursive effect tick");
        }
        this.active = true;
        try {
            attempt(tick, errors);
            attempt(decay, errors);
        } finally {
            this.active = false;
        }
        while (!this.pending.isEmpty()) {
            if (!valid.getAsBoolean()) {
                this.pending.clear();
                return;
            }
            attempt(this.pending.removeFirst(), errors);
        }
    }

    private static void attempt(Runnable action, Consumer<RuntimeException> errors) {
        try {
            action.run();
        } catch (RuntimeException error) {
            errors.accept(error);
        }
    }
}
