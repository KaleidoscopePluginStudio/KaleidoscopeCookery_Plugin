package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;

import java.util.function.Consumer;

final class TeaBannerController extends BlockEntityController {
    private final TeaBannerElement element;
    private TeaBannerState content = TeaBannerState.DEFAULT;

    TeaBannerController(BlockEntity entity) {
        super(entity);
        this.element = new TeaBannerElement(this);
    }
    TeaBannerState content() { return content; }
    void replace(TeaBannerState next) {
        content = next;
        var chunk = blockEntity.world.getChunkAtIfLoaded(blockEntity.pos.x() >> 4, blockEntity.pos.z() >> 4);
        if (chunk != null) chunk.setUnsaved(true);
        element.refresh();
        TrackedPlayers.forEach(blockEntity, element::update);
    }
    @Override public boolean hasElement() { return true; }
    @Override public void gatherElements(Consumer<BlockEntityElement> consumer) { consumer.accept(element); }
    @Override public void saveCustomData(CompoundTag tag) { content.intoBlock(tag); }
    @Override public void loadCustomData(CompoundTag tag) { content = TeaBannerState.fromBlock(tag); }
    @Override public void loadCustomDataFromItem(Item item) { replace(TeaBannerState.fromItem(item)); }
}
