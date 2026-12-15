package net.kaleidoscope.lib.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.plugin.Plugin;

/** Owner-scoped, on-demand inspection of published snapshots. Never touch worlds in a readout. */
public final class IntegrationStatus {
    private record Entry(Plugin owner, String label, Supplier<String> readout) { }
    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();
    private IntegrationStatus() { }

    public static AutoCloseable register(Plugin owner, String label, Supplier<String> readout) {
        var entry = new Entry(Objects.requireNonNull(owner), Objects.requireNonNull(label), Objects.requireNonNull(readout));
        ENTRIES.add(entry);
        return () -> ENTRIES.removeIf(e -> e == entry);
    }

    public static List<String> snapshot(Plugin owner) {
        var lines = new ArrayList<String>();
        for (var entry : ENTRIES) {
            if (entry.owner != owner || !owner.isEnabled()) continue;
            try {
                String value = entry.readout.get();
                if (value != null && !value.isBlank()) lines.add(entry.label + " " + value);
            } catch (RuntimeException | LinkageError ex) {
                owner.getLogger().log(Level.WARNING, "Integration status: " + entry.label, ex);
                lines.add(entry.label + " 查询失败");
            }
        }
        return List.copyOf(lines);
    }

    public static void unregisterAll(Plugin owner) {
        ENTRIES.removeIf(entry -> entry.owner == owner);
    }
}
