package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.addons.effect.*;
import ict.minesunshineone.addons.item.NativeConsumptionBridge;
import ict.minesunshineone.cookery.ricebowl.RiceBowlNativeRecipes;
import ict.minesunshineone.cookery.ricebowl.RiceBowlRecipe;
import net.kaleidoscope.cookery.effect.EffectIntegration;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;
import java.util.*;
import java.util.function.*;

public final class KitchenEffectRuntime implements EffectIntegration {
    private final JavaPlugin plugin;
    private final KitchenEffects effects;
    private final KitchenFoodEffects foods;
    private NativeConsumptionBridge consumption;
    private final List<AutoCloseable> resources = new ArrayList<>();
    private final Map<String, Object> callbacks;
    private volatile boolean closed;
    public KitchenEffectRuntime(JavaPlugin plugin) {
        this.plugin = plugin;
        // Old mixed-version providers retain live clocks; never silently start a second owner beside them.
        for (String id : KitchenEffectMigration.IDS) {
            var existing = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
            if (existing != null) try {
                if (!plugin.getName().equals(existing.factory().getClass().getMethod("binaryOwner").invoke(existing.factory())))
                    throw new IllegalStateException("Kitchen effects require the updated addons and a full server restart: " + id);
            } catch (ReflectiveOperationException error) { throw new IllegalStateException("Unknown existing kitchen effect provider: " + id, error); }
        }
        if (!plugin.getConfig().isSet("satiated-shield")) {
            var old = YamlConfiguration.loadConfiguration(plugin.getDataFolder().toPath().getParent().resolve("KaleidoscopeChineseFoodPlugin/config.yml").toFile());
            var section = old.getConfigurationSection("satiated-shield");
            if (section != null) {
                SatiatedShieldRules.load(old);
                section.getValues(false).forEach((key, value) -> plugin.getConfig().set("satiated-shield." + key, value));
                plugin.saveConfig();
            }
        }
        effects = new KitchenEffects(plugin); resources.add(effects::close); foods = new KitchenFoodEffects(plugin,effects);
        var lunchBag=new KitchenLunchBag();
        callbacks = Map.ofEntries(
                Map.entry("villagerWanted", (Predicate<Object>) ict.minesunshineone.cookery.entity.VillagerWantedHooks::wanted),
                Map.entry("oakTablePiston", (java.util.function.Consumer<Object[]>) call -> ict.minesunshineone.cookery.oaktable.OakTablePistonSync.repair(plugin, call)),
                Map.entry("lunchbag",(BiFunction<LivingEntity,ItemStack,ItemStack>)lunchBag::consume),
                Map.entry("lunchbagActive",(Predicate<org.bukkit.entity.Player>)lunchBag::active),
                Map.entry("effects", effects),
                Map.entry("apply", (BiFunction<LivingEntity, Map<String, Object>, Boolean>) (actor, data) -> effects.apply(actor, (String) data.get("id"), (Integer) data.get("duration"), (Integer) data.get("amplifier"))),
                Map.entry("active", (BiFunction<LivingEntity, String, Boolean>) (actor, id) -> effects.has(actor.getUniqueId(), id)),
                Map.entry("remove", (BiConsumer<LivingEntity, String>) effects::remove),
                Map.entry("durations", (Function<LivingEntity, Map<String, Integer>>) effects::durations),
                Map.entry("boost", (BiConsumer<LivingEntity, Map<String, Integer>>) effects::boostNew),
                Map.entry("tundra", (BiFunction<Object, String, Object>) effects::tundraOverride),
                Map.entry("sulfur", (BiConsumer<Object, Object>) effects::sulfurTarget),
                Map.entry("satiated", (BiConsumer<Object, org.bukkit.event.entity.EntityDamageEvent>) effects::satiatedDamage),
                Map.entry("after", (BiConsumer<LivingEntity, ItemStack>) this::after),
                Map.entry("before", (BiConsumer<LivingEntity, ItemStack>) foods::before),
                Map.entry("placed", (BiConsumer<LivingEntity, ItemStack>) foods::placed),
                Map.entry("nested", (BiConsumer<LivingEntity, ItemStack>) (actor, food) -> { consume(actor, food); after(actor, food); }));
        try {
            net.kaleidoscope.cookery.block.entity.SourcePrefilledSteamer.registerRecipeProcessor();
            var kitchenTagRecipe=ict.minesunshineone.cookery.recipe.KitchenTagShapelessSerializer.ID;
            if (BuiltInRegistries.RECIPE_SERIALIZER.getValue(kitchenTagRecipe)==null)
                net.momirealms.craftengine.core.item.recipe.RecipeSerializers.register(kitchenTagRecipe,
                        new ict.minesunshineone.cookery.recipe.KitchenTagShapelessSerializer());
            KitchenEffectAssets.install(plugin);
            resources.add(new ict.minesunshineone.cookery.recipe.StoveRecipeDiscovery(plugin));
            registerFoodProfiles();
            resources.add(new TundraHooks()); resources.add(new SulfurHooks()); resources.add(new SatiatedShieldHooks());
            resources.add(new ict.minesunshineone.cookery.entity.VillagerWantedHooks());
            resources.add(new ict.minesunshineone.cookery.oaktable.OakTablePistonSync());
            resources.add(new ict.minesunshineone.cookery.automation.ChoppingBoardDispenser(plugin));
            resources.add(new ict.minesunshineone.cookery.enchant.KitchenEnchantmentTable(plugin));
            resources.add(new ict.minesunshineone.cookery.enchant.KitchenEnchantmentAnvil(plugin));
            resources.add(new ict.minesunshineone.cookery.enchant.LegacySickleMigration(plugin));
            var rice = new RiceBowlNativeRecipes(plugin);
            resources.add(rice);
            if (BuiltInRegistries.RECIPE_SERIALIZER.getValue(RiceBowlRecipe.ID) == null)
                net.momirealms.craftengine.core.item.recipe.RecipeSerializers.register(RiceBowlRecipe.ID, new RiceBowlRecipe.Serializer());
            plugin.getServer().getPluginManager().registerEvents(rice, plugin);
            consumption = NativeConsumptionBridge.register(plugin, this::consume); resources.add(consumption);
            effects.start();
            var placedId=Key.of("kaleidoscopecookery:source_dish_effects");
            if(BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(placedId)==null)
                net.momirealms.craftengine.core.plugin.context.CommonFunctions.register(placedId,section->new KitchenPlacedFoodFunction());
            var biteId=Key.of("kaleidoscopecookery:source_dish_bite");
            if(BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(biteId)==null)
                net.momirealms.craftengine.core.plugin.context.CommonFunctions.register(biteId,KitchenPlacedBiteFunction::new);
        } catch (RuntimeException | Error error) {
            try { close(); } catch (RuntimeException cleanup) { error.addSuppressed(cleanup); }
            throw error;
        }
    }
    private void registerFoodProfiles() {
        try {
        var previous=BuiltInRegistries.CONFIG_PARSER.getValue(foods.type());
        if(previous!=null){
            if(!plugin.getName().equals(previous.getClass().getMethod("binaryParserOwner").invoke(previous)))throw new IllegalStateException("Another plugin owns Kitchen source food effects");
            previous.getClass().getMethod("activate",net.momirealms.craftengine.core.plugin.config.ConfigParser.class).invoke(previous,foods);
            resources.add(()->previous.getClass().getMethod("deactivate").invoke(previous));
        }else{
            var managed=new ict.minesunshineone.addons.plugin.ManagedConfigParser(plugin.getName(),foods);
            if(!net.momirealms.craftengine.core.plugin.CraftEngine.instance().packManager().registerConfigSectionParser(managed))throw new IllegalStateException("Cannot register Kitchen source food profiles");
            resources.add(managed::deactivate);
        }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot activate Kitchen food profiles",error); }
    }
    private void consume(LivingEntity actor, ItemStack food) { if (food.getType() == Material.MILK_BUCKET) effects.cure(actor);else foods.consume(actor,food); }
    private void after(LivingEntity actor, ItemStack food) {
        if (effects.has(actor.getUniqueId(), KitchenEffects.PRESERVATION)){FoodPreservation.nativeEffects(actor, food);foods.preserve(actor,food);}
    }
    @Override public Object callback(String name) {
        // A disabled owner can still host the shared dispatcher until the last addon releases it.
        if (consumption != null) switch (name) {
            case "dispatcher": return consumption.nativeDispatcher();
            case "nesting": return consumption.nativeNesting();
            case "gate": return consumption.nativeGate();
            case "consume": return consumption.nativeHandler();
        }
        if (closed || !plugin.isEnabled() || name.equals("tundra") && !effects.tundraNeeded()
                || name.equals("satiated") && !effects.satiatedNeeded()) return null;
        return callbacks.get(name);
    }
    @Override public void reload() { effects.reloadSettings(); }
    @Override public void close() {
        closed = true; RuntimeException failure = null;
        for (AutoCloseable resource : resources.reversed()) try { resource.close(); }
        catch (Exception error) { if (failure == null) failure = new IllegalStateException("Cannot close kitchen effects", error); else failure.addSuppressed(error); }
        resources.clear(); if (failure != null) throw failure;
    }
}
