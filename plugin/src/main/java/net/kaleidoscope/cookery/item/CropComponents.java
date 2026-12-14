package net.kaleidoscope.cookery.item;

import java.util.Map;
import net.momirealms.craftengine.core.item.ItemBuildContext;
import net.momirealms.craftengine.core.item.network.NetworkItemBuildContext;
import net.momirealms.craftengine.core.item.network.NetworkItemData;
import net.momirealms.craftengine.core.item.processor.ComponentsProcessor;
import net.momirealms.craftengine.core.item.processor.ItemProcessorType;
import net.momirealms.craftengine.core.item.processor.ItemProcessors;
import net.momirealms.craftengine.core.item.processor.NetworkItemProcessor;
import net.momirealms.craftengine.core.plugin.config.ConfigValue;
import net.momirealms.craftengine.core.util.Key;

/** Opt in only the known literal crop payloads to CraftEngine's own constant-item path. */
public final class CropComponents implements NetworkItemProcessor {
    private static final String COMPOSTABLE = "minecraft:compostable";
    private static final Map<String, String> LOW = Map.of("layers", "minecraft:compostable/low");
    private static final Map<String, String> MEDIUM = Map.of("layers", "minecraft:compostable/medium");
    private static final Map<String, Object> EAT = Map.of("consume_seconds", 1.6, "animation", "eat");
    private static ItemProcessorType<NetworkItemProcessor> type;
    private final ComponentsProcessor delegate;

    private CropComponents(ComponentsProcessor delegate) {
        this.delegate = delegate;
    }

    public static void register() {
        if (type == null) {
            type = ItemProcessors.register(Key.of("kaleidoscopecookery:crop_components"), CropComponents::create);
        }
    }

    private static NetworkItemProcessor create(ConfigValue value) {
        ComponentsProcessor original = ComponentsProcessor.FACTORY.create(value);
        return isLiteralCrop(value.value()) ? new CropComponents(original) : original;
    }

    // Exact nested equality, not coercing getters: extra keys, expressions, custom data and
    // even unrecognised literal values must keep CE's normal per-context processing.
    private static boolean isLiteralCrop(Object value) {
        if (!(value instanceof Map<?, ?> data)) return false;
        if (data.size() == 1) {
            Object compost = data.get(COMPOSTABLE);
            return LOW.equals(compost) || MEDIUM.equals(compost);
        }
        if (data.size() != 2 && !(data.size() == 3 && MEDIUM.equals(data.get(COMPOSTABLE)))) return false;
        if (!EAT.equals(data.get("minecraft:consumable"))) return false;
        Object food = data.get("minecraft:food");
        return food(1, 0).equals(food) || food(2, 0).equals(food) || food(2, 2).equals(food);
    }

    private static Map<String, Object> food(int nutrition, int saturation) {
        return Map.of("nutrition", nutrition, "saturation", saturation, "can_always_eat", true);
    }

    @Override
    public boolean isConstant() {
        return true;
    }

    @Override
    public void apply(ItemBuildContext context) {
        delegate.apply(context);
    }

    @Override
    public void prepareNetworkItem(NetworkItemBuildContext context, NetworkItemData networkData) {
        delegate.prepareNetworkItem(context, networkData);
    }
}
