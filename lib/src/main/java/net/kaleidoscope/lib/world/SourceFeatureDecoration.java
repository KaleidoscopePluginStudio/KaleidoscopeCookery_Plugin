package net.kaleidoscope.lib.world;

import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Reuses CraftEngine's parsed placed features and biome predicates, executing them in their
 * exact vanilla generation step across MC 1.21.1-26.3.
 */
public final class SourceFeatureDecoration implements AutoCloseable, Listener {
    public record Profile(Key key, String decorationStepName, int slot, Supplier<String> label) {
        public Profile(String id, String decorationStepName, int slot) {
            this(Key.of(id), Objects.requireNonNull(decorationStepName, "decorationStepName"), slot, () -> id);
        }
    }

    private final AutoCloseable delegate;
    private final Runnable onReload;

    public SourceFeatureDecoration(ClassLoader loader, List<Profile> profiles) {
        this(loader, profiles, () -> true);
    }

    /** The switch controls placement, never CE registration or ownership of the default pass. */
    public SourceFeatureDecoration(ClassLoader loader, List<Profile> profiles, BooleanSupplier enabled) {
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.world.compat.SourceFeatureDecorationCompat");
            Constructor<?> ctor = compat.getConstructor(ClassLoader.class, List.class, BooleanSupplier.class);
            Object instance = ctor.newInstance(loader, List.copyOf(profiles), Objects.requireNonNull(enabled, "enabled"));
            this.delegate = (AutoCloseable) instance;
            this.onReload = (Runnable) instance;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot initialize SourceFeatureDecorationCompat", error);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reloaded(CraftEngineReloadEvent ignored) {
        this.onReload.run();
    }

    @Override
    public void close() {
        try {
            this.delegate.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close SourceFeatureDecoration", error);
        }
    }
}
