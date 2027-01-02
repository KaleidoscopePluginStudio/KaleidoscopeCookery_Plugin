package ict.minesunshineone.cookery.bambootray;

import net.kaleidoscope.lib.hud.BlockHudSnapshot;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.item.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Builds look-at HUD snapshots for {@link BambooTrayController} without widening internal visibility.
 */
public final class BambooTrayHud {
    private static final int ACCENT = 0xFFD4A75A;

    private BambooTrayHud() { }

    public static boolean matches(BlockEntityController controller) {
        return controller instanceof BambooTrayController;
    }

    public static BlockHudSnapshot snapshot(Player viewer, BlockEntity blockEntity) {
        BambooTrayController controller = blockEntity.controller.get(BambooTrayController.class, 0);
        if (controller == null) {
            return null;
        }
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                BlockHudSnapshot.tr("block.kaleidoscope_cookery.bamboo_tray", "竹匾"))
                .accentColor(ACCENT);
        int filled = 0;
        for (int i = 0; i < BambooTrayRules.SLOT_COUNT; i++) {
            Item item = controller.item(i);
            if (item == null || item.isEmpty()) {
                continue;
            }
            ItemStack stack = ItemStackUtils.getBukkitStack(item);
            if (stack != null && !stack.isEmpty()) {
                builder.gridItem(viewer, stack, item.count());
                filled++;
            }
        }
        if (filled == 0) {
            builder.subtitle("空");
        } else {
            builder.bottomCounter(filled + " / " + BambooTrayRules.SLOT_COUNT);
        }
        return builder.build();
    }
}
