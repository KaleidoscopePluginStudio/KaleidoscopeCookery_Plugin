package ict.minesunshineone.cookery.recipe;

import net.kaleidoscope.lib.compat.RecipeCompat;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;

public final class RemainderRecipe extends CustomShapelessRecipe implements RecipeCompat.ExtraRemainders {
    public static final Key ID = Key.of("kaleidoscopecookery:shapeless_remainder");
    private final Key remainder;
    private final int count;
    private RemainderRecipe(CustomShapelessRecipe base, Key remainder, int count) {
        super(base.id(), base.showNotification(), base.result(), base.visualResult(), base.group(), base.category(),
                base.ingredientsInUse(), base.functions(), base.hasCondition() ? base::canUse : null, true, false);
        if (count < 1 || count > base.ingredientsInUse().size()) throw new IllegalArgumentException("Invalid remainder count");
        this.remainder = remainder;
        this.count = count;
    }
    @Override public Key serializerType() { return ID; }
    @Override public int extraCount() { return count; }
    @Override public Item extraItem() { return Item.byId(remainder); }
    public static final class Serializer extends CustomShapelessRecipe.Serializer {
        @Override public CustomShapelessRecipe readConfig(Key id, ConfigSection section) {
            return new RemainderRecipe(super.readConfig(id, section), section.getNonNullIdentifier("remainder"), section.getInt("remainder_count", 1));
        }
    }
}
