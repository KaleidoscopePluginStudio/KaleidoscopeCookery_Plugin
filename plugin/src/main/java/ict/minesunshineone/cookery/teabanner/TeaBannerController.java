package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.World;

import java.util.function.Consumer;

final class TeaBannerController extends BlockEntityController {
    private static final String FACING_KEY = "kaleidoscopecookery:tea_banner_facing";

    private final TeaBannerBehavior behavior;
    private final TeaBannerElement element;
    private TeaBannerState content = TeaBannerState.DEFAULT;
    private Direction facing = Direction.NORTH;

    TeaBannerController(BlockEntity entity, TeaBannerBehavior behavior) {
        super(entity);
        this.behavior = behavior;
        this.element = new TeaBannerElement(this);
    }

    @Override
    public void onLoad() {
        if (blockEntity.world != null) {
            World world = (World) blockEntity.world.world().platformWorld();
            Direction pending = behavior.consumePendingFacing(world.getUID(), blockEntity.pos);
            if (pending != null && pending.axis().isHorizontal()) {
                this.facing = pending;
                markUnsaved();
            }
        }
    }

    TeaBannerState content() { return content; }
    Direction facing() { return facing; }

    private void markUnsaved() {
        if (blockEntity.world == null) return;
        var chunk = blockEntity.world.getChunkAtIfLoaded(blockEntity.pos.x() >> 4, blockEntity.pos.z() >> 4);
        if (chunk != null) chunk.setUnsaved(true);
    }

    void replace(TeaBannerState next) {
        content = next;
        markUnsaved();
        element.refresh();
        TrackedPlayers.forEach(blockEntity, element::update);
    }

    @Override public boolean hasElement() { return true; }
    @Override public void gatherElements(Consumer<BlockEntityElement> consumer) { consumer.accept(element); }
    @Override public void saveCustomData(CompoundTag tag) {
        content.intoBlock(tag);
        tag.putString(FACING_KEY, facing.name());
    }
    @Override public void loadCustomData(CompoundTag tag) {
        content = TeaBannerState.fromBlock(tag);
        facing = Direction.NORTH;
        String raw = tag.getString(FACING_KEY);
        if (raw != null && !raw.isEmpty()) {
            try {
                Direction parsed = Direction.valueOf(raw);
                if (parsed.axis().isHorizontal()) facing = parsed;
            } catch (IllegalArgumentException ignored) { }
        }
    }
    @Override public void loadCustomDataFromItem(Item item) { replace(TeaBannerState.fromItem(item)); }
}
