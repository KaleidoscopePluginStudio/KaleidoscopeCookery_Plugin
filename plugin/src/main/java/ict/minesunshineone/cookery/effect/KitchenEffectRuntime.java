package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.cookery.automation.ChoppingBoardDispenser;
import ict.minesunshineone.cookery.recipe.KitchenTagShapelessSerializer;
import ict.minesunshineone.cookery.recipe.StoveRecipeDiscovery;
import ict.minesunshineone.cookery.ricebowl.RiceBowlNativeRecipes;
import ict.minesunshineone.cookery.ricebowl.RiceBowlRecipe;
import java.util.ArrayList;
import java.util.List;
import net.kaleidoscope.cookery.block.entity.SourcePrefilledSteamer;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.FoodPreservation;
import net.kaleidoscope.lib.plugin.ManagedConfigParser;
import net.momirealms.craftengine.core.item.recipe.RecipeSerializers;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.context.CommonFunctions;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/** Unified multi-version runtime for kitchen effects, food profiles, special recipes, and native hooks. */
public final class KitchenEffectRuntime implements AutoCloseable {
    private final JavaPlugin plugin;
    private final KitchenCompatBridge compat;
    private final KitchenEffects effects;
    private final KitchenFoodEffects foods;
    private final KitchenLunchBag lunchBag;
    private final List<AutoCloseable> resources = new ArrayList<>();
    private volatile boolean closed;

    public KitchenEffectRuntime(JavaPlugin plugin) {
        this.plugin = plugin;
        this.compat = KitchenCompatBridge.create();
        this.effects = new KitchenEffects(plugin, this.compat);
        this.resources.add(this.effects::close);
        this.foods = new KitchenFoodEffects(plugin, this.effects);
        this.lunchBag = new KitchenLunchBag(this.compat);
        try {
            SourcePrefilledSteamer.registerRecipeProcessor();
            Key kitchenTagRecipe = KitchenTagShapelessSerializer.ID;
            if (BuiltInRegistries.RECIPE_SERIALIZER.getValue(kitchenTagRecipe) == null) {
                RecipeSerializers.register(kitchenTagRecipe, new KitchenTagShapelessSerializer());
            }
            KitchenEffectAssets.install(plugin);
            this.resources.add(new StoveRecipeDiscovery(plugin));
            registerFoodProfiles();
            this.resources.add(this.compat.installHooks(
                    plugin,
                    this.effects::tundraOverride,
                    this.effects::sulfurTarget,
                    this.effects::satiatedDamage));
            this.resources.add(new ChoppingBoardDispenser(plugin));
            RiceBowlNativeRecipes rice = new RiceBowlNativeRecipes(plugin);
            this.resources.add(rice);
            if (BuiltInRegistries.RECIPE_SERIALIZER.getValue(RiceBowlRecipe.ID) == null) {
                RecipeSerializers.register(RiceBowlRecipe.ID, new RiceBowlRecipe.Serializer());
            }
            plugin.getServer().getPluginManager().registerEvents(rice, plugin);

            ConsumptionService consumption = ConsumptionService.instance();
            consumption.registerReplacement(plugin, 50, this.lunchBag::consume);
            consumption.registerBefore(plugin, 100, this.foods::before);
            consumption.registerConsume(plugin, 100, this::consume);
            consumption.registerAfter(plugin, 100, this::after);
            consumption.registerNestedFood(plugin, 100, (actor, food) -> {
                this.consume(actor, food);
                this.after(actor, food);
            });
            this.resources.add(() -> consumption.unregisterAll(plugin));

            this.effects.start();

            Key placedId = Key.of("kaleidoscopecookery:source_dish_effects");
            if (BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(placedId) == null) {
                CommonFunctions.register(placedId, section -> new KitchenPlacedFoodFunction());
            }
            Key biteId = Key.of("kaleidoscopecookery:source_dish_bite");
            if (BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(biteId) == null) {
                CommonFunctions.register(biteId, KitchenPlacedBiteFunction::new);
            }
        } catch (RuntimeException | Error error) {
            try {
                close();
            } catch (RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    private void registerFoodProfiles() {
        net.momirealms.craftengine.core.plugin.config.ConfigParser previous =
                BuiltInRegistries.CONFIG_PARSER.getValue(this.foods.type());
        if (previous instanceof ManagedConfigParser managed) {
            if (!this.plugin.getName().equals(managed.owner())) {
                throw new IllegalStateException("Another plugin owns Kitchen source food effects");
            }
            managed.activate(this.foods);
            this.resources.add(managed::deactivate);
            return;
        }
        ManagedConfigParser managed = new ManagedConfigParser(this.plugin.getName(), this.foods);
        if (!CraftEngine.instance().packManager().registerConfigSectionParser(managed)) {
            throw new IllegalStateException("Cannot register Kitchen source food profiles");
        }
        this.resources.add(managed::deactivate);
    }

    private void consume(LivingEntity actor, ItemStack food) {
        if (food.getType() == Material.MILK_BUCKET) {
            if (!(actor instanceof Player) || !this.effects.handlesMilkConsume()) {
                this.effects.cure(actor);
            }
        } else {
            this.foods.consume(actor, food);
        }
    }

    private void after(LivingEntity actor, ItemStack food) {
        if (this.effects.has(actor.getUniqueId(), KitchenEffects.PRESERVATION)) {
            FoodPreservation.nativeEffects(actor, food);
            this.foods.preserve(actor, food);
        }
    }

    public boolean isLunchBagActive(Player player) {
        return !this.closed && this.lunchBag.active(player);
    }

    public void placedFood(LivingEntity actor, ItemStack food) {
        if (!this.closed) {
            this.foods.placed(actor, food);
        }
    }

    public void reload() {
        if (!this.closed) {
            this.effects.reloadSettings();
        }
    }

    @Override
    public void close() {
        this.closed = true;
        RuntimeException failure = null;
        for (int index = this.resources.size() - 1; index >= 0; index--) {
            try {
                this.resources.get(index).close();
            } catch (Exception error) {
                if (failure == null) {
                    failure = new IllegalStateException("Cannot close kitchen effects", error);
                } else {
                    failure.addSuppressed(error);
                }
            }
        }
        this.resources.clear();
        EffectService.instance().unregisterAll(this.plugin);
        if (failure != null) {
            throw failure;
        }
    }
}
