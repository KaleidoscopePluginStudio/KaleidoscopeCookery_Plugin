package net.kaleidoscope.cookery.block.entity;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacketProxy;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;

public final class SteamerElement implements BlockEntityElement {
    private static final int SLOTS = 8;

    private final SteamerController controller;
    private final WorldPosition basePos;
    private final ItemDisplaySet display = new ItemDisplaySet(SLOTS);

    private int lastVisibleMask;
    private int currentVisibleMask;

    public SteamerElement(@NotNull SteamerController controller, @NotNull WorldPosition position) {
        this.controller = controller;
        this.basePos = position;
        refreshMetaPackets();
    }

    private void refreshMetaPackets() {
        Item[] items = controller.getItems();
        for (int i = 0; i < SLOTS; i++) {
            if (!items[i].isEmpty()) {
                float xOffset = (i % 2) * 0.3f - 0.15f;
                float yOffset = (i / 4) * 0.5f + 0.15f + (i % 4) * 0.01f;
                float zOffset = ((i / 2) % 2) * 0.3f - 0.15f;

                ItemDisplayPackets packets = ItemDisplayPackets.at(basePos)
                        .item(ict.minesunshineone.cookery.recipe.IngredientModels.STEAMER.display(items[i]))
                        .scale(0.5f)
                        .translation(xOffset, yOffset, zOffset)
                        .leftRotation(new Quaternionf().rotateX((float) Math.toRadians(-90)))
                        .itemTransform((byte) 8);

                display.setPackets(i, packets.spawn(display.id(i), display.uuid(i)), packets.meta(display.id(i)));
            } else {
                display.clear(i);
            }
        }
    }

    public void prepareUpdate() {
        lastVisibleMask = currentVisibleMask;
        currentVisibleMask = 0;
        if (!controller.isCovered()) {
            Item[] items = controller.getItems();
            for (int i = 0; i < SLOTS; i++) if (!items[i].isEmpty()) currentVisibleMask |= 1 << i;
        }
        refreshMetaPackets();
    }

    @Override
    public void update(@NotNull Player player) {
        IntList removed = new IntArrayList();
        for (int i = 0; i < SLOTS; i++) {
            int bit = 1 << i;
            boolean existed = (lastVisibleMask & bit) != 0;
            if ((currentVisibleMask & bit) == 0) {
                if (existed) removed.add(display.id(i));
            } else if (!existed) {
                display.showSlot(player, i);
            } else if (display.meta(i) != null) {
                player.sendPacket(display.meta(i), false);
            }
        }
        if (!removed.isEmpty()) player.sendPacket(ClientboundRemoveEntitiesPacketProxy.INSTANCE.newInstance(removed), false);
    }

    @Override
    public void show(@NotNull Player player) {
        for (int i = 0; i < SLOTS; i++) if ((currentVisibleMask & (1 << i)) != 0) display.showSlot(player, i);
    }

    @Override
    public void hide(@NotNull Player player) {
        display.removeAll(player);
    }
}
