package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.block.behavior.SteamerBehavior;

import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.BlockStates;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.Tag;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ApplianceFoodRegistry;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.FoodRecipeResult;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import org.bukkit.Particle;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.Random;

public class SteamerController extends BlockEntityController {
    public static final String DATA_KEY = "kaleidoscopecookery:steamer";
    private static final String K_BLOCK_ENTITY_TAG = "BlockEntityTag";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_SEED = "seed";
    private static final String K_HAS_LID = "has_lid";
    private static final String K_LIT_LEVEL = "lit_level";
    private static final String K_ITEMS = "items";
    private static final String K_ITEM_SLOTS = "item_slots";
    private static final String K_COOKING_PROGRESS = "cooking_progress";
    private static final String K_COOKING_TIME = "cooking_time";
    private static final String K_COOKING_PLANS = "cooking_plans";
    private static final String K_BLOCKED = "completion_blocked";
    private static final int MAX_LIT_LEVEL = 4;
    private static final int SLOTS = 8;
    private final SteamerBehavior behavior;
    private final int[] cookingProgress = new int[SLOTS];
    private final int[] cookingTime = new int[SLOTS];
    private final CookingPlan[] cookingPlans = new CookingPlan[SLOTS];
    private final boolean[] completionBlocked = new boolean[SLOTS];
    private final Item[] items = new Item[SLOTS];
    private final Random random = new Random();
    private int itemCount = 0;
    private final SteamerElement element;
    private boolean hasLid = false;
    private boolean wasCovered = false;
    private long seed = System.currentTimeMillis();
    private int tickCounter;
    private int particleTick = 0;
    private int dirtyTick;
    private boolean progressDirty;
    private boolean aboveSteamerCache;
    private boolean needsPlanHydration;
    private boolean environmentInitialized;
    private int litLevel = 0;
    private boolean fallingAway = false;
    private boolean skipFoodDrop = false;
    private final SleepingBlockEntityTicker<SteamerController> ticker =
            new SleepingBlockEntityTicker<>((w, pos, state, controller) -> controller.tick());

    public SteamerController(BlockEntity blockEntity, SteamerBehavior behavior) {
        super(blockEntity);
        this.behavior = behavior;
        this.dirtyTick = Math.floorMod(blockEntity.pos.x() * 31 + blockEntity.pos.z(), 20);
        this.particleTick = Math.floorMod(blockEntity.pos.x() * 31 + blockEntity.pos.z(), Math.max(1, behavior.particleInterval));
        Arrays.fill(this.items, Item.empty());
        this.element = new SteamerElement(this, new WorldPosition(
                null, super.blockEntity.pos.x() + 0.5,
                super.blockEntity.pos.y(),
                super.blockEntity.pos.z() + 0.5
        ));
    }

    @Override
    public void onLoad() {
        var state = blockEntity.blockState;
        var pos = blockEntity.pos;
        var chunk = blockEntity.world.getChunkAtIfLoaded(pos.x() >> 4, pos.z() >> 4);
        // Older saves have a controller but no entry in CE's persisted constant renderer list.
        // Only repair during chunk activation: live placement installs its renderer AFTER onLoad.
        if (chunk != null && !chunk.isActivated() && state.hasConstantBlockEntityRenderer()
                && !chunk.hasConstantBlockEntityRenderer(pos) && chunk.getBlockState(pos) == state
                && chunk.addConstantBlockEntityRenderer(pos, state) != null) {
            chunk.setUnsaved(true);
        }
        hasLid = BlockStates.value(state, behavior.getHasLidProperty(), hasLid);
        if (itemCount > 0) refreshElementState();
        this.ticker.wakeUp();
    }

    @Override
    public void preBlockStateChange(ImmutableBlockState newState) {
        // Neighbor updates can fold the lid without going through the player's lid action.
        boolean wasDouble = isDouble(blockEntity.blockState);
        hasLid = BlockStates.value(newState, behavior.getHasLidProperty(), hasLid);
        onEnvironmentChanged();
        if (wasDouble != isDouble(newState)) {
            wakeAbove();
        }
    }

    public void onEnvironmentChanged() {
        this.environmentInitialized = false;
        this.ticker.wakeUp();
    }

    @Override
    public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(
            CEWorld world, ImmutableBlockState blockState) {
        return createTickerHelper(this.ticker);
    }

