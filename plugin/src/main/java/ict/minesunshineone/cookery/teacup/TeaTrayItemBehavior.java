package ict.minesunshineone.cookery.teacup;

import net.kaleidoscope.lib.block.GuardedBlockItemBehavior;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;

public final class TeaTrayItemBehavior extends GuardedBlockItemBehavior {
    private final boolean empty;

    public TeaTrayItemBehavior(Key block, Key item, boolean empty) {
        super(item, block);
        this.empty = empty;
    }

    @Override
    protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) {
        // One placed item cannot fabricate extra cups or tea through item block_state data.
        return TeaTrayBehavior.initialCounts(state, empty);
    }
}
