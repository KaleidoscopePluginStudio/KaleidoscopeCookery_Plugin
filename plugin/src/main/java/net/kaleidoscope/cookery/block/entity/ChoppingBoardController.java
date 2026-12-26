package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.item.behavior.KitchenToolEnchantments;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.BlockStates;
import net.kaleidoscope.cookery.block.behavior.ChoppingBoardBehavior;

import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.Tag;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ApplianceFoodRegistry;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class ChoppingBoardController extends BlockEntityController {
    private static final float DISPLAY_HEIGHT = 0.625f;
    private static final float DROP_HEIGHT = DISPLAY_HEIGHT + 0.1f;
    private static final String DATA_KEY = "kaleidoscopecookery:chopping_board";
    private static final String K_BLOCK_ENTITY_TAG = "BlockEntityTag";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_STAGE = "stage";
    private static final String K_ITEM = "item";
    private static final String K_PROCESSING_PLAN = "processing_plan";
    private static final String K_PROCESSING_BLOCKED = "processing_blocked";

    private final ChoppingBoardBehavior behavior;
    private final ChoppingBoardElement element;
    private Item placedItem = Item.empty();
    // 当前切割阶段
    private int currentStage = 0;
    private CookingPlan cookingPlan;
    private boolean processingBlocked;
    private boolean removed;

    public ChoppingBoardController(BlockEntity blockEntity, ChoppingBoardBehavior behavior) {
        super(blockEntity);
        this.behavior = behavior;
        // 展示实体置于方块中心上方
        this.element = new ChoppingBoardElement(this, new WorldPosition(
                null, (float) super.blockEntity.pos.x() + 0.5f,
                (float) super.blockEntity.pos.y() + DISPLAY_HEIGHT,
                (float) super.blockEntity.pos.z() + 0.5f
        ));
    }

    public float facingYawRadians() {
        var facingProperty = behavior.getFacingProperty();
        if (facingProperty == null) {
            return 0f;
        }
        Direction f = BlockStates.value(super.blockEntity.blockState, facingProperty, facingProperty.defaultValue());
        int data2D = switch (f) {
            case WEST -> 1;
            case NORTH -> 2;
            case EAST -> 3;
            default -> 0;
        };
        float yaw = (float) Math.toRadians(data2D * 90);
        if (f == Direction.NORTH || f == Direction.SOUTH) {
            yaw += (float) Math.PI;
        }
        return yaw;
    }

    @Override
    public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(
            CEWorld world, ImmutableBlockState blockState) {
        return null;
    }

    public void refreshDynamicElement(BiConsumer<ChoppingBoardElement, Player> consumer) {
        TrackedPlayers.forEach(super.blockEntity, trackedPlayer -> consumer.accept(this.element, trackedPlayer));
    }

    public void refreshElementState() {
        this.element.prepareUpdate();
        refreshDynamicElement(ChoppingBoardElement::update);
    }

    public boolean isEmpty() {
        return currentStage == 0 || placedItem.isEmpty();
    }

    // 该物品是否允许放上砧板
    public boolean canChop(Item food) {
        return ApplianceFoodRegistry.instance().isAllowed(ApplianceType.CHOPPING_BOARD, food.id());
    }

    public Item placedItem() {
        return placedItem;
    }

    public int currentStage() {
        return currentStage;
    }

    public int workRequired() {
        CookingPlan plan = cookingPlan;
        return plan != null && plan.valid() && plan.matched() ? Math.max(1, plan.workRequired()) : 0;
    }

    // 当前阶段的展示模型 无料或配方没给模型时返回 null
    // 返回 null 不代表不显示 调用方会退回展示放上去的物品本身
    public String currentStageModel() {
        if (isEmpty()) {
            return null;
        }
        CookingPlan plan = cookingPlan;
        if (plan == null || !plan.valid() || !plan.matched()) {
            return null;
        }
        int idx = Math.min(currentStage, plan.workRequired()) - 1;
        if (idx < 0 || idx >= plan.choppingValues().size()) {
            return null;
        }
        return plan.choppingValues().get(idx);
    }

    public boolean place(Item food) {
        return place(food, null);
    }

    /** The source dispenser refuses ingredients which have no actual chopping recipe. */
    public boolean placeFromDispenser(Item food, Runnable debitOne) {
        return place(food, java.util.Objects.requireNonNull(debitOne));
    }

    private boolean place(Item food, Runnable debitOne) {
        if (!isEmpty() || !canChop(food)) {
            return false;
        }
        CookingPlan plan = FoodRecipeRegistry.instance().planChopping(food.id());
        if (!plan.valid() || (debitOne != null && !plan.matched())) return false;
        Item placed = food.copyWithCount(1);
        if (debitOne != null) debitOne.run();
        this.placedItem = placed;
        this.currentStage = 1;
        this.cookingPlan = plan;
        this.processingBlocked = false;
        refreshElementState();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        return true;
    }

    public CutResult cut() {
        return cut(1);
    }

    // A non-knife main hand can collect finished food but must not advance unfinished work.
    public CutResult cut(boolean advance) {
        return cut(advance ? 1 : 0);
    }

    private boolean cutting;
    public CutResult cut(int step) {
        return cut(step, null, new org.bukkit.inventory.ItemStack(org.bukkit.Material.AIR));
    }

    public CutResult cut(int step, org.bukkit.entity.Player user, org.bukkit.inventory.ItemStack tool) {
        if (cutting) return CutResult.NOTHING;
        cutting = true;
        try {
            if (step <= 0 || isEmpty() || processingBlocked || currentStage >= workRequired()) return advanceCut(step);
            var original = placedItem;
            int stage = currentStage;
            var copy = tool.clone();
            if (!new net.kaleidoscope.cookery.api.event.ChoppingBoardCutEvent.Pre(this, user, copy).callEvent()
                    || !blockEntity.isValid() || placedItem != original || currentStage != stage
                    || user != null && (!user.isValid() || !user.getInventory().getItemInMainHand().equals(copy))) return CutResult.NOTHING;
            var result = advanceCut(step);
            if (result == CutResult.ADVANCED) new net.kaleidoscope.cookery.api.event.ChoppingBoardCutEvent.Post(this, user, copy).callEvent();
            return result;
        } finally { cutting = false; }
    }

    private CutResult advanceCut(int step) {
        if (isEmpty() || processingBlocked) {
            return CutResult.NOTHING;
        }
        if (cookingPlan == null) cookingPlan = FoodRecipeRegistry.instance().planChopping(placedItem.id());
        if (!cookingPlan.valid()) {
            blockProcessing();
            return CutResult.NOTHING;
        }
        if (!cookingPlan.matched()) {
            return CutResult.NOTHING;
        }

        if (currentStage < cookingPlan.workRequired()) {
            int next = KitchenToolEnchantments.chopProgress(currentStage, cookingPlan.workRequired(), step);
            if (next == currentStage) return CutResult.NOTHING;
            currentStage = next;
            refreshElementState();
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
            return CutResult.ADVANCED;
        }

        java.util.List<Runnable> afterChop = CookeryExtensionRegistry.instance().beforeChop(this);
        var outputs = cookingPlan.buildOutputs();
        if (outputs.isEmpty()) {
            blockProcessing();
            return CutResult.NOTHING;
        }
        var results = outputs.get();
        clearBoard();
        for (Item result : results) {
            if (!result.isEmpty()) {
                DropUtils.dropAtHeight(super.blockEntity, result, DROP_HEIGHT);
            }
        }
        for (Runnable callback : afterChop) {
            callback.run();
        }
        return CutResult.FINISHED;
    }

    private void blockProcessing() {
        if (processingBlocked) return;
        processingBlocked = true;
        java.util.logging.Logger.getLogger(ChoppingBoardController.class.getName()).warning(
                "砧板配方快照无效或产物不可用，保留原料并暂停：" + blockEntity.pos);
        blockEntity.world.blockEntityChanged(blockEntity.pos);
    }

    public Item takeBack() {
        // The stored stage starts at 1, corresponding to the original's zero cuts.
        if (isEmpty() || currentStage != 1) {
            return Item.empty();
        }
        Item ret = placedItem;
        clearBoard();
        return ret;
    }

    private void clearBoard() {
        this.placedItem = Item.empty();
        this.currentStage = 0;
        this.cookingPlan = null;
        this.processingBlocked = false;
        refreshElementState();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
    }

    // 切割结果
    public enum CutResult { NOTHING, ADVANCED, FINISHED }

    @Override
    public boolean hasElement() {
        return true;
    }

    @Override
    public void gatherElements(Consumer<BlockEntityElement> consumer) {
        consumer.accept(element);
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        Item toDrop = this.placedItem;
        this.placedItem = Item.empty();
        this.currentStage = 0;
        this.cookingPlan = null;
        this.processingBlocked = false;
        if (!toDrop.isEmpty()) {
            DropUtils.dropOnRemove(super.blockEntity, toDrop);
        }
        super.onRemove();
    }

    @Override
    public void loadCustomDataFromItem(Item item) {
        Object nmsItem = item.minecraftItem();
        Tag tag = ItemStackUtils.saveMinecraftItemStackAsTag(nmsItem);
        if (tag instanceof CompoundTag compoundTag && compoundTag.containsKey(K_BLOCK_ENTITY_TAG)) {
            loadCustomData(compoundTag.getCompound(K_BLOCK_ENTITY_TAG));
        }
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        if (isEmpty()) {
            return;
        }
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        data.putInt(K_STAGE, currentStage);
        BlockEntityNbt.putItem(data, K_ITEM, placedItem);
        if (cookingPlan != null) data.put(K_PROCESSING_PLAN, cookingPlan.save());
        data.putBoolean(K_PROCESSING_BLOCKED, processingBlocked);
        tag.put(DATA_KEY, data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data == null) {
            return;
        }
        this.currentStage = data.getInt(K_STAGE, 0);
        this.placedItem = BlockEntityNbt.getItem(data, K_ITEM, BlockEntityNbt.dataVersion(data));
        if (this.placedItem.isEmpty()) {
            this.currentStage = 0;
        }
        cookingPlan = data.containsKey(K_PROCESSING_PLAN) ? CookingPlan.load(data.getCompound(K_PROCESSING_PLAN))
                : (placedItem.isEmpty() ? null : FoodRecipeRegistry.instance().planChopping(placedItem.id()));
        processingBlocked = data.getBoolean(K_PROCESSING_BLOCKED, false);
        this.element.refreshPackets();
    }
}
