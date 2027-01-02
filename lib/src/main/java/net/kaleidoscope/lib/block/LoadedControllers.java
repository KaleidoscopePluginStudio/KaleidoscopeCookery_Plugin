package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Dispatch reload work to the region that owns each loaded controller. Register on load,
 * unregister on unload/removal, and clear on disable. A new load always replaces its ticket.
 */
public final class LoadedControllers<T extends BlockEntityController> {
    private record Region(Plugin owner, World world, int x, int z) { }
    private final Map<T, Region> loaded = new ConcurrentHashMap<>();

    public void add(T controller, Plugin owner) {
        var entity = controller.blockEntity();
        if (entity.world == null || !owner.isEnabled()) return;
        World world = (World) entity.world.world().platformWorld();
        loaded.put(controller, new Region(owner, world, entity.pos.x() >> 4, entity.pos.z() >> 4));
        if (!owner.isEnabled()) loaded.remove(controller);
    }

    public void remove(T controller) { loaded.remove(controller); }
    public void clear() { loaded.clear(); }

    /** Shutdown callbacks must arrange their own entity dispatch; disabled plugins cannot schedule region jobs. */
    public void drain(Consumer<T> cleanup) {
        loaded.keySet().forEach(cleanup);
        clear();
    }

    /** No live block reads on the reload thread; at most one task per occupied chunk. */
    public void onRegions(Consumer<T> refresh) {
        if (loaded.isEmpty()) return;
        Map<Region, List<Map.Entry<T, Region>>> chunks = new HashMap<>();
        for (var ticket : loaded.entrySet()) {
            chunks.computeIfAbsent(ticket.getValue(), ignored -> new ArrayList<>()).add(ticket);
        }
        chunks.forEach((region, batch) -> SafeScheduler.runRegion(region.owner, region.world, region.x, region.z, () -> {
            if (!region.owner.isEnabled() || !BlockControllers.ownedChunk(region.world, region.x, region.z)) return;
            for (var ticket : batch) {
                T controller = ticket.getKey();
                if (loaded.get(controller) != ticket.getValue()) continue;
                var entity = controller.blockEntity();
                if (entity.world == null || entity.world.world().platformWorld() != region.world || !entity.isValid()
                        || entity.world.getBlockEntityAtIfLoaded(entity.pos, false) != entity) continue;
                refresh.accept(controller);
            }
        }));
    }
}
