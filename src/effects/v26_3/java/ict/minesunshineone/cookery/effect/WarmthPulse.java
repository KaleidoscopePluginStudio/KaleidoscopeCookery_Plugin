package ict.minesunshineone.cookery.effect;

import net.minecraft.world.level.Level;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;

/** The source uses the living actor's RNG and vanilla float healing, not a parallel Bukkit heal transaction. */
final class WarmthPulse {
    void tick(LivingEntity actor, WarmthHeatSources sources) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        net.minecraft.world.entity.LivingEntity nativeActor = (net.minecraft.world.entity.LivingEntity) CraftEntityProxy.INSTANCE.getEntity(actor);
        if (nativeActor.getHealth() >= nativeActor.getMaxHealth()) {
            return;
        }
        switch (sources.nearby(actor)) {
            case HOT -> nativeActor.heal(1f);
            case COLD -> {
                if (Level.NETHER.equals(nativeActor.level().dimension()) && nativeActor.getRandom().nextInt(4) == 0) {
                    nativeActor.heal(0.5f);
                }
            }
            case UNKNOWN -> { /* A foreign/unloaded chunk is not evidence of an absent heat source. */ }
        }
    }
}
