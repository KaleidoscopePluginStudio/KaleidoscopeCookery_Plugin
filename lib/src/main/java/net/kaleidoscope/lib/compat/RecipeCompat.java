package net.kaleidoscope.lib.compat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.item.recipe.BukkitRecipeManager;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemBuildContext;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.item.recipe.Ingredient;
import net.momirealms.craftengine.core.item.recipe.UniqueIdItem;
import net.momirealms.craftengine.core.item.recipe.input.CraftingInput;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.minecraft.core.NonNullListProxy;
import net.momirealms.craftengine.proxy.minecraft.core.registries.BuiltInRegistriesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.ContainerProxy;
import net.momirealms.craftengine.proxy.minecraft.world.inventory.CraftingContainerProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.CraftingInputProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.IngredientProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.RecipeInputProxy;

/**
 * Multi-version (1.21.1-26.3) recipe conversion and CraftRemainder helpers built on CE 26.11 proxies.
 */
public final class RecipeCompat {
    private RecipeCompat() { }

    public static Object toVisualIngredient(Ingredient ingredient) {
        if (ingredient == null) {
            return emptyIngredient();
        }
        List<Object> stacks = BukkitRecipeManager.getIngredientLooks(ingredient);
        if (VersionHelper.isOrAbove1_21_2) {
            Object visual = stacks.isEmpty() ? null : IngredientProxy.INSTANCE.ofStacks(stacks);
            return visual != null ? visual : toNativeIngredient(ingredient);
        }
        return toNativeIngredient(ingredient);
    }

    public static Object toNativeIngredient(Ingredient ingredient) {
        if (ingredient == null) {
            return emptyIngredient();
        }
        Stream<Object> items = ingredient.minecraftItems().stream()
                .map(key -> RegistryCompat.getValue(BuiltInRegistriesProxy.ITEM, key.key()));
        return IngredientProxy.INSTANCE.of(VersionHelper.isOrAbove1_21_2
                ? items
                : items.map(item -> ItemStackProxy.INSTANCE.newInstance(item, 1)));
    }

    public static Object emptyIngredient() {
        return VersionHelper.isOrAbove1_21_2 ? IngredientProxy.INSTANCE.of(Stream.empty()) : IngredientProxy.INSTANCE.empty();
    }

    public static CraftingInput toCraftEngineInput(Object nativeInput) {
        int width;
        int height;
        List<Object> stacks;
        if (VersionHelper.isOrAbove1_21) {
            width = CraftingInputProxy.INSTANCE.width(nativeInput);
            height = CraftingInputProxy.INSTANCE.height(nativeInput);
            stacks = CraftingInputProxy.INSTANCE.items(nativeInput);
        } else {
            width = CraftingContainerProxy.INSTANCE.getWidth(nativeInput);
            height = CraftingContainerProxy.INSTANCE.getHeight(nativeInput);
            stacks = CraftingContainerProxy.INSTANCE.getItems(nativeInput);
        }
        List<UniqueIdItem> items = new ArrayList<>(stacks.size());
        for (Object stack : stacks) {
            items.add(UniqueIdItem.of(BukkitItemManager.instance().wrap(stack)));
        }
        return CraftingInput.of(width, height, items);
    }

    /** Additional remainders are assigned to occupied input slots only, after vanilla remainders. */
    public interface ExtraRemainders {
        int extraCount();
        Item extraItem();
    }

    @SuppressWarnings("unchecked")
    public static Object remainingItems(CustomShapelessRecipe recipe, Object nativeInput) {
        var items = (List<Object>) remainingItems(recipe.id(), nativeInput);
        if (recipe instanceof ExtraRemainders extra) {
            int left = extra.extraCount();
            var input = toCraftEngineInput(nativeInput);
            for (int i = 0; i < items.size() && left > 0; i++) {
                if (input.getItem(i).isEmpty() || !ItemStackProxy.INSTANCE.isEmpty(items.get(i))) continue;
                items.set(i, extra.extraItem().minecraftItem());
                left--;
            }
        }
        return items;
    }

    @SuppressWarnings("unchecked")
    public static Object remainingItems(Key recipeId, Object nativeInput) {
        int size = VersionHelper.isOrAbove1_21
                ? CraftingInputProxy.INSTANCE.size(nativeInput)
                : ContainerProxy.INSTANCE.getContainerSize(nativeInput);
        List<Object> items = (List<Object>) NonNullListProxy.INSTANCE.withSize(size, ItemStackProxy.EMPTY);
        for (int slot = 0; slot < size; slot++) {
            Object slotItem = VersionHelper.isOrAbove1_21
                    ? RecipeInputProxy.INSTANCE.getItem(nativeInput, slot)
                    : ContainerProxy.INSTANCE.getItem(nativeInput, slot);
            items.set(slot, ItemCompat.craftingRemainder(recipeId, slotItem));
        }
        return items;
    }

    /**
     * Converts a custom special shapeless CE recipe into a native MC recipe across 1.21.1-26.3
     * by delegating to the isolated compat factory.
     */
    public static Object createSpecialShapeless(CustomShapelessRecipe recipe) {
        try {
            Class<?> factory = Class.forName("net.kaleidoscope.lib.compat.SpecialShapelessFactory");
            Method create = factory.getMethod("create", CustomShapelessRecipe.class);
            return create.invoke(null, recipe);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create multi-version special shapeless recipe for " + recipe.id(), error);
        }
    }

    public static Object assembleSpecial(CustomShapelessRecipe recipe, Object nativeInput) {
        Item assembled = recipe.assemble(toCraftEngineInput(nativeInput), ItemBuildContext.empty());
        return assembled == null ? ItemStackProxy.EMPTY : assembled.minecraftItem();
    }
}
