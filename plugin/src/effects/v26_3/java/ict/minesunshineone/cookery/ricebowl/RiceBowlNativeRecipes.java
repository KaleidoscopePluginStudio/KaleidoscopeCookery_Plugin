package ict.minesunshineone.cookery.ricebowl;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.item.recipe.BukkitRecipeManager;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemBuildContext;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import net.momirealms.craftengine.core.item.recipe.UniqueIdItem;
import net.momirealms.craftengine.core.item.recipe.remainder.CraftRemainder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Register the source's special recipe before CE finalizes native crafting and book data. */
public final class RiceBowlNativeRecipes implements Listener, AutoCloseable {
    private final JavaPlugin plugin;
    private final Function<Recipe, Object> converter = recipe -> new Special((RiceBowlRecipe) recipe);

    public RiceBowlNativeRecipes(JavaPlugin plugin) {
        this.plugin = plugin;
        if (BukkitRecipeManager.RECIPE_GENERATOR.putIfAbsent(RiceBowlRecipe.ID, this.converter) != null) {
            throw new IllegalStateException("A native converter is already installed for " + RiceBowlRecipe.ID);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) {
        this.forgetLegacyEntries(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reloaded(CraftEngineReloadEvent event) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(this.plugin, ignored -> this.forgetLegacyEntries(player), null);
        }
    }

    private void forgetLegacyEntries(Player player) {
        // Existing player saves may contain the exact same keys from the non-special build.
        // Remove only this plugin's currently installed special recipes on the player's region.
        var manager = MinecraftServer.getServer().getRecipeManager();
        for (var known : List.copyOf(player.getDiscoveredRecipes())) {
            ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> key =
                    ResourceKey.create(Registries.RECIPE, Identifier.parse(known.toString()));
            if (manager.byKey(key).map(holder -> holder.value() instanceof Special).orElse(false)) {
                player.undiscoverRecipe(known);
            }
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        BukkitRecipeManager.RECIPE_GENERATOR.remove(RiceBowlRecipe.ID, this.converter);
    }

    private static final class Special extends ShapelessRecipe {
        private final RiceBowlRecipe source;

        Special(RiceBowlRecipe source) {
            super(
                    new CommonInfo(false),
                    new CraftingBookInfo(CraftingBookCategory.values()[source.category().ordinal()], source.group()),
                    ItemStackTemplate.fromNonEmptyStack((ItemStack) source.buildVisualOrActualResult(ItemBuildContext.empty()).minecraftItem()),
                    source.ingredientsInUse().stream().map(Special::toVisualIngredient).toList());
            this.source = source;
        }

        private static Ingredient toVisualIngredient(net.momirealms.craftengine.core.item.recipe.Ingredient ingredient) {
            List<Object> looks = BukkitRecipeManager.getIngredientLooks(ingredient);
            if (!looks.isEmpty()) {
                List<ItemStack> stacks = new ArrayList<>(looks.size());
                for (Object look : looks) {
                    stacks.add((ItemStack) look);
                }
                return Ingredient.ofStacks(stacks);
            }
            return Ingredient.of(ingredient.minecraftItems().stream()
                    .map(key -> BuiltInRegistries.ITEM.getValue(Identifier.parse(key.key().asString()))));
        }

        private static net.momirealms.craftengine.core.item.recipe.input.CraftingInput toCraftEngine(CraftingInput input) {
            List<ItemStack> stacks = input.items();
            List<UniqueIdItem> items = new ArrayList<>(stacks.size());
            for (ItemStack stack : stacks) {
                items.add(UniqueIdItem.of(BukkitItemManager.instance().wrap(stack)));
            }
            return net.momirealms.craftengine.core.item.recipe.input.CraftingInput.of(input.width(), input.height(), items);
        }

        @Override
        public boolean isSpecial() {
            return true;
        }

        @Override
        protected PlacementInfo createPlacementInfo() {
            return PlacementInfo.NOT_PLACEABLE;
        }

        @Override
        public List<RecipeDisplay> display() {
            return List.of();
        }

        @Override
        public boolean matches(CraftingInput input, Level level) {
            return this.source.matches(toCraftEngine(input));
        }

        @Override
        public ItemStack assemble(CraftingInput input) {
            return (ItemStack) this.source.assemble(toCraftEngine(input), ItemBuildContext.empty()).minecraftItem();
        }

        @Override
        public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
            int size = input.size();
            NonNullList<ItemStack> items = NonNullList.withSize(size, ItemStack.EMPTY);
            for (int slot = 0; slot < size; slot++) {
                ItemStack stack = input.getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                Item wrapped = BukkitItemManager.instance().wrap(stack);
                ItemDefinition definition = wrapped.getDefinition().orElse(null);
                if (definition != null) {
                    CraftRemainder remainder = definition.settings().craftRemainder();
                    if (remainder != null) {
                        Item remaining = remainder.remainder(this.source.id(), wrapped);
                        items.set(slot, remaining == null ? ItemStack.EMPTY : (ItemStack) remaining.minecraftItem());
                        continue;
                    }
                }
                ItemStackTemplate template = stack.getItem().getCraftingRemainder();
                items.set(slot, template == null ? ItemStack.EMPTY : template.create());
            }
            return items;
        }
    }
}
