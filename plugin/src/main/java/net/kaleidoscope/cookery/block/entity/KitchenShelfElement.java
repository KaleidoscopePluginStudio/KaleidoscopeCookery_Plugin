package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.momirealms.craftengine.bukkit.entity.data.DisplayData;
import net.momirealms.craftengine.bukkit.util.ComponentUtils;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.display.Billboard;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundAddEntityPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundSetEntityDataPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityTypesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders up to 16 stored items on the kitchen shelf in the upstream 2x2x4 grid,
 * plus a front-facing TextDisplay badge (slot 16) showing the stored item count.
 */
final class KitchenShelfElement implements BlockEntityElement {
    private static final int MAX_DISPLAY_ITEMS = 16;
    private static final int TEXT_SLOT = MAX_DISPLAY_ITEMS;
    private static final byte DISPLAY_FIXED = 8;

    private final KitchenShelfController controller;
    private final ItemDisplaySet display = new ItemDisplaySet(MAX_DISPLAY_ITEMS + 1);

    KitchenShelfElement(KitchenShelfController controller) {
        this.controller = controller;
    }

    private static float facingYRot(Direction facing) {
        return switch (facing) {
            case SOUTH -> 0.0f;
            case WEST -> 90.0f;
            case NORTH -> 180.0f;
            case EAST -> 270.0f;
            default -> 180.0f;
        };
    }

    void refresh() {
        BlockPos pos = this.controller.pos();
        Direction facing = this.controller.facing();
        Item stored = this.controller.storedItem();
        int count = this.controller.storedCount();
        int displayCount = stored.isEmpty() || count <= 0 ? 0 : Math.min(MAX_DISPLAY_ITEMS, count);

        // Matches upstream KitchenShelfBlockEntityRender: rotation = facing.toYRot() + 180
        float rotationDeg = facingYRot(facing) + 180.0f;
        float rotationRad = (float) Math.toRadians(-rotationDeg);
        Quaternionf yawRot = new Quaternionf().rotateY(rotationRad);
        Quaternionf itemRot = new Quaternionf().rotateY(rotationRad).rotateX((float) Math.toRadians(45.0));

        this.display.batch(batch -> {
            for (int index = 0; index < MAX_DISPLAY_ITEMS; index++) {
                if (index >= displayCount) {
                    if (batch.spawn(index) != null) {
                        batch.clear(index);
                    }
                    continue;
                }
                int layer = index / 8;
                int slot = index % 8;
                int odd = slot / 2;
                float lx = (slot % 2 == 0) ? -0.25f : 0.25f;
                float ly = 0.7f + layer * -0.5f;
                float lz = 0.3f - odd * 0.2f;
                Vector3f rotated = yawRot.transform(new Vector3f(lx, ly, lz));
                WorldPosition at = new WorldPosition(null,
                        pos.x() + 0.5 + rotated.x,
                        pos.y() + rotated.y,
                        pos.z() + 0.5 + rotated.z);
                ItemDisplayPackets packets = ItemDisplayPackets.at(at)
                        .item(stored)
                        .scale(0.5f)
                        .itemTransform(DISPLAY_FIXED)
                        .leftRotation(itemRot);
                batch.setPackets(index,
                        packets.spawn(this.display.id(index), this.display.uuid(index)),
                        packets.meta(this.display.id(index)));
            }

            if (displayCount > 0) {
                double tx = pos.x() + 0.5 + facing.stepX() * 0.52;
                double ty = pos.y() + 0.48;
                double tz = pos.z() + 0.5 + facing.stepZ() * 0.52;
                Object textSpawn = ClientboundAddEntityPacketProxy.INSTANCE.newInstance(
                        this.display.id(TEXT_SLOT), this.display.uuid(TEXT_SLOT), tx, ty, tz,
                        0, 0, EntityTypesProxy.TEXT_DISPLAY, 0, Vec3Proxy.ZERO, 0);
                List<Object> dv = new ArrayList<>();
                Component label = Component.text("×" + count, NamedTextColor.WHITE);
                DisplayData.TextDisplayData.Text.addEntityData(ComponentUtils.adventureToMinecraft(label), dv);
                DisplayData.TextDisplayData.Scale.addEntityData(new Vector3f(0.45f, 0.45f, 0.45f), dv);
                DisplayData.TextDisplayData.BillboardConstraints.addEntityData(Billboard.FIXED.id(), dv);
                DisplayData.TextDisplayData.LeftRotation.addEntityData(
                        new Quaternionf().rotateY((float) Math.toRadians(-facingYRot(facing))), dv);
                DisplayData.TextDisplayData.BackgroundColor.addEntityData(0x66000000, dv);
                DisplayData.TextDisplayData.LineWidth.addEntityData(120, dv);
                DisplayData.TextDisplayData.Flags.addEntityData((byte) DisplayData.TextDisplayData.HAS_SHADOW, dv);
                Object textMeta = ClientboundSetEntityDataPacketProxy.INSTANCE.newInstance(this.display.id(TEXT_SLOT), dv);
                batch.setPackets(TEXT_SLOT, textSpawn, textMeta);
            } else if (batch.spawn(TEXT_SLOT) != null) {
                batch.clear(TEXT_SLOT);
            }
        });
    }

    @Override
    public void activate() {
        refresh();
    }

    @Override
    public void show(Player player) {
        this.display.show(player);
    }

    @Override
    public void update(Player player) {
        this.display.update(player);
    }

    @Override
    public void hide(Player player) {
        this.display.hide(player);
    }
}
