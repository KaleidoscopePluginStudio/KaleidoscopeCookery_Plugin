package net.kaleidoscope.lib.effect;

import java.util.List;
import net.kaleidoscope.lib.compat.DataComponentCompat;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

/**
 * Clears declared harmful food effects when a living entity has the Preservation status effect.
 * Multi-version safe across MC 1.21.1-26.3 via {@link DataComponentCompat} and {@link EffectService}.
 */
public final class FoodPreservation {
    public static final String ID = "kaleidoscopecookery:preservation";

    private FoodPreservation() { }

    public static void nativeEffects(LivingEntity actor, ItemStack food) {
        if (actor == null || food == null || !DataComponentCompat.hasFood(food)) {
            return;
        }
        for (String effectId : DataComponentCompat.consumeEffectIds(food)) {
            NamespacedKey key = NamespacedKey.fromString(effectId);
            if (key != null) {
                PotionEffectType type = Registry.EFFECT.get(key);
                if (type != null) {
                    clearVanilla(actor, type);
                }
            }
        }
    }

    public static void declaredEffects(LivingEntity actor, ItemStack food, List<String> declared) {
        if (declared == null || declared.isEmpty()
                || actor == null || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                || !DataComponentCompat.hasFood(food)
                || !EffectService.instance().has(actor, ID)) {
            return;
        }
        for (String id : declared) {
            if (id.startsWith("minecraft:")) {
                NamespacedKey key = NamespacedKey.fromString(id);
                PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
                if (type != null) {
                    clearVanilla(actor, type);
                }
            } else {
                EffectService.instance().removeIfHarmful(actor, id);
            }
        }
    }

    private static void clearVanilla(LivingEntity actor, PotionEffectType type) {
        if (Bukkit.isOwnedByCurrentRegion(actor) && actor.isValid()
                && type.getEffectCategory() == PotionEffectType.Category.HARMFUL) {
            actor.removePotionEffect(type);
        }
    }
}
