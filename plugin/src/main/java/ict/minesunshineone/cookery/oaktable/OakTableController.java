package ict.minesunshineone.cookery.oaktable;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.block.GridBlockController;
import net.momirealms.craftengine.core.block.entity.BlockEntity;

public final class OakTableController extends GridBlockController {
    public OakTableController(BlockEntity entity, KaleidoscopeCookeryPlugin plugin) {
        super(entity, plugin, OakTableStructure.delegate());
    }
}
