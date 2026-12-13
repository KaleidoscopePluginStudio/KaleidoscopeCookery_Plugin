package net.kaleidoscope.cookery.block.entity;

import java.util.UUID;
import net.kaleidoscope.cookery.api.MillstoneAnimals;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.UUIDUtils;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.libraries.nbt.Tag;

/**
 * NBT persistence codec for {@link MillstoneController} grinding slots, output buffer, and animal puller state.
 */
final class MillstoneInventoryCodec {
    private static final String DATA_KEY = "kaleidoscopecookery:millstone";
    private static final String K_ANIMATING = "animating";
    private static final String K_ORBIT_ANGLE = "orbit_angle";
    private static final String K_CURRENT_ANGLE = "current_angle";
    private static final String K_ANIM_SECONDS = "anim_seconds";
    private static final String K_RAW_TICK = "raw_tick";
    private static final String K_ANIMAL_UUID = "animal_uuid";
    private static final String K_ANIMAL_WAS_AI = "animal_was_ai";
    private static final String K_ANIMAL_HAD_GRAVITY = "animal_had_gravity";
    private static final String K_SOURCE_ORBIT = "source_orbit";
    private static final String K_SOURCE_WORK_PERIOD = "source_work_period";
    private static final String K_SOURCE_BATCH_PERIOD = "source_batch_period";
    private static final String K_LEAD_ESCROWED = "lead_escrowed";
    private static final String K_GRIND_ITEMS = "grind_items";
    private static final String K_OUTPUT_ITEMS = "output_items";
    private static final String K_GRIND_DATA_VERSION = "grind_data_version";
    private static final String K_SLOT = "slot";
    private static final String K_ITEM = "item";
    private static final String K_PROGRESS = "progress_degrees";
    private static final String K_ROTATIONS = "rotations";
    private static final String K_PROCESSING_PLAN = "processing_plan";
    private static final String K_PROCESSING_BLOCKED = "processing_blocked";

    private MillstoneInventoryCodec() { }

    static void save(MillstoneController controller, CompoundTag tag) {
        MillstoneAnimalDriver driver = controller.animalDriver;
        CompoundTag data = new CompoundTag();
        data.putBoolean(K_ANIMATING, controller.animating);
        data.putFloat(K_ORBIT_ANGLE, controller.orbitAngle);
        data.putFloat(K_CURRENT_ANGLE, controller.currentAngle % 360f);
        data.putFloat(K_ANIM_SECONDS, driver.currentSeconds);
        data.putInt(K_RAW_TICK, controller.rawTick);
        data.putInt(K_SOURCE_WORK_PERIOD, driver.sourceWorkPeriod);
        data.putInt(K_SOURCE_BATCH_PERIOD, driver.sourceBatchPeriod);

        UUID animalId = driver.pullingAnimalId != null ? driver.pullingAnimalId : driver.pendingAnimalUUID;
        if (animalId != null) {
            data.putIntArray(K_ANIMAL_UUID, UUIDUtils.uuidToIntArray(animalId));
            data.putBoolean(K_ANIMAL_WAS_AI, driver.pullingAnimalId != null ? driver.animalWasAI : driver.savedAnimalWasAI);
            data.putBoolean(K_ANIMAL_HAD_GRAVITY, driver.pullingAnimalId != null ? driver.animalHadGravity : driver.savedAnimalHadGravity);
            data.putBoolean(K_SOURCE_ORBIT, driver.sourceOrbit);
            data.putBoolean(K_LEAD_ESCROWED, driver.leadEscrowed);
        }

        ListTag grindTag = new ListTag();
        for (int i = 0; i < MillstoneController.GRIND_SLOTS; i++) {
            Tag itemTag = BlockEntityNbt.itemTag(controller.grindItems[i]);
            if (itemTag == null) {
                continue;
            }
            CompoundTag e = new CompoundTag();
            e.putInt(K_SLOT, i);
            e.put(K_ITEM, itemTag);
            e.putFloat(K_PROGRESS, controller.grindDegrees[i]);
            e.putInt(K_ROTATIONS, controller.requiredRotations[i]);
            if (controller.cookingPlans[i] != null) {
                e.put(K_PROCESSING_PLAN, controller.cookingPlans[i].save());
            }
            e.putBoolean(K_PROCESSING_BLOCKED, controller.processingBlocked[i]);
            grindTag.add(e);
        }
        data.put(K_GRIND_ITEMS, grindTag);
        if (!controller.outputs.isEmpty()) {
            data.put(K_OUTPUT_ITEMS, BlockEntityNbt.saveSlots(controller.outputs.snapshot()));
        }
        data.putInt(K_GRIND_DATA_VERSION, VersionHelper.WORLD_VERSION);
        tag.put(DATA_KEY, data);
    }

