package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.lib.compat.PacketTransport;
import net.kaleidoscope.cookery.block.behavior.KitchenPort;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.lib.scheduler.SafeScheduler;

import net.kaleidoscope.cookery.block.behavior.StockpotBehavior;

import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.sound.SoundSource;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.kaleidoscope.cookery.util.BlockStates;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.DeviceCrafting;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.FoodRecipeResult;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.kaleidoscope.cookery.item.ItemKeys;
import org.bukkit.Particle;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

public class StockpotController extends BlockEntityController implements net.kaleidoscope.lib.fluid.FluidPort {
    public static final int MAX_INGREDIENTS = 9;
    private static final int ANIM_INTERVAL = 4;
    private static final Key[] STOCKPOT_SOUNDS = {
            Key.of("kaleidoscopecookery:stockpot_0"),
            Key.of("kaleidoscopecookery:stockpot_1"),
            Key.of("kaleidoscopecookery:stockpot_2"),
            Key.of("kaleidoscopecookery:stockpot_3"),
            Key.of("kaleidoscopecookery:stockpot_4"),
            Key.of("kaleidoscopecookery:stockpot_5"),
            Key.of("kaleidoscopecookery:stockpot_6"),
    };

    private static final Key DAMAGE_GENERIC = Key.of("minecraft:generic");
    private static final String DATA_KEY = "kaleidoscopecookery:stockpot";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_STATUS = "status";
    private static final String K_CURRENT_TICK = "current_tick";
    private static final String K_TAKEOUT_COUNT = "takeout_count";
    private static final String K_FINISHED_MAX = "finished_max";
    private static final String K_SYRUP_USES = "syrup_uses";
    private static final String K_LAST_COOKED = "last_cooked";
    private static final String K_SEED = "seed";
    private static final String K_SOUP_BASE_ID = "soup_base_id";
    private static final String K_INGREDIENTS = "ingredients";
    private static final String K_RESULT = "result";
    private static final String K_CARRIER = "carrier";
    private static final String K_LID_ITEM = "lid_item";
    private static final String K_PLAN = "cooking_plan";
    private static final String K_BLOCKED = "completion_blocked";

    private StockpotStage stage = StockpotStage.PUT_SOUP_BASE;
    private int currentTick = -1;
    private CookingPlan cookingPlan;
    private boolean completionBlocked;
    private boolean progressDirty;
    private int dirtyTick;
    private int takeoutCount = 0;
    private int finishedMax = 0;
    private int syrupUses = 0;
    private boolean heatedCache = false;
    private boolean heatCacheInitialized;
    private final List<Item> ingredients = new ArrayList<>();
    private Item result = Item.empty();
    // 这锅成品的盛装容器 null 表示空手就能盛 与炒锅同一套 数据源都是配方的 carrier
    private Key resultCarrier = null;
    private final List<Key> lastCookedIngredients = new ArrayList<>();
    private final List<Item> ingredientsView = Collections.unmodifiableList(ingredients);
    private final List<Key> lastCookedIngredientsView = Collections.unmodifiableList(lastCookedIngredients);
    private final StockpotElement element;
    private final StockpotBehavior behavior;
    private Key soupBaseId = ItemKeys.WATER;
    private Item lidItem = Item.empty();
    private long seed = System.currentTimeMillis();
    private boolean animationRunning;
    private boolean removed;
    private Object deniedPlanPolicyRevision;
    private long deniedPlanRecipeGeneration = -1L;
    private Map<String, Object> extensionData;
    private Map<String, CompoundTag> preservedExtensionTags;

    private final RenderTracker renderTracker = new RenderTracker();
    private final SleepingBlockEntityTicker<StockpotController> ticker =
            new SleepingBlockEntityTicker<>((w, pos, state, controller) -> controller.tick());

    // 上一次渲染时的状态快照 只由 controller 写 外部只读
    // 字段公开可变会让渲染方顺手改掉快照 下次差异比对就失真 该刷新的槽不刷新
    public static final class RenderTracker {
        private StockpotStage stage = StockpotStage.PUT_SOUP_BASE;
        private int ingredientCount = 0;
        private Key soupBaseId = ItemKeys.WATER;

        public StockpotStage stage() {
            return stage;
        }

        public int ingredientCount() {
            return ingredientCount;
        }

        public Key soupBaseId() {
            return soupBaseId;
        }

        void snapshot(StockpotStage stage, int ingredientCount, Key soupBaseId) {
            this.stage = stage;
            this.ingredientCount = ingredientCount;
            this.soupBaseId = soupBaseId;
        }

        void reset() {
            snapshot(StockpotStage.PUT_SOUP_BASE, 0, ItemKeys.WATER);
        }
    }

