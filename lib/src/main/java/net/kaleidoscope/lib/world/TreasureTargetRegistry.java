package net.kaleidoscope.lib.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Shared registry for custom chunk-level treasure/archaeology target providers.
 * Replaces cross-plugin reflection for treasure-finding effects.
 */
public final class TreasureTargetRegistry {
    @FunctionalInterface
    public interface ChunkTreasureProvider {
        List<BlockPos> scan(World world, long chunkKey);
    }

    private record Entry(Plugin owner, ChunkTreasureProvider provider) { }

    private static final TreasureTargetRegistry INSTANCE = new TreasureTargetRegistry();

    private final CopyOnWriteArrayList<Entry> providers = new CopyOnWriteArrayList<>();

    private TreasureTargetRegistry() { }

    public static TreasureTargetRegistry instance() {
        return INSTANCE;
    }

    public void register(Plugin owner, ChunkTreasureProvider provider) {
        Objects.requireNonNull(provider, "provider");
        this.providers.add(new Entry(owner, provider));
    }

    public long providerCount(Plugin owner) {
        return providers.stream().filter(entry -> entry.owner() == owner).count();
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        this.providers.removeIf(e -> e.owner() == owner);
    }

    /** Clears all entries (for isolated unit tests). */
    public void resetForTest() {
        this.providers.clear();
    }

    public List<BlockPos> collect(World world, long chunkKey) {
        if (this.providers.isEmpty()) {
            return List.of();
        }
        List<BlockPos> found = new ArrayList<>();
        for (Entry entry : this.providers) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            List<BlockPos> part = entry.provider().scan(world, chunkKey);
            if (part != null && !part.isEmpty()) {
                found.addAll(part);
            }
        }
        return List.copyOf(found);
    }
}
