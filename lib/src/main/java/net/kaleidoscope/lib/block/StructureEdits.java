package net.kaleidoscope.lib.block;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;

/** Per-structure synchronous recursion guard, scoped to block coordinates, not mutable Locations. */
public final class StructureEdits {
    public interface Scope extends AutoCloseable { @Override void close(); }
    record Key(UUID world, int x, int y, int z) {
        static Key at(Location at) {
            return new Key(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        }
    }

    private final ThreadLocal<Set<Key>> active = new ThreadLocal<>();

    public boolean contains(Location at) {
        return contains(Key.at(at));
    }

    boolean contains(Key key) {
        var keys = active.get();
        return keys != null && keys.contains(key);
    }

    public Scope enter(Location anchor) {
        return enter(Key.at(anchor));
    }

    public Scope enter(Location first, Location second) {
        return enter(Key.at(first), Key.at(second));
    }

    Scope enter(Key... keys) {
        Set<Key> previous = active.get();
        Set<Key> next = previous == null ? new HashSet<>() : new HashSet<>(previous);
        for (Key key : keys) {
            if (!next.add(key)) throw new IllegalStateException("Nested structure edit at " + key);
        }
        active.set(next);
        return () -> {
            if (previous == null) active.remove();
            else active.set(previous);
        };
    }
}
