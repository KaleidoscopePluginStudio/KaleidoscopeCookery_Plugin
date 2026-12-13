package net.kaleidoscope.lib.effect;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Coalesce non-player startup scans without tying other providers' tasks to the first addon. */
final class EffectStartup {
    private static final Set<LivingEffects> PENDING = new LinkedHashSet<>();

    private EffectStartup() { }

    static synchronized void enqueue(LivingEffects effects) {
        if (PENDING.isEmpty()) {
            Plugin host = JavaPlugin.getProvidingPlugin(EffectStartup.class);
            if (!SafeScheduler.runGlobal(host, () -> scan(host))) {
                return;
            }
        }
        PENDING.add(effects);
    }

    static synchronized void remove(LivingEffects effects) {
        PENDING.remove(effects);
    }

    private static synchronized List<LivingEffects> drain() {
        List<LivingEffects> batch = List.copyOf(PENDING);
        PENDING.clear();
        return batch;
    }

    private static void scan(Plugin host) {
        List<LivingEffects> batch = drain();
        if (batch.isEmpty() || !host.isEnabled()) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                SafeScheduler.runRegion(host, world, x, z, () -> {
                    if (!host.isEnabled() || !Bukkit.isOwnedByCurrentRegion(world, x, z)
                            || !world.isChunkLoaded(x, z) || !chunk.isEntitiesLoaded()) {
                        return;
                    }
                    for (Entity entity : chunk.getEntities()) {
                        if (!(entity instanceof LivingEntity living) || living instanceof Player) {
                            continue;
                        }
                        for (LivingEffects effects : batch) {
                            try {
                                effects.startupEntity(living);
                            } catch (RuntimeException | LinkageError error) {
                                effects.plugin().getLogger().log(Level.WARNING, "Failed to initialize entity effects", error);
                            }
                        }
                    }
                });
            }
        }
    }
}
