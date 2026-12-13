package ict.minesunshineone.cookery.oaktable;

import java.lang.reflect.Method;
import net.kaleidoscope.lib.block.GridBlockItemBehavior;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;

public final class OakTableItemBehavior extends GridBlockItemBehavior {
    private final Method border, within, mayUse;
    private final Object up;
    public OakTableItemBehavior() {
        super(Key.of(OakTableStructure.ID), OakTableStructure.delegate());
        try {
            Class<?> pos = Class.forName("net.minecraft.core.BlockPos"), direction = Class.forName("net.minecraft.core.Direction");
            border = Class.forName("net.minecraft.world.level.Level").getMethod("getWorldBorder");
            within = Class.forName("net.minecraft.world.level.border.WorldBorder").getMethod("isWithinBounds", pos);
            mayUse = Class.forName("net.minecraft.world.entity.player.Player").getMethod("mayUseItemAt", pos, direction, Class.forName("net.minecraft.world.item.ItemStack"));
            up = direction.getField("UP").get(null);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Table placement API changed", error); }
    }

    @Override protected boolean nativeCheck(BlockPlaceContext context, Object rawPos) {
        var player = context.getPlayer();
        try {
            Object bounds = border.invoke(context.getLevel().minecraftWorld());
            return (boolean) within.invoke(bounds, rawPos) && (player == null || (boolean) mayUse.invoke(
                    player.minecraftPlayer(), rawPos, up, context.getItem().minecraftItem()));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check table placement", error);
        }
    }
}
