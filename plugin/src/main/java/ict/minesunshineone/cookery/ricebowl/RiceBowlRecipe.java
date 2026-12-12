package ict.minesunshineone.cookery.ricebowl;

import ict.minesunshineone.cookery.dish.SourceDishQuality;
import net.kaleidoscope.cookery.recipe.DishQuality;
import net.kaleidoscope.cookery.recipe.FlexMatcher;
import net.momirealms.craftengine.core.item.*;
import net.momirealms.craftengine.core.item.recipe.*;
import net.momirealms.craftengine.core.item.recipe.input.*;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/** Source custom recipe: count matching slots, including quality on additional ingredients. */
public final class RiceBowlRecipe extends CustomShapelessRecipe {
    public static final Key ID = Key.of("kaleidoscopecookery:rice_bowl");
    private final Key serializerType;

    private RiceBowlRecipe(Key serializerType, CustomShapelessRecipe base) {
        super(base.id(), base.showNotification(), base.result(), base.visualResult(), base.group(), base.category(),
                base.ingredientsInUse(), base.functions(), base.hasCondition() ? base::canUse : null, true, false);
        this.serializerType = serializerType;
    }

    @Override
    public Key serializerType() {
        return this.serializerType;
    }

    @Override
    public boolean requiresInput() {
        return true;
    }

    @Override
    public boolean matches(RecipeInput source) {
        if (!(source instanceof CraftingInput input) || input.size() < 2) {
            return false;
        }
        int dishes = 0;
        int rice = 0;
        for (var item : input) {
            if (ingredientsInUse().get(0).test(item)) {
                dishes++;
            }
            if (ingredientsInUse().get(1).test(item)) {
                rice++;
            }
        }
        return dishes == 1 && rice == 1;
    }

    @Override
    public void takeInput(RecipeInput source, int ignore) {
        if (ignore >= 1 || !(source instanceof CraftingInput input) || !matches(input)) {
            return;
        }
        for (var item : input) {
            if (!item.isEmpty()) {
                item.item().shrink(1 - ignore);
            }
        }
    }

    @Override
    public Item assemble(RecipeInput source, ItemBuildContext context) {
        Item result = super.assemble(source, context);
        if (!(source instanceof CraftingInput input) || result.isEmpty()) {
            return result;
        }
        int best = 4;
        for (var item : input) {
            if (!item.isEmpty()) {
                best = Math.min(best, SourceDishQuality.read(item.item()));
            }
        }
        return best == 4 ? result : FlexMatcher.buildDish(result, DishQuality.values()[best]);
    }

    public static final class Serializer extends CustomShapelessRecipe.Serializer {
        private static final String KITCHEN_RICE = "kaleidoscopecookery:cooked_rice";
        private static final Key RICE_TAG = Key.of("c:foods/cooked_rice");
        private static final Key OPTIONAL_RICE = Key.of("farmersdelight:cooked_rice");

        private final Key serializerType;

        public Serializer() {
            this(ID);
        }

        public Serializer(Key serializerType) {
            this.serializerType = serializerType;
        }

        private static ConfigSection sourceRice(ConfigSection section) {
            // The packaged and already-installed stock selector is the stand-in for the source
            // tag. Do not reinterpret administrators' explicit alternate lists or predicates.
            var ingredients = section.get("ingredients");
            if (!(ingredients instanceof List<?> slots) || slots.size() != 2 || !KITCHEN_RICE.equals(slots.get(1))) {
                return section;
            }
            var manager = CraftEngine.instance().itemManager();
            var rice = new LinkedHashSet<String>();
            rice.add(KITCHEN_RICE);
            var nativeTag = Bukkit.getTag(Tag.REGISTRY_ITEMS, NamespacedKey.fromString(RICE_TAG.asString()), Material.class);
            if (nativeTag != null) {
                nativeTag.getValues().forEach(material -> rice.add(material.getKey().toString()));
            }
            manager.customItemIdsByTag(RICE_TAG).forEach(item -> rice.add(item.key().asString()));
            // The original common tag adds Farmer's Delight rice as optional even though
            // Farmer's Delight itself may omit the tag. Never invent an absent registry item.
            if (manager.getBuildableItem(OPTIONAL_RICE).isPresent()) {
                rice.add(OPTIONAL_RICE.asString());
            }
            var data = new LinkedHashMap<>(section.values());
            data.put("ingredients", List.of(slots.getFirst(), List.copyOf(rice)));
            return section.withSamePath(data);
        }

        @Override
        public CustomShapelessRecipe readConfig(Key id, ConfigSection section) {
            var base = super.readConfig(id, sourceRice(section));
            if (base.ingredientsInUse().size() != 2 || base.ingredientsInUse().stream().anyMatch(item -> item.count() != 1)) {
                throw new IllegalArgumentException("Rice-bowl recipes require one dish slot and one cooked-rice slot");
            }
            return new RiceBowlRecipe(this.serializerType, base);
        }
    }
}