    public void refreshDynamicElement(BiConsumer<SteamerElement, Player> consumer) {
        TrackedPlayers.forEach(blockEntity, player -> {
            if (player.isDynamicBlockEntityVisible(blockEntity.pos)) consumer.accept(element, player);
        });
    }

    public void refreshElementState() {
        // Remember the frame actually sent, even if a stack was added and removed between ticks.
        wasCovered = isCovered();
        element.prepareUpdate(wasCovered);
        refreshDynamicElement(SteamerElement::update);
    }

    public void tick() {
        hydrateLegacyPlans();
        int envInterval = (this.itemCount == 0 && this.litLevel == 0) ? 20 : 5;
        if (!environmentInitialized || ++tickCounter >= envInterval) {
            tickCounter = environmentInitialized ? 0 : Math.floorMod(super.blockEntity.pos.x() * 31 + super.blockEntity.pos.z(), envInterval);
            environmentInitialized = true;
            aboveSteamerCache = isAboveSteamer();
            updateLitLevel();
        }
        boolean aboveSteamer = aboveSteamerCache;
        boolean currentlyCovered = hasLid || aboveSteamer;
        if (currentlyCovered != wasCovered) {
            refreshElementState();
            flushProgress();
        }

        particleTick++;
        if (particleTick % behavior.particleInterval == 0 && Particles.applianceEnabled()) {
            for (int i = 0; i < SLOTS; i++) {
                if (cookingTime[i] == -1) {
                    makeRipeParticles();
                    break;
                }
            }
        }
        if (litLevel > 0) {
            cookingTick(aboveSteamer);
        } else {
            cooldownTick();
        }
        if (++dirtyTick >= 20) {
            dirtyTick = 0;
            if (progressDirty) {
                flushProgress();
            }
        }
        if (canSleep()) {
            this.ticker.sleep();
        }
    }

    private boolean canSleep() {
        if (!environmentInitialized || litLevel > 0 || needsPlanHydration || progressDirty) {
            return false;
        }
        for (int i = 0; i < SLOTS; i++) {
            if (cookingProgress[i] > 0 || cookingTime[i] == -1) {
                return false;
            }
        }
        return true;
    }

    private void wakeAbove() {
        if (super.blockEntity.world == null) {
            return;
        }
        BlockPos abovePos = new BlockPos(super.blockEntity.pos.x, super.blockEntity.pos.y + 1, super.blockEntity.pos.z);
        BlockEntity aboveEntity = super.blockEntity.world.getBlockEntityAtIfLoaded(abovePos);
        if (aboveEntity != null) {
            SteamerController aboveController = aboveEntity.controller.get(SteamerController.class, this.behavior.getControllerId());
            if (aboveController != null) {
                aboveController.onEnvironmentChanged();
            }
        }
    }

    private void hydrateLegacyPlans() {
        if (!needsPlanHydration) return;
        needsPlanHydration = false;
        boolean changed = false;
        for (int i = 0; i < SLOTS; i++) {
            if (cookingTime[i] > 0 && cookingPlans[i] == null && !items[i].isEmpty()) {
                cookingPlans[i] = FoodRecipeRegistry.instance()
                        .planAccurate(ApplianceType.STEAMER, items[i].id(), cookingTime[i])
                        .withWorkRequired(cookingTime[i]);
                changed = true;
            }
        }
        if (changed) super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
    }