    @Override
    public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(
            CEWorld world, ImmutableBlockState blockState) {
        return createTickerHelper(this.ticker);
    }

    private KitchenPort port;
    public KitchenPort automation() {
        if (port == null) port = new KitchenPort(this);
        return port;
    }

    public StockpotController(BlockEntity blockEntity, StockpotBehavior behavior) {
        super(blockEntity);
        this.behavior = behavior;
        this.dirtyTick = Math.floorMod(blockEntity.pos.x() * 31 + blockEntity.pos.z(), 20);
        this.element = new StockpotElement(this, new WorldPosition(
                null,
                super.blockEntity.pos.x() + 0.5,
                super.blockEntity.pos.y() + 0.1,
                super.blockEntity.pos.z() + 0.5
        ));
        CookeryExtensionRegistry.instance().fireStockpotCreated(this);
    }

    public void refreshDynamicElement(BiConsumer<StockpotElement, Player> consumer) {
        this.element.prepareSoupBaseChange();
        TrackedPlayers.forEach(super.blockEntity, player -> consumer.accept(this.element, player));
    }

    // 连续动画只发视距内玩家 远处不渲染插值
    public void refreshAnimation(int interpDuration) {
        if (ingredients.isEmpty()) return;
        List<Player> viewers = TrackedPlayers.snapshotInRange(super.blockEntity, behavior.animChunkRadius);
        if (viewers.isEmpty()) {
            return;
        }
        Object bundle = this.element.buildAnimationBundle(interpDuration);
        if (bundle == null) {
            return;
        }
        animationRunning = true;
        for (Player player : viewers) {
            PacketTransport.send(player, bundle);
        }
    }

    private void stopAnimation() {
        if (!animationRunning) {
            return;
        }
        animationRunning = false;
        Object bundle = element.buildStaticIngredientBundle();
        if (bundle != null) {
            TrackedPlayers.forEach(super.blockEntity, player -> PacketTransport.send(player, bundle));
        }
    }

    public void tick() {
        tickInternal();
        CookeryExtensionRegistry.instance().fireStockpotTick(this);
        if (canSleep()) {
            this.ticker.sleep();
        }
    }

    private boolean canSleep() {
        return stage == StockpotStage.PUT_SOUP_BASE
                && ingredients.isEmpty()
                && result.isEmpty()
                && !animationRunning
                && !progressDirty;
    }