    static void load(MillstoneController controller, CompoundTag tag) {
        MillstoneAnimalDriver driver = controller.animalDriver;
        driver.resetLoadedState();
        controller.animating = false;
        for (int i = 0; i < MillstoneController.GRIND_SLOTS; i++) {
            controller.grindItems[i] = Item.empty();
            controller.grindDegrees[i] = 0f;
            controller.requiredRotations[i] = 0;
            controller.cookingPlans[i] = null;
            controller.processingBlocked[i] = false;
        }
        controller.filledSlots = 0;
        controller.outputs.clear();

        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data == null) {
            return;
        }
        controller.animating = data.getBoolean(K_ANIMATING, false);
        controller.orbitAngle = data.getFloat(K_ORBIT_ANGLE, 0f);
        controller.currentAngle = data.getFloat(K_CURRENT_ANGLE, 0f);
        driver.currentSeconds = data.getFloat(K_ANIM_SECONDS, (float) MillstoneAnimals.PLAYER_SECONDS);
        controller.rawTick = data.getInt(K_RAW_TICK, 0);
        driver.sourceWorkPeriod = Math.max(1, data.getInt(K_SOURCE_WORK_PERIOD, MillstoneAnimalDriver.SOURCE_UNBOUND_WORK_TICKS));
        driver.sourceBatchPeriod = Math.max(1, data.getInt(K_SOURCE_BATCH_PERIOD, MillstoneAnimalDriver.SOURCE_UNBOUND_WORK_TICKS));

        int[] animalUuid = data.getIntArray(K_ANIMAL_UUID);
        if (controller.animating && animalUuid != null && animalUuid.length == 4) {
            driver.pendingAnimalUUID = UUIDUtils.uuidFromIntArray(animalUuid);
            driver.savedAnimalWasAI = data.getBoolean(K_ANIMAL_WAS_AI, true);
            driver.savedAnimalHadGravity = data.getBoolean(K_ANIMAL_HAD_GRAVITY, true);
            driver.sourceOrbit = data.getBoolean(K_SOURCE_ORBIT, false);
            driver.leadEscrowed = data.getBoolean(K_LEAD_ESCROWED, false);
        } else {
            controller.animating = false;
        }

        int gdv = data.getInt(K_GRIND_DATA_VERSION, Config.itemDataFixerUpperFallbackVersion());
        ListTag outputTag = data.getList(K_OUTPUT_ITEMS);
        if (outputTag != null) {
            Item[] slots = new Item[MillstoneOutputBuffer.SLOTS];
            BlockEntityNbt.loadSlots(outputTag, gdv, slots);
            controller.outputs.restore(slots);
        }
        ListTag grindTag = data.getList(K_GRIND_ITEMS);
        if (grindTag != null) {
            for (Tag t : grindTag) {
                if (!(t instanceof CompoundTag e)) {
                    continue;
                }
                int slot = e.getInt(K_SLOT, -1);
                if (slot < 0 || slot >= MillstoneController.GRIND_SLOTS) {
                    continue;
                }
                Object nms = ItemStackUtils.parseMinecraftItem(e.getCompound(K_ITEM), gdv);
                Item loaded = nms == null ? Item.empty() : ItemStackUtils.wrap(nms);
                if (ItemUtils.isEmpty(loaded)) {
                    continue;
                }
                if (controller.grindItems[slot].isEmpty()) {
                    controller.filledSlots++;
                }
                controller.grindItems[slot] = loaded;
                float progress = e.getFloat(K_PROGRESS, 0f);
                controller.grindDegrees[slot] = Float.isFinite(progress) ? Math.max(0, progress) : 0;
                controller.requiredRotations[slot] = Math.max(1, e.getInt(K_ROTATIONS, controller.behavior().grindRotations));
                controller.cookingPlans[slot] = e.containsKey(K_PROCESSING_PLAN)
                        ? CookingPlan.load(e.getCompound(K_PROCESSING_PLAN))
                        : FoodRecipeRegistry.instance().planAccurate(
                                ApplianceType.MILLSTONE, loaded.id(), controller.requiredRotations[slot])
                                .withWorkRequired(controller.requiredRotations[slot]);
                if (controller.cookingPlans[slot].valid()) {
                    controller.requiredRotations[slot] = Math.max(1, controller.cookingPlans[slot].workRequired());
                }
                controller.processingBlocked[slot] = e.getBoolean(K_PROCESSING_BLOCKED, false);
            }
        }
    }
}