    private void updateLitLevel() {
        int previousLitLevel = this.litLevel;
        Object level = super.blockEntity.world.world().minecraftWorld();
        Object belowPos = LocationUtils.below(LocationUtils.toBlockPos(super.blockEntity.pos));
        int nextLitLevel = 0;

        if (HeatSourceUtils.isHeatSource(level, belowPos)) {
            nextLitLevel = MAX_LIT_LEVEL;
        } else {
            Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowPos);
            Optional<ImmutableBlockState> optionalCustomState = BlockStateUtils.getOptionalCustomBlockState(belowState);

            if (optionalCustomState.isPresent()) {
                ImmutableBlockState belowCustomState = optionalCustomState.get();
                if (belowCustomState.owner().value() == super.blockEntity.blockState.owner().value()) {
                    SteamerBehavior belowBehavior = belowCustomState.behavior().getFirst(SteamerBehavior.class);
                    if (belowBehavior != null && isDouble(belowCustomState)) {
                        // 下层是双层蒸笼时 火力按层向上递减传导
                        BlockPos ceBelowPos = new BlockPos(
                                super.blockEntity.pos.x, super.blockEntity.pos.y - 1, super.blockEntity.pos.z);
                        BlockEntity belowEntity = super.blockEntity.world.getBlockEntityAtIfLoaded(ceBelowPos);
                        if (belowEntity != null) {
                            SteamerController belowController = belowEntity.controller.get(SteamerController.class, belowBehavior.getControllerId());
                            if (belowController != null) {
                                nextLitLevel = Math.max(belowController.getLitLevel() - 1, 0);
                            }
                        }
                    }
                }
            }
        }
        this.litLevel = nextLitLevel;
        if (previousLitLevel > 0 && this.litLevel == 0) {
            flushProgress();
        }
        if (this.litLevel != previousLitLevel) {
            wakeAbove();
        }
    }

    private void cookingTick(boolean aboveIsSteamer) {
        if (!aboveIsSteamer) {
            makeCookingParticles();
            if (!this.hasLid) {
                return;
            }
        }

        boolean stateChanged = false;
        for (int i = 0; i < SLOTS; i++) {
            if (items[i].isEmpty() || cookingTime[i] <= 0 || completionBlocked[i]) {
                continue;
            }
            CookingPlan plan = cookingPlans[i];
            if (plan == null || !plan.valid()) {
                blockCompletion(i);
                stateChanged = true;
                continue;
            }
            cookingProgress[i]++;
            progressDirty = true;
            if (cookingProgress[i] >= cookingTime[i]) {
                Optional<FoodRecipeResult> recipeResult = plan.matched() ? plan.buildResult() : Optional.empty();
                if (plan.matched() && recipeResult.isEmpty()) {
                    blockCompletion(i);
                    stateChanged = true;
                    continue;
                }
                Item resultItem = recipeResult.map(fr -> fr.item().copyWithCount(fr.count())).orElse(items[i]);
                if (!resultItem.isEmpty()) {
                    items[i] = resultItem;
                    cookingTime[i] = -1;
                    cookingProgress[i] = 0;
                    stateChanged = true;
                }
            }
        }
        if (stateChanged) {
            this.refreshElementState();
            progressDirty = false;
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    private void cooldownTick() {
        for (int i = 0; i < SLOTS; i++) {
            if (cookingProgress[i] > 0) {
                cookingProgress[i] = Math.max(0, cookingProgress[i] - 2);
                progressDirty = true;
            }
        }
    }

    private void flushProgress() {
        if (progressDirty) {
            progressDirty = false;
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    private void blockCompletion(int slot) {
        completionBlocked[slot] = true;
        var plugin = KaleidoscopeCookeryPlugin.instance();
        if (plugin != null) plugin.getLogger().warning("Steamer cooking paused at " + blockEntity.pos
                + " (slot " + slot + "): saved recipe or result is unavailable; input retained.");
    }

    public int capacity() {
        return isDouble(super.blockEntity.blockState) ? SLOTS : SLOTS / 2;
    }

    public boolean hasSpace() {
        return emptySlot() != -1;
    }

    public boolean canSteam(Item food) {
        return ApplianceFoodRegistry.instance().isAllowed(ApplianceType.STEAMER, food.id());
    }

    public boolean tryAddOne(Item food) {
        return FoodRecipeRegistry.instance().readSnapshot(() -> tryAddOneInSnapshot(food));
    }

    private int emptySlot() {
        for (int i = 0; i < capacity(); i++) {
            if (items[i].isEmpty()) return i;
        }
        return -1;
    }

    private boolean tryAddOneInSnapshot(Item food) {
        int slot = emptySlot();
        if (slot < 0 || !canSteam(food)) return false;
        var plan = FoodRecipeRegistry.instance().planAccurate(ApplianceType.STEAMER, food.id(), behavior.cookingTime);
        if (!plan.valid()) return false;
        setCookingSlot(slot, food.copyWithCount(1), plan);
        contentsChanged();
        return true;
    }

    private void setCookingSlot(int slot, Item item, CookingPlan plan) {
        items[slot] = item;
        cookingProgress[slot] = 0;
        cookingPlans[slot] = plan;
        cookingTime[slot] = plan.workRequired();
        completionBlocked[slot] = false;
        itemCount++;
    }

    public boolean canLoadPrefilledLayer(int first) {
        if ((first != 0 && first != SourcePrefilledSteamer.LAYER_SIZE) || first + SourcePrefilledSteamer.LAYER_SIZE > SLOTS) return false;
        for (int i = first; i < first + SourcePrefilledSteamer.LAYER_SIZE; i++) {
            if (!items[i].isEmpty()) return false;
        }
        return true;
    }

    /** No slot is changed unless the exact target layer is available. */
    public boolean loadPrefilledLayer(SourcePrefilledSteamer.Prepared batch, int first) {
        if (batch == null || first + SourcePrefilledSteamer.LAYER_SIZE > capacity() || !canLoadPrefilledLayer(first)) return false;
        Item[] copies = new Item[SourcePrefilledSteamer.LAYER_SIZE];
        for (int i = 0; i < copies.length; i++) copies[i] = batch.ingredient().copyWithCount(1);
        for (int i = 0; i < copies.length; i++) setCookingSlot(first + i, copies[i], batch.plan());
        contentsChanged();
        return true;
    }

    private void contentsChanged() {
        refreshElementState();
        this.ticker.wakeUp();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
    }

    public List<Item> takeFoods() {
        var taken = new ArrayList<Item>(capacity());
        for (int slot = 0; slot < capacity(); slot++) {
            if (items[slot].isEmpty()) continue;
            taken.add(items[slot]);
            items[slot] = Item.empty();
            cookingTime[slot] = cookingProgress[slot] = 0;
            cookingPlans[slot] = null;
            completionBlocked[slot] = false;
        }
        if (!taken.isEmpty()) {
            itemCount -= taken.size();
            contentsChanged();
        }
        return taken;
    }

    public Item packLayer(Item basket, int layer) {
        int offset = layer * SteamerLayerItem.SLOTS;
        if (fallingAway || layer < 0 || layer > 1 || offset >= capacity()) return Item.empty();
        if (skipFoodDrop) return basket;
        var slots = new ArrayList<SteamerLayerItem.Slot>();
        for (int index = 0; index < SteamerLayerItem.SLOTS; index++) {
            int slot = index + offset;
            if (!items[slot].isEmpty()) slots.add(new SteamerLayerItem.Slot(index, items[slot], cookingTime[slot],
                    cookingProgress[slot], cookingPlans[slot], completionBlocked[slot]));
        }
        return SteamerLayerItem.write(basket, slots);
    }

    /** The same indexed basket payload, using the detached snapshot when no controller survived. */
    public static Item packSavedLayer(Item basket, CompoundTag data, int layer) {
        if (data == null) return basket;
        if (layer < 0 || layer > 1) throw new IllegalArgumentException("invalid steamer layer");
        var saved = new Item[SLOTS];
        readSavedItems(data, saved);
        var times = data.getIntArray(K_COOKING_TIME);
        var progress = data.getIntArray(K_COOKING_PROGRESS);
        var blocked = data.getIntArray(K_BLOCKED);
        var plans = data.getCompound(K_COOKING_PLANS);
        var slots = new ArrayList<SteamerLayerItem.Slot>();
        for (int slot = 0; slot < SteamerLayerItem.SLOTS; slot++) {
            int i = slot + layer * SteamerLayerItem.SLOTS;
            if (saved[i].isEmpty()) continue;
            var plan = plans != null && plans.containsKey(Integer.toString(i)) ? CookingPlan.load(plans.getCompound(Integer.toString(i))) : null;
            slots.add(new SteamerLayerItem.Slot(slot, saved[i], readTimer(times, i), readTimer(progress, i), plan, readTimer(blocked, i) != 0));
        }
        return SteamerLayerItem.write(basket, slots);
    }

    private static int readTimer(int[] values, int slot) {
        return values == null || slot >= values.length ? 0 : values[slot];
    }

    public boolean restoreLayer(List<SteamerLayerItem.Slot> layer, int offset) {
        if (layer == null || offset + SteamerLayerItem.SLOTS > capacity() || !canLoadPrefilledLayer(offset)) return false;
        for (var saved : layer) {
            int index = offset + saved.index();
            items[index] = saved.item().copy();
            cookingTime[index] = saved.time();
            cookingProgress[index] = saved.progress();
            cookingPlans[index] = saved.plan();
            completionBlocked[index] = saved.blocked();
            if (saved.time() > 0 && saved.plan() == null) needsPlanHydration = true;
            itemCount++;
        }
        contentsChanged();
        return true;
    }

    private void makeCookingParticles() {
        if (particleTick % behavior.particleInterval != 0 || !Particles.applianceEnabled()) {
            return;
        }
        double yOffset = !isDouble(super.blockEntity.blockState) ? 0.5 : 1.0;
        double x = super.blockEntity.pos.x + 0.5 + (random.nextDouble() / 2) * (random.nextBoolean() ? 1 : -1);
        double y = super.blockEntity.pos.y + yOffset + random.nextDouble() / 2;
        double z = super.blockEntity.pos.z + 0.5 + (random.nextDouble() / 2) * (random.nextBoolean() ? 1 : -1);
        Particles.emit(super.blockEntity.world, Particle.CLOUD, x, y, z, behavior.particleCount, 0.05, 0.05, 0.05, 0.05, null);
    }

    private void makeRipeParticles() {
        double yOffset = !isDouble(super.blockEntity.blockState) ? 0.25 : 0.75;
        double x = super.blockEntity.pos.x + 0.5 + (random.nextDouble() / 1.25) * (random.nextBoolean() ? 1 : -1);
        double y = super.blockEntity.pos.y + yOffset + random.nextDouble() / 2;
        double z = super.blockEntity.pos.z + 0.5 + (random.nextDouble() / 1.25) * (random.nextBoolean() ? 1 : -1);
        Particles.emit(super.blockEntity.world, Particle.CLOUD, x, y, z, behavior.particleCount, 0.05, 0.05, 0.05, 0.05, null);
    }

    private static boolean isDouble(ImmutableBlockState state) {
        Property<String> property = state.getProperty("type");
        return property != null && SteamerBehavior.TYPE_DOUBLE.equals(state.get(property, SteamerBehavior.TYPE_BOTTOM));
    }

    public boolean isCovered() {
        return this.hasLid || isAboveSteamer();
    }

    private boolean isAboveSteamer() {
        Object level = super.blockEntity.world.world().minecraftWorld();
        Object abovePos = LocationUtils.toBlockPos(
                super.blockEntity.pos.x, super.blockEntity.pos.y + 1, super.blockEntity.pos.z
        );
        Object aboveState = BlockGetterProxy.INSTANCE.getBlockState(level, abovePos);
        Optional<ImmutableBlockState> opt = BlockStateUtils.getOptionalCustomBlockState(aboveState);
        return opt.isPresent() && opt.get().owner().value() == super.blockEntity.blockState.owner().value();
    }

    @Override
    public boolean hasElement() {
        return true;
    }

    @Override
    public void gatherElements(Consumer<BlockEntityElement> consumer) {
        consumer.accept(element);
    }

    public void markFallingAway() {
        this.fallingAway = true;
    }

    public void clearFallingAway() {
        this.fallingAway = false;
    }

    public void markSkipFoodDrop() {
        this.skipFoodDrop = true;
    }

    public void clearSkipFoodDrop() {
        this.skipFoodDrop = false;
    }

    // 蒸笼装满且全部成品熟透
    public boolean isFullOfFinishedProducts() {
        if (itemCount < capacity()) {
            return false;
        }
        for (int i = 0; i < capacity(); i++) {
            if (items[i].isEmpty() || cookingTime[i] != -1) {
                return false;
            }
        }
        return true;
    }

    // 即将掉落的成品
    public List<ItemStack> finishedProductStacks() {
        List<ItemStack> products = new ArrayList<>();
        for (int i = 0; i < SLOTS; i++) {
            if (!items[i].isEmpty()) {
                products.add(ItemStackUtils.getBukkitStack(items[i]));
            }
        }
        return products;
    }

    @Override
    public void onRemove() {
        // Physical basket loot exclusively owns the contents. Removal (including rollback and
        // creative) never emits loose foods; falling has its separate compensation path.
        int oldCount = this.itemCount;
        this.itemCount = 0;
        Arrays.fill(this.items, Item.empty());
        Arrays.fill(this.cookingPlans, null);
        Arrays.fill(this.completionBlocked, false);
        if (oldCount > 0) {
            this.refreshElementState();
        }

        super.onRemove();
    }

    @Override
    public void loadCustomDataFromItem(Item item) {
        if (SourcePrefilledSteamer.isMarked(item)) {
            loadPrefilledLayer(SourcePrefilledSteamer.prepare(item), 0);
            return;
        }
        if (SteamerLayerItem.isMarked(item)) {
            restoreLayer(SteamerLayerItem.read(item), 0);
            return;
        }
        Object nmsItem = item.minecraftItem();
        Tag tag = ItemStackUtils.saveMinecraftItemStackAsTag(nmsItem);
        if (tag instanceof CompoundTag compoundTag && compoundTag.containsKey(K_BLOCK_ENTITY_TAG)) {
            loadCustomData(compoundTag.getCompound(K_BLOCK_ENTITY_TAG));
        }
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        data.putLong(K_SEED, this.seed);
        data.putBoolean(K_HAS_LID, hasLid);
        data.putInt(K_LIT_LEVEL, litLevel);
        boolean dense = true;
        for (int i = 0; i < itemCount; i++) dense &= !items[i].isEmpty();
        if (dense) data.put(K_ITEMS, BlockEntityNbt.saveItems(items, itemCount));
        else data.put(K_ITEM_SLOTS, BlockEntityNbt.saveSlots(items));
        // CE serializes this tag later on its storage worker; detach mutable slot arrays now.
        data.putIntArray(K_COOKING_PROGRESS, cookingProgress.clone());
        data.putIntArray(K_COOKING_TIME, cookingTime.clone());
        CompoundTag plans = new CompoundTag();
        int[] blocked = new int[SLOTS];
        for (int i = 0; i < SLOTS; i++) {
            if (cookingPlans[i] != null) plans.put(Integer.toString(i), cookingPlans[i].save());
            blocked[i] = completionBlocked[i] ? 1 : 0;
        }
        data.put(K_COOKING_PLANS, plans);
        data.putIntArray(K_BLOCKED, blocked);
        tag.put(DATA_KEY, data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        Arrays.fill(cookingProgress, 0);
        Arrays.fill(cookingTime, 0);
        Arrays.fill(cookingPlans, null);
        Arrays.fill(completionBlocked, false);
        needsPlanHydration = false;
        progressDirty = false;
        itemCount = 0;
        Arrays.fill(items, Item.empty());
        environmentInitialized = false;
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data != null) {
            this.seed = data.getLong(K_SEED, System.currentTimeMillis());
            this.hasLid = data.getBoolean(K_HAS_LID, false);
            this.litLevel = data.getInt(K_LIT_LEVEL, 0);
            readSavedItems(data, this.items);
            for (Item item : items) if (!item.isEmpty()) itemCount++;
            int[] progress = data.getIntArray(K_COOKING_PROGRESS);
            if (progress != null && progress.length == SLOTS) {
                System.arraycopy(progress, 0, this.cookingProgress, 0, SLOTS);
            }
            int[] time = data.getIntArray(K_COOKING_TIME);
            if (time != null && time.length == SLOTS) {
                System.arraycopy(time, 0, this.cookingTime, 0, SLOTS);
            } else {
                for (int i = 0; i < SLOTS; i++) if (!items[i].isEmpty()) this.cookingTime[i] = Math.max(1, behavior.cookingTime);
            }
            CompoundTag plans = data.getCompound(K_COOKING_PLANS);
            int[] blocked = data.getIntArray(K_BLOCKED);
            for (int i = 0; i < SLOTS; i++) {
                if (items[i].isEmpty()) continue;
                if (plans != null && plans.containsKey(Integer.toString(i))) {
                    cookingPlans[i] = CookingPlan.load(plans.getCompound(Integer.toString(i)));
                } else if (plans == null && data.containsKey(K_COOKING_PLANS)) {
                    cookingPlans[i] = CookingPlan.load(null);
                }
                completionBlocked[i] = blocked != null && i < blocked.length && blocked[i] != 0;
                if (cookingTime[i] > 0 && cookingPlans[i] == null) needsPlanHydration = true;
            }
        }
        this.ticker.wakeUp();
    }

    public static void readSavedItems(CompoundTag data, Item[] out) {
        if (data.containsKey(K_ITEM_SLOTS)) {
            BlockEntityNbt.loadSlots(data.getList(K_ITEM_SLOTS), BlockEntityNbt.dataVersion(data), out);
        } else {
            BlockEntityNbt.loadItems(data.getList(K_ITEMS), BlockEntityNbt.dataVersion(data), out);
        }
    }

    public boolean hasLid() {
        return hasLid;
    }

    public void setHasLid(boolean hasLid) {
        this.hasLid = hasLid;
        refreshElementState();
        this.ticker.wakeUp();
    }

    public Item[] getItems() {
        return items;
    }

    public int getItemCount() {
        return itemCount;
    }

    public int[] getCookingProgress() {
        return cookingProgress;
    }

    public int[] getCookingTime() {
        return cookingTime;
    }

    public int getLitLevel() {
        return litLevel;
    }

    public long seed() {
        return seed;
    }
}
