package ict.minesunshineone.cookery.effect;

import com.destroystokyo.paper.entity.ai.Goal;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Clean boundary between main (Paper 1.21.1 pure) and compat (1.21.1-26.3 native/NMS hooks).
 */
public interface KitchenCompatBridge {
    static KitchenCompatBridge create() {
        try {
            Class<?> impl = Class.forName("ict.minesunshineone.cookery.compat.KitchenCompatRuntime");
            return (KitchenCompatBridge) impl.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot initialize KitchenCompatRuntime", error);
        }
    }

    AutoCloseable startInstantSmelting(JavaPlugin plugin, ToIntFunction<LivingEntity> amplifier);

    void smeltingChanged(AutoCloseable smelting, LivingEntity actor, boolean active);

    void smeltingForget(AutoCloseable smelting, LivingEntity actor);

    Location findDodgeLanding(LivingEntity actor, Location candidate);

    boolean isDodgeLandingSafe(LivingEntity actor, Location candidate);

    void dodgeArrived(LivingEntity actor);

    ItemStack finishUsingItem(Player player, ItemStack single);

    Goal<Creeper> createMustardAvoidGoal(Creeper creeper, Predicate<UUID> carrierCheck);

    void clearPhantomTarget(Phantom phantom);

    boolean isAgeableMob(LivingEntity entity);

    boolean rollVitalityVillager(LivingEntity victim);

    void warmthTick(LivingEntity actor);

    AutoCloseable startTundraTracked(JavaPlugin plugin);

    void tundraTrackedUpdate(AutoCloseable tracked, LivingEntity actor, boolean active);

    void tundraTrackedDeparted(AutoCloseable tracked, LivingEntity actor);

    AutoCloseable startTundraSnow(JavaPlugin plugin);

    void tundraSnowUpdate(AutoCloseable snow, Player player, boolean wanted);

    void tundraSnowStop(AutoCloseable snow, Player player);

    Object tundraOverride(Object rawActor, String method, Predicate<UUID> coldCheck);

    void setTundraActive(boolean active);

    void setSatiatedActive(boolean active);

    void setSulfurActive(boolean active);

    AutoCloseable createSatiatedShield(ConfigurationSection config);

    void reloadSatiatedShield(AutoCloseable shield, ConfigurationSection config);

    boolean isSatiatedShieldEnabled(AutoCloseable shield);

    void applySatiatedShieldDamage(AutoCloseable shield, Object rawPlayer, EntityDamageEvent event);

    AutoCloseable installHooks(JavaPlugin plugin,
                               BiFunction<Object, String, Object> tundraFn,
                               BiConsumer<Object, Object> sulfurFn,
                               BiConsumer<Object, EntityDamageEvent> satiatedFn);
}
