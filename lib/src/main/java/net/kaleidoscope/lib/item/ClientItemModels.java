package net.kaleidoscope.lib.item;

import java.util.Optional;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.item.network.ItemPacketSource;
import net.momirealms.craftengine.core.item.network.NetworkItemBuildContext;
import net.momirealms.craftengine.core.item.processor.ItemModelProcessor;
import net.momirealms.craftengine.core.item.processor.NetworkItemProcessor;
import net.momirealms.craftengine.core.item.processor.OverwritableItemModelProcessor;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;

/**
 * Resolves a CraftEngine item's constant client-bound model without running player-dependent processors.
 */
public final class ClientItemModels {
    private ClientItemModels() { }

    public static Optional<String> resolve(Item source) {
        ItemDefinition definition = source.getDefinitionOrNull();
        NetworkItemBuildContext context = new NetworkItemBuildContext(
                null, source.copy(), ContextHolder.empty(), ItemPacketSource.GENERIC);
        if (definition != null) {
            for (NetworkItemProcessor processor : definition.clientBoundProcessors()) {
                if (processor instanceof OverwritableItemModelProcessor || processor instanceof ItemModelProcessor) {
                    processor.applyNetworkItem(context, null);
                }
            }
        }
        return context.item().hasNonDefaultComponent(DataComponentKeys.ITEM_MODEL)
                ? context.item().itemModel()
                : Optional.empty();
    }
}
