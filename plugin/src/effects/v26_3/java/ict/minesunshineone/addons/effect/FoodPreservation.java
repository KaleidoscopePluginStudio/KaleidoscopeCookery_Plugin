package ict.minesunshineone.addons.effect;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.consumable.ConsumeEffect;
import org.bukkit.NamespacedKey;
import org.bukkit.Bukkit;
import org.bukkit.Registry;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import java.util.List;

/** Clear declared food effects, not every harmful effect currently on the eater. */
public final class FoodPreservation {
    public static final String ID = "kaleidoscopecookery:preservation";
    private FoodPreservation() { }
    public static void nativeEffects(LivingEntity actor, ItemStack food) {
        if (!food.hasData(DataComponentTypes.FOOD)) return;
        var consumable = food.getData(DataComponentTypes.CONSUMABLE);
        if (consumable == null) return;
        for (var effect : consumable.consumeEffects()) if (effect instanceof ConsumeEffect.ApplyStatusEffects applied) {
            for (var potion : applied.effects()) clearVanilla(actor, potion.getType());
        }
    }
    public static void declaredEffects(LivingEntity actor, ItemStack food, List<String> declared) {
        if (declared.isEmpty() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                || !food.hasData(DataComponentTypes.FOOD) || !CEEffectFunctions.active(actor, ID)) return;
        for (String id : declared) {
            if (id.startsWith("minecraft:")) {
                var type = Registry.EFFECT.get(NamespacedKey.fromString(id));
                if (type != null) clearVanilla(actor, type);
            } else CEEffectFunctions.removeHarmful(actor, id);
        }
    }
    private static void clearVanilla(LivingEntity actor, PotionEffectType type) {
        if (Bukkit.isOwnedByCurrentRegion(actor) && actor.isValid()
                && type.getEffectCategory() == PotionEffectType.Category.HARMFUL) actor.removePotionEffect(type);
    }
}
