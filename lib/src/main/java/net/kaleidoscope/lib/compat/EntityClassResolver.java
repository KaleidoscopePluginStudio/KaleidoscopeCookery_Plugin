package net.kaleidoscope.lib.compat;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves NMS classes that moved between subpackages or were renamed across MC 1.21.1-26.3.
 */
public final class EntityClassResolver {
    private static final Map<String, Class<?>> CACHE = new ConcurrentHashMap<>();

    private EntityClassResolver() { }

    public static Class<?> resolve(String... candidates) {
        String key = String.join("|", candidates);
        return CACHE.computeIfAbsent(key, ignored -> {
            for (String candidate : candidates) {
                try {
                    return Class.forName(candidate);
                } catch (ClassNotFoundException ignoredMissing) {
                    // Try next candidate
                }
            }
            throw new IllegalStateException("None of the candidate NMS classes exist: " + key);
        });
    }

    public static Class<?> resolveOptional(String... candidates) {
        for (String candidate : candidates) {
            Class<?> cached = CACHE.get(candidate);
            if (cached != null) {
                return cached;
            }
            try {
                Class<?> found = Class.forName(candidate);
                CACHE.put(candidate, found);
                return found;
            } catch (ClassNotFoundException ignoredMissing) {
                // Try next candidate
            }
        }
        return null;
    }

    public static Class<?> villager() {
        return resolve(
                "net.minecraft.world.entity.npc.villager.Villager",
                "net.minecraft.world.entity.npc.Villager");
    }

    public static Class<?> abstractVillager() {
        return resolve(
                "net.minecraft.world.entity.npc.villager.AbstractVillager",
                "net.minecraft.world.entity.npc.AbstractVillager");
    }

    public static Class<?> villagerData() {
        return resolve(
                "net.minecraft.world.entity.npc.villager.VillagerData",
                "net.minecraft.world.entity.npc.VillagerData");
    }

    public static Class<?> villagerProfession() {
        return resolve(
                "net.minecraft.world.entity.npc.villager.VillagerProfession",
                "net.minecraft.world.entity.npc.VillagerProfession");
    }

    public static Class<?> zombieVillager() {
        return resolve(
                "net.minecraft.world.entity.monster.zombie.ZombieVillager",
                "net.minecraft.world.entity.monster.ZombieVillager");
    }

    public static Class<?> phantom() {
        return resolve(
                "net.minecraft.world.entity.monster.Phantom",
                "net.minecraft.world.entity.monster.phantom.Phantom");
    }

    public static Class<?> cod() {
        return resolve(
                "net.minecraft.world.entity.animal.fish.Cod",
                "net.minecraft.world.entity.animal.Cod");
    }

    public static Class<?> abstractSchoolingFish() {
        return resolve(
                "net.minecraft.world.entity.animal.fish.AbstractSchoolingFish",
                "net.minecraft.world.entity.animal.AbstractSchoolingFish");
    }

    public static Class<?> snowball() {
        return resolve(
                "net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball",
                "net.minecraft.world.entity.projectile.Snowball");
    }

    public static Class<?> throwableItemProjectile() {
        return resolve(
                "net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile",
                "net.minecraft.world.entity.projectile.ThrowableItemProjectile");
    }

    public static Class<?> abstractBoat() {
        return resolve(
                "net.minecraft.world.entity.vehicle.boat.AbstractBoat",
                "net.minecraft.world.entity.vehicle.AbstractBoat",
                "net.minecraft.world.entity.vehicle.Boat");
    }

    public static Class<?> criteriaTriggers() {
        return resolve(
                "net.minecraft.advancements.triggers.CriteriaTriggers",
                "net.minecraft.advancements.CriteriaTriggers",
                "net.minecraft.advancements.criterion.CriteriaTriggers");
    }

    public static Class<?> containerClickType() {
        return resolve(
                "net.minecraft.world.inventory.ContainerInput",
                "net.minecraft.world.inventory.ClickType");
    }

    public static Class<?> itemInstanceOrStack() {
        return resolve(
                "net.minecraft.world.item.ItemInstance",
                "net.minecraft.world.item.ItemStack");
    }

    public static Class<?> dummyLevelAccessor() {
        return resolveOptional(
                "org.bukkit.craftbukkit.util.DummyLevelAccessor",
                "org.bukkit.craftbukkit.util.DummyGeneratorAccess");
    }
}