    private void tickInternal() {
        if (stage == StockpotStage.COOKING && cookingPlan == null) {
            cookingPlan = buildCookingPlan().withWorkRequired(Math.max(1, currentTick));
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
        if (++dirtyTick >= 20) {
            dirtyTick = 0;
            flushProgress();
        }
        if (stage == StockpotStage.PUT_SOUP_BASE) {
            stopAnimation();
            flushProgress();
            return;
        }

        World bWorld = (World) super.blockEntity.world.world().platformWorld();
        long gameTime = bWorld.getGameTime();
        if (!heatCacheInitialized || Math.floorMod(gameTime + posStagger(), 20) == 0) {
            heatedCache = hasHeatSource();
            heatCacheInitialized = true;
        }
        if (!heatedCache) {
            stopAnimation();
            flushProgress();
            return;
        }

        boolean hasLid = hasLid();
        if (hasLid) {
            stopAnimation();
        }

        if (Math.floorMod(gameTime + posStagger(), 15) == 0) {
            float volume = hasLid ? 0.3f : 0.6f;
            float pitch = 0.9f + (float) ThreadLocalRandom.current().nextDouble() * 0.2f;
            super.blockEntity.world.world().playSound(
                    Vec3d.atCenterOf(super.blockEntity.pos),
                    STOCKPOT_SOUNDS[ThreadLocalRandom.current().nextInt(STOCKPOT_SOUNDS.length)],
                    volume, pitch, SoundSource.BLOCK);
        }

        if (!hasLid) {
            flushProgress();
            if (Math.floorMod(gameTime + posStagger(), behavior.particleInterval) == 0 && Particles.applianceEnabled()) {
                double bx = super.blockEntity.pos.x() + 0.3 + ThreadLocalRandom.current().nextDouble() * 0.4;
                double by = super.blockEntity.pos.y() + 0.4;
                double bz = super.blockEntity.pos.z() + 0.3 + ThreadLocalRandom.current().nextDouble() * 0.4;
                int pc = behavior.particleCount;
                if (isLavaSoup()) {
                    Particles.emit(super.blockEntity.world, Particle.LAVA, bx, by, bz, pc, 0.05, 0.0, 0.05, 0, null);
                } else {
                    Particles.emit(super.blockEntity.world, Particle.SPLASH, bx, by, bz, pc, 0.05, 0.0, 0.05, 0.1, null);
                    Particles.emit(super.blockEntity.world, Particle.BUBBLE_POP, bx, by, bz, pc, 0.05, 0.0, 0.05, 0.02, null);
                }
            }
            if (Math.floorMod(gameTime + posStagger(), ANIM_INTERVAL) == 0) {
                refreshAnimation(ANIM_INTERVAL);
            }
            return;
        }

        if (Math.floorMod(gameTime + posStagger(), behavior.particleInterval) == 0 && Particles.applianceEnabled()) {
            int pc = behavior.particleCount;
            if (stage == StockpotStage.FINISHED) {
                double bx = super.blockEntity.pos.x() + 0.5 + (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.6;
                double by = super.blockEntity.pos.y() + 0.85 + ThreadLocalRandom.current().nextDouble() * 0.25;
                double bz = super.blockEntity.pos.z() + 0.5 + (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.6;
                Particles.emit(super.blockEntity.world, Particle.CLOUD, bx, by, bz, pc, 0.05, 0.0, 0.05, 0.01, null);
            } else {
                double bx = super.blockEntity.pos.x() + 0.5 + (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.3;
                double by = super.blockEntity.pos.y() + 0.85;
                double bz = super.blockEntity.pos.z() + 0.5 + (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.3;
                Particle p = isLavaSoup() ? Particle.LARGE_SMOKE : Particle.CAMPFIRE_COSY_SMOKE;
                Particles.emit(super.blockEntity.world, p, bx, by, bz, pc, 0.05, 0.1, 0.05, 0.02, null);
            }
        }

        if (stage == StockpotStage.PUT_INGREDIENT && !ingredients.isEmpty() && Math.floorMod(gameTime + posStagger(), 5) == 0) {
            Object policyRev = net.kaleidoscope.lib.recipe.CraftingPolicy.revision();
            long recipeGen = FoodRecipeRegistry.instance().generation();
            if (deniedPlanPolicyRevision == policyRev && deniedPlanRecipeGeneration == recipeGen) return;
            CookingPlan next = buildCookingPlan();
            if (!next.valid() || (!next.matched() && !DeviceCrafting.allowedResult(behavior.failedResultItem))) {
                deniedPlanPolicyRevision = policyRev;
                deniedPlanRecipeGeneration = recipeGen;
                return;
            }
            invalidateDeniedPlan();
            cookingPlan = next;
            stage = StockpotStage.COOKING;
            currentTick = cookingPlan.workRequired();
            completionBlocked = false;
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
            this.refreshRendering();
            return;
        }

        if (stage == StockpotStage.COOKING) {
            if (completionBlocked) return;
            if (cookingPlan == null || !cookingPlan.valid()) {
                blockCompletion();
                return;
            }
            if (currentTick > 0) {
                currentTick--;
                progressDirty = true;
                if (currentTick > 0) return;
            }
            List<Key> ids = ingredientIds();
            Optional<FoodRecipeResult> res = cookingPlan.matched() ? cookingPlan.buildResult() : Optional.empty();
            if (cookingPlan.matched() && res.isEmpty()) {
                blockCompletion();
                return;
            }

            int servings;
            if (res.isPresent()) {
                FoodRecipeResult fr = res.get();
                this.result = fr.item().copyWithCount(1);
                this.resultCarrier = fr.carrier();
                if (cookingPlan.syrup()) {
                    int uses = Math.max(1, Math.min(ids.size(), MAX_INGREDIENTS));
                    this.syrupUses = uses;
                    servings = uses;
                } else {
                    this.syrupUses = 0;
                    servings = Math.max(1, fr.count());
                }
            } else {
                if (!DeviceCrafting.allowedResult(behavior.failedResultItem)) {
                    stage = StockpotStage.PUT_INGREDIENT;
                    cookingPlan = null;
                    currentTick = -1;
                    super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
                    return;
                }
                Item failed = InventoryUtils.createOrEmpty(behavior.failedResultItem);
                if (ItemUtils.isEmpty(failed)) {
                    blockCompletion();
                    return;
                }
                this.result = failed.copyWithCount(1);
                this.resultCarrier = this.result.isEmpty() ? null : behavior.failedResultCarrier;
                this.syrupUses = 0;
                servings = 1;
            }
            stage = StockpotStage.FINISHED;
            this.result = CookeryExtensionRegistry.instance().transformStockpotCookedResult(this, this.result);
            currentTick = -1;
            progressDirty = false;
            servings = Math.min(servings, MAX_INGREDIENTS);
            this.takeoutCount = servings;
            this.finishedMax = servings;
            this.lastCookedIngredients.clear();
            this.lastCookedIngredients.addAll(ids);
            this.ingredients.clear();
            this.refreshRendering();
            refreshDynamicElement(StockpotElement::onFinished);
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    private void flushProgress() {
        if (progressDirty) {
            progressDirty = false;
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    private int posStagger() {
        return super.blockEntity.pos.x() * 31 + super.blockEntity.pos.z();
    }

    private void blockCompletion() {
        completionBlocked = true;
        progressDirty = false;
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        var plugin = KaleidoscopeCookeryPlugin.instance();
        if (plugin != null) plugin.getLogger().warning("Stockpot cooking paused at " + blockEntity.pos
                + ": saved recipe or result is unavailable; ingredients retained.");
    }

    // The policy token is compared by identity. Replacing an ingredient between ticks can
    // leave the count unchanged, so invalidate on the edit itself, not on the next scan.
    private void invalidateDeniedPlan() {
        deniedPlanPolicyRevision = null;
    }

    private CookingPlan buildCookingPlan() {
        long worldSeed = ((World) blockEntity.world.world().platformWorld()).getSeed();
        CookingPlan plan = FoodRecipeRegistry.instance()
                .planFlex(ApplianceType.STOCKPOT, ingredientIds(), this.soupBaseId, behavior.cookingTime, worldSeed);
        return plan.matched() ? plan : plan.withWorkRequired(behavior.failedCookingTime);
    }

    private List<Key> ingredientIds() {
        List<Key> ids = new ArrayList<>(ingredients.size());
        for (Item item : ingredients) ids.add(item.id());
        return ids;
    }

    private boolean hasHeatSource() {
        Object level = super.blockEntity.world.world().minecraftWorld();
        Object blockPos = LocationUtils.toBlockPos(super.blockEntity.pos);
        Object belowPos = LocationUtils.below(blockPos);
        return HeatSourceUtils.isHeatSource(level, belowPos);
    }

    public boolean hasLid() {
        ImmutableBlockState state = super.blockEntity.blockState;
        StockpotBehavior behavior = state.behavior().getFirst(StockpotBehavior.class);
        if (behavior == null || behavior.getHasLidProperty() == null) return false;
        return BlockStates.value(state, behavior.getHasLidProperty(), false);
    }

    public boolean addLid(Item lidItem) {
        if (hasLid()) return false;
        this.lidItem = lidItem.copyWithCount(1);
        this.ticker.wakeUp();
        this.refreshRendering();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(),
                (World) super.blockEntity.world.world().platformWorld(),
                super.blockEntity.pos.x >> 4, super.blockEntity.pos.z >> 4, () -> {
                    if (super.blockEntity.isValid() && hasLid()) {
                        refreshDynamicElement(StockpotElement::hide);
                    }
                }, 2L);
        return true;
    }

    public Item removeLid() {
        if (!hasLid()) return null;
        Item lid = this.lidItem.isEmpty() ? Item.empty() : this.lidItem.copy();
        this.lidItem = Item.empty();
        this.ticker.wakeUp();
        this.refreshRendering();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        refreshDynamicElement((element, p) -> {
            element.hide(p);
            element.forceShow(p);
        });
        return lid;
    }

    public Item extractSoupBase() {
        if (stage != StockpotStage.PUT_INGREDIENT) return null;
        if (hasLid()) return null;
        if (!ingredients.isEmpty()) return null;

        Key soupBaseId = this.soupBaseId;
        invalidateDeniedPlan();
        this.soupBaseId = ItemKeys.WATER;
        this.stage = StockpotStage.PUT_SOUP_BASE;
        this.seed = System.currentTimeMillis();
        this.renderTracker.snapshot(this.stage, this.ingredients.size(), this.soupBaseId);
        this.ticker.wakeUp();
        updateBlockState();
        this.refreshRendering();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);

        refreshDynamicElement((element, p) -> {
            element.hide(p);
            element.show(p);
        });

        // 汤底物品本身就是对应的桶 取不到时回退到水桶
        // createOrEmpty 无效 key 返回空物品不返回 null 所以只能用 isEmpty 判
        Item bucket = InventoryUtils.createOrEmpty(soupBaseId);
        return ItemUtils.isEmpty(bucket) ? InventoryUtils.createOrEmpty(ItemKeys.WATER_BUCKET) : bucket;
    }

    private boolean isLavaSoup() {
        return ItemKeys.LAVA_BUCKET.equals(this.soupBaseId);
    }

    public boolean addSoupBase(Key soupBaseId, boolean hasHeatSource) {
        if (stage != StockpotStage.PUT_SOUP_BASE) return false;
        if (hasLid()) return false;

        invalidateDeniedPlan();
        this.soupBaseId = soupBaseId;
        this.stage = StockpotStage.PUT_INGREDIENT;
        this.seed = System.currentTimeMillis();
        this.renderTracker.snapshot(this.stage, this.ingredients.size(), this.soupBaseId);
        this.ticker.wakeUp();
        this.refreshRendering();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);

        refreshDynamicElement((element, p) -> {
            element.hide(p);
            element.show(p);
        });

        return true;
    }

    public boolean canAutomate(Item item) {
        return !hasLid() && stage == StockpotStage.PUT_INGREDIENT && ingredients.size() < MAX_INGREDIENTS
                && !item.isEmpty() && !behavior.lidItem.equals(item.id()) && !StockpotIngredientRules.blocks(item)
                && DeviceCrafting.allowedResult(null)
                && !CookeryExtensionRegistry.instance().isStockpotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.ADD);
    }

    public boolean addIngredient(Item item) {
        if (CookeryExtensionRegistry.instance().isStockpotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.ADD)) {
            return false;
        }
        if (hasLid() || !DeviceCrafting.allowedResult(null)) return false;
        if (stage != StockpotStage.PUT_INGREDIENT && stage != StockpotStage.COOKING) return false;
        if (ingredients.size() >= MAX_INGREDIENTS || ItemUtils.isEmpty(item) || StockpotIngredientRules.blocks(item)) return false;

        invalidateDeniedPlan();
        ingredients.add(item);
        if (stage == StockpotStage.COOKING) {
            stage = StockpotStage.PUT_INGREDIENT;
            currentTick = -1;
            cookingPlan = null;
            completionBlocked = false;
            progressDirty = false;
        }
        this.ticker.wakeUp();
        this.refreshRendering();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);

        final int index = ingredients.size() - 1;
        refreshDynamicElement((element, p) -> element.showIndex(p, index));
        return true;
    }

    public Item extractIngredient(Player player) {
        return extractIngredient(player, null);
    }

    public Item extractIngredient(Player player, Consumer<Item> deliver) {
        if (CookeryExtensionRegistry.instance().isStockpotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.EXTRACT)) {
            return Item.empty();
        }
        if (hasLid()) return Item.empty();
        if (ingredients.isEmpty()) return Item.empty();

        boolean wasCooking = stage == StockpotStage.COOKING;
        invalidateDeniedPlan();
        Item extracted = ingredients.remove(ingredients.size() - 1);

        if (wasCooking) {
            stage = StockpotStage.PUT_INGREDIENT;
            currentTick = -1;
            cookingPlan = null;
            completionBlocked = false;
            progressDirty = false;
        }

        this.ticker.wakeUp();
        this.refreshRendering();
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        refreshDynamicElement((element, p) -> element.hideIndex(p, ingredients.size()));

        if (deliver != null) {
            deliver.accept(extracted);
        }

        if (wasCooking && player != null) {
            org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
            double health = bukkitPlayer.getHealth() + bukkitPlayer.getAbsorptionAmount();
            player.damage(2, DAMAGE_GENERIC, null);
            if (bukkitPlayer.getHealth() + bukkitPlayer.getAbsorptionAmount() < health) {
                KaleidoscopeAdvancements.recordEvent(player, "hurt_when_takeout_from_stockpot");
            }
        }
        return extracted;
    }

    // 只看不扣 供调用方在发可取消事件前预览 事件取消时不能已经扣掉份数
    // null 表示空手就能盛
    public Key resultCarrier() {
        return resultCarrier;
    }

    public Item result() {
        return this.result;
    }

    public void setResult(Item result) {
        this.result = result == null ? Item.empty() : result;
        markDirty();
    }

    public void markDirty() {
        invalidateDeniedPlan();
        this.ticker.wakeUp();
        if (super.blockEntity.world != null) {
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    public Object getExtensionData(String key) {
        return this.extensionData == null ? null : this.extensionData.get(key);
    }

    public <T> T getExtensionData(String key, Class<T> type) {
        Object value = getExtensionData(key);
        return type.isInstance(value) ? type.cast(value) : null;
    }

    public void setExtensionData(String key, Object value) {
        if (value == null) {
            removeExtensionData(key);
            return;
        }
        if (this.extensionData == null) {
            this.extensionData = new HashMap<>(4);
        }
        this.extensionData.put(key, value);
        this.ticker.wakeUp();
    }

    @SuppressWarnings("unchecked")
    public <T> T computeExtensionDataIfAbsent(String key, Function<String, T> factory) {
        if (this.extensionData == null) {
            this.extensionData = new HashMap<>(4);
        }
        return (T) this.extensionData.computeIfAbsent(key, factory);
    }

    public Object removeExtensionData(String key) {
        return this.extensionData == null ? null : this.extensionData.remove(key);
    }

    public CompoundTag getPreservedExtensionTag(String key) {
        return this.preservedExtensionTags == null ? null : this.preservedExtensionTags.get(key);
    }

    public void removePreservedExtensionTag(String key) {
        if (this.preservedExtensionTags != null) {
            this.preservedExtensionTags.remove(key);
        }
    }

    public Item peekResult() {
        if (stage != StockpotStage.FINISHED || hasLid() || takeoutCount <= 0 || result.isEmpty()) {
            return Item.empty();
        }
        return CookeryExtensionRegistry.instance().transformStockpotServedItem(this, result.copyWithCount(1));
    }

    public Item peekSyrupResult(Key carrier) {
        if (stage != StockpotStage.FINISHED || hasLid() || syrupUses <= 0 || takeoutCount <= 0 || carrier == null) {
            return Item.empty();
        }
        var recipe = FoodRecipeRegistry.instance().findSyrupRecipe(this.soupBaseId, carrier, lastCookedIngredients);
        if (recipe.isEmpty()) {
            return Item.empty();
        }
        Item output = InventoryUtils.createOrEmpty(recipe.get().result());
        if (ItemUtils.isEmpty(output)) {
            return Item.empty();
        }
        return CookeryExtensionRegistry.instance().transformStockpotServedItem(this, output.copyWithCount(1));
    }

    private static final String SYRUP = "kaleidoscopecookery:sugar_syrup";
    private static final Key SUGAR = Key.of("minecraft:sugar");
    private static final int PORTION = 250;

    // Only plain sugar/water batches can be transported. Do not flatten custom recipes or cooked dishes.
    @Override public String fluid() { return amount() > 0 ? SYRUP : ""; }
    @Override public int amount() {
        if (stage != StockpotStage.FINISHED || syrupUses <= 0 || syrupUses != takeoutCount
                || syrupUses > MAX_INGREDIENTS || !ItemKeys.WATER_BUCKET.equals(soupBaseId)
                || lastCookedIngredients.isEmpty()) return 0;
        for (int i = 0; i < lastCookedIngredients.size(); i++) if (!SUGAR.equals(lastCookedIngredients.get(i))) return 0;
        return syrupUses * PORTION;
    }
    @Override public int capacity() { return MAX_INGREDIENTS * PORTION; }
    @Override public int serving() { return PORTION; }
    private boolean portReady(CookeryExtensionRegistry.TransferKind kind) {
        var owner = KaleidoscopeCookeryPlugin.instance();
        return !removed && owner != null && owner.isEnabled() && blockEntity.world != null && blockEntity.isValid()
                && net.kaleidoscope.lib.block.BlockControllers.owned((World) blockEntity.world.world().platformWorld(), blockEntity.pos)
                && blockEntity.world.getBlockEntityAtIfLoaded(blockEntity.pos, false) == blockEntity
                && !net.momirealms.craftengine.core.plugin.CraftEngine.instance().isReloading() && !hasLid()
                && !CookeryExtensionRegistry.instance().isStockpotIngredientTransferGuarded(this, kind);
    }
    @Override public boolean extractExact(String id, int volume, boolean simulate) {
        if (!SYRUP.equals(id) || volume != PORTION || !portReady(CookeryExtensionRegistry.TransferKind.EXTRACT) || amount() < volume) return false;
        if (!simulate) useSyrupPortion();
        return true;
    }
    @Override public boolean insertExact(String id, int volume, boolean simulate) {
        if (!SYRUP.equals(id) || volume != PORTION || !portReady(CookeryExtensionRegistry.TransferKind.ADD) || !ingredients.isEmpty()) return false;
        int current = amount();
        if (stage != StockpotStage.PUT_SOUP_BASE && (current == 0 || current >= capacity())) return false;
        int portions = current / PORTION + 1;
        var sugars = Collections.nCopies(portions, SUGAR);
        var recipe = FoodRecipeRegistry.instance().findExactRecipe(ApplianceType.STOCKPOT, sugars, ItemKeys.WATER_BUCKET)
                .filter(net.kaleidoscope.cookery.recipe.ExactFoodRecipe::syrup);
        if (recipe.isEmpty()) return false;
        if (simulate) return true;
        var preview = InventoryUtils.createOrEmpty(recipe.get().result());
        if (preview.isEmpty()) return false;
        stage = StockpotStage.FINISHED;
        lastCookedIngredients.clear();
        lastCookedIngredients.addAll(sugars);
        invalidateDeniedPlan();
        soupBaseId = ItemKeys.WATER_BUCKET;
        syrupUses = takeoutCount = finishedMax = portions;
        resultCarrier = recipe.get().carrier();
        result = preview;
        refreshRendering();
        refreshDynamicElement(StockpotElement::onFinished);
        blockEntity.world.blockEntityChanged(blockEntity.pos);
        return true;
    }

    public Item takeOutSyrupResult(Key carrier) {
        Item toReturn = peekSyrupResult(carrier);
        if (toReturn.isEmpty()) {
            return Item.empty();
        }
        useSyrupPortion();
        return toReturn;
    }

    private void useSyrupPortion() {
        syrupUses--;
        takeoutCount--;
        if (syrupUses <= 0 || takeoutCount <= 0) {
            resetStockpot();
        } else {
            this.refreshRendering();
            refreshDynamicElement(StockpotElement::refreshLiquidLevel);
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    public Item takeOutResult() {
        if (stage != StockpotStage.FINISHED) return Item.empty();
        if (hasLid()) return Item.empty();
        if (takeoutCount <= 0 || result.isEmpty()) return Item.empty();

        Item toReturn = CookeryExtensionRegistry.instance().transformStockpotServedItem(this, result.copyWithCount(1));
        takeoutCount--;

        if (takeoutCount <= 0) {
            resetStockpot();
        } else {
            this.refreshRendering();
            refreshDynamicElement(StockpotElement::refreshLiquidLevel);
            // 不标脏则区块卸载后份数回滚 玩家舀完走开再回来能无限舀
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }

        return toReturn;
    }

    private void resetStockpot() {
        this.ingredients.clear();
        this.result = Item.empty();
        this.stage = StockpotStage.PUT_SOUP_BASE;
        this.currentTick = -1;
        this.cookingPlan = null;
        this.completionBlocked = false;
        this.progressDirty = false;
        this.takeoutCount = 0;
        this.finishedMax = 0;
        this.syrupUses = 0;
        invalidateDeniedPlan();
        this.soupBaseId = ItemKeys.WATER;
        this.seed = System.currentTimeMillis();
        this.renderTracker.reset();
        updateBlockState();
        this.refreshRendering();
        refreshDynamicElement(StockpotElement::clearAll);
        super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        CookeryExtensionRegistry.instance().afterStockpotReset(this);
        this.ticker.wakeUp();
    }

    private void updateBlockState() {
        StockpotBehavior behavior = super.blockEntity.blockState.behavior().getFirst(StockpotBehavior.class);
        if (behavior == null) return;

        ImmutableBlockState newState = BlockStates.with(
                super.blockEntity.blockState,
                behavior.getHasLidProperty(),
                hasLid()
        );

        BlockStates.sync(super.blockEntity, newState);
    }

    private void refreshRendering() {
        KitchenPort.notifyComparators(this);
        this.element.refreshPackets();
        renderTracker.snapshot(stage, ingredients.size(), soupBaseId);
    }

    @Override
    public boolean hasElement() {
        return true;
    }

    @Override
    public void gatherElements(Consumer<BlockEntityElement> consumer) {
        consumer.accept(this.element);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        automation().samplePower();
        CookeryExtensionRegistry.instance().fireStockpotLoad(this);
        this.ticker.wakeUp();
    }

    @Override
    public void onUnload() {
        CookeryExtensionRegistry.instance().fireStockpotUnload(this);
        super.onUnload();
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        CookeryExtensionRegistry.instance().fireStockpotRemove(this);
        List<Item> toDrop = ingredients.isEmpty() ? List.of() : new ArrayList<>(ingredients);
        ingredients.clear();
        Item lidToDrop = this.lidItem;
        this.lidItem = Item.empty();
        for (Item item : toDrop) {
            DropUtils.dropOnRemove(super.blockEntity, item);
        }
        if (!lidToDrop.isEmpty()) {
            DropUtils.dropOnRemove(super.blockEntity, lidToDrop);
        }
        super.onRemove();
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        data.putInt(K_STATUS, this.stage.ordinal());
        data.putInt(K_CURRENT_TICK, this.currentTick);
        if (cookingPlan != null) data.put(K_PLAN, cookingPlan.save());
        data.putBoolean(K_BLOCKED, completionBlocked);
        data.putInt(K_TAKEOUT_COUNT, this.takeoutCount);
        data.putInt(K_FINISHED_MAX, this.finishedMax);
        data.putInt(K_SYRUP_USES, this.syrupUses);
        if (!this.lastCookedIngredients.isEmpty()) {
            data.putString(K_LAST_COOKED, this.lastCookedIngredients.stream()
                    .map(Key::asString).collect(Collectors.joining(",")));
        }
        data.putLong(K_SEED, this.seed);
        data.putString(K_SOUP_BASE_ID, this.soupBaseId.asString());

        data.put(K_INGREDIENTS, BlockEntityNbt.saveItems(ingredients));
        BlockEntityNbt.putItem(data, K_RESULT, result);
        if (resultCarrier != null) {
            data.putString(K_CARRIER, resultCarrier.asString());
        }
        BlockEntityNbt.putItem(data, K_LID_ITEM, lidItem);
        data.putBoolean("lid_tracked", true);
        tag.put(DATA_KEY, data);
        if (this.preservedExtensionTags != null && !this.preservedExtensionTags.isEmpty()) {
            for (Map.Entry<String, CompoundTag> entry : this.preservedExtensionTags.entrySet()) {
                tag.put(entry.getKey(), entry.getValue().copy());
            }
        }
        CookeryExtensionRegistry.instance().saveStockpotCustomData(this, tag);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        invalidateDeniedPlan();
        progressDirty = false;
        heatCacheInitialized = false;
        if (this.preservedExtensionTags != null) {
            this.preservedExtensionTags.clear();
        }
        for (String key : tag.keySet()) {
            if (!DATA_KEY.equals(key) && key.indexOf(':') > 0) {
                CompoundTag extra = tag.getCompound(key);
                if (extra != null) {
                    if (this.preservedExtensionTags == null) {
                        this.preservedExtensionTags = new HashMap<>(2);
                    }
                    this.preservedExtensionTags.put(key, extra.copy());
                }
            }
        }
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data == null) {
            CookeryExtensionRegistry.instance().loadStockpotCustomData(this, tag);
            this.ticker.wakeUp();
            return;
        }

        int dataVersion = data.getInt(K_DATA_VERSION, Config.itemDataFixerUpperFallbackVersion());

        this.stage = StockpotStage.fromOrdinal(data.getInt(K_STATUS, 0));
        this.currentTick = data.getInt(K_CURRENT_TICK, -1);
        this.cookingPlan = data.containsKey(K_PLAN) ? CookingPlan.load(data.getCompound(K_PLAN)) : null;
        this.completionBlocked = data.getBoolean(K_BLOCKED, false);
        this.takeoutCount = data.getInt(K_TAKEOUT_COUNT, 0);
        this.finishedMax = data.getInt(K_FINISHED_MAX, this.takeoutCount);
        this.syrupUses = data.getInt(K_SYRUP_USES, 0);
        this.lastCookedIngredients.clear();
        String lc = data.getString(K_LAST_COOKED, "");
        if (!lc.isEmpty()) for (String s : lc.split(",")) if (!s.isEmpty()) this.lastCookedIngredients.add(Key.of(s));
        this.seed = data.getLong(K_SEED, System.currentTimeMillis());
        this.soupBaseId = Key.of(data.getString(K_SOUP_BASE_ID, ItemKeys.WATER.asString()));

        if (!CookeryExtensionRegistry.instance().isStockpotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.LOAD)) {
            BlockEntityNbt.loadItems(data, K_INGREDIENTS, dataVersion, this.ingredients);
        }

        // 存档损坏时解析返回 null 必须收口成空物品 后续到处调 isEmpty
        this.result = BlockEntityNbt.getItem(data, K_RESULT, dataVersion);
        String carrier = data.getString(K_CARRIER, null);
        this.resultCarrier = carrier == null || carrier.isEmpty() ? null : Key.of(carrier);
        this.lidItem = BlockEntityNbt.getItem(data, K_LID_ITEM, dataVersion);
        if (this.lidItem.isEmpty() && !data.getBoolean("lid_tracked", false) && hasLid()) {
            this.lidItem = InventoryUtils.createOrEmpty(behavior.lidItem);
        }

        this.refreshRendering();
        CookeryExtensionRegistry.instance().loadStockpotCustomData(this, tag);
        this.ticker.wakeUp();
    }

    public StockpotStage stage() {
        return stage;
    }

    public ict.minesunshineone.cookery.recipe.StockpotVisuals stockpotVisuals() {
        return cookingPlan == null ? null : cookingPlan.stockpotVisuals();
    }

    public int currentTick() {
        return currentTick;
    }

    public int takeoutCount() {
        return takeoutCount;
    }

    public net.kaleidoscope.cookery.recipe.DishQuality grade() {
        return cookingPlan == null ? null : cookingPlan.grade();
    }

    public int finishedMax() {
        return finishedMax;
    }

    public int syrupUses() {
        return syrupUses;
    }

    public List<Key> lastCookedIngredients() {
        return lastCookedIngredientsView;
    }

    public List<Item> ingredients() {
        return ingredientsView;
    }

    public Key soupBaseId() {
        return soupBaseId;
    }

    public Item lidItem() {
        return lidItem;
    }

    public boolean isHeated() {
        return heatedCache || hasHeatSource();
    }

    public int workRequired() {
        return cookingPlan != null && cookingPlan.valid() ? Math.max(1, cookingPlan.workRequired()) : 0;
    }

    public long seed() {
        return seed;
    }

    public BlockEntity blockEntity() {
        return super.blockEntity;
    }

    public RenderTracker renderTracker() {
        return renderTracker;
    }
}
