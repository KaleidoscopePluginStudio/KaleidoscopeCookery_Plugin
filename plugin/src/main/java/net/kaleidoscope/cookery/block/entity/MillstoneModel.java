package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;

import net.kaleidoscope.cookery.block.behavior.MillstoneBehavior;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

final class MillstoneModel {

    private final MillstoneBehavior behavior;

    MillstoneModel(MillstoneBehavior behavior) {
        this.behavior = behavior;
    }

    Object spawn(WorldPosition basePos, int entityId, UUID uuid) {
        return ItemDisplayPackets.at(basePos).spawn(entityId, uuid);
    }

    Object stick1Meta(int entityId, float baseYawRad, float angleY, int durationTicks) {
        return armMeta(entityId, InventoryUtils.createOrEmpty(behavior.stickItem), 0.9f, baseYawRad, angleY, durationTicks);
    }

    Object stick2Meta(int entityId, float baseYawRad, float angleY, int durationTicks) {
        return armMeta(entityId, InventoryUtils.createOrEmpty(behavior.stick2Item), 0.6f, baseYawRad, angleY, durationTicks);
    }

    private Object armMeta(int entityId, Item item, float height, float baseYawRad, float angleY, int durationTicks) {
        ItemDisplayPackets packets = ItemDisplayPackets.builder()
                .item(item)
                .translation(0f, height, 0f)
                .scale(1f, 1f, 1f)
                .leftRotation(MillstoneAnimation.armRotation(baseYawRad, angleY))
                .itemTransform((byte) 8);
        if (durationTicks > 0) packets.interpolation(durationTicks, 0);
        return packets.meta(entityId);
    }

    Object stoneMeta(int entityId, float baseYawRad, float angleY, int durationTicks) {
        Item stoneItem = InventoryUtils.createOrEmpty(behavior.stoneItem);
        Vector3f translation = MillstoneAnimation.stoneTranslation(baseYawRad, angleY);
        Quaternionf rotation = MillstoneAnimation.stoneRotation(baseYawRad, angleY);

        ItemDisplayPackets packets = ItemDisplayPackets.builder()
                .item(stoneItem)
                .translation(translation.x, translation.y, translation.z)
                .leftRotation(rotation)
                .scale(1f, 1f, 1f)
                .itemTransform((byte) 8);
        if (durationTicks > 0) {
            packets.interpolation(durationTicks, 0);
        }
        return packets.meta(entityId);
    }

    Object grindStaticMeta(int entityId, Item item) {
        return ItemDisplayPackets.builder()
                .item(item)
                .scale(0.65f)
                .itemTransform((byte) 8)
                .meta(entityId);
    }

    Object grindRotMeta(int entityId, int slot) {
        Vector3f translation = MillstoneAnimation.grindTranslation(slot);
        Quaternionf rotation = MillstoneAnimation.grindRotation(slot);
        return ItemDisplayPackets.builder()
                .translation(translation.x, translation.y, translation.z)
                .leftRotation(rotation)
                .meta(entityId);
    }
}