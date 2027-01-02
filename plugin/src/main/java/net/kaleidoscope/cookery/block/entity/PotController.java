package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.block.behavior.KitchenPort;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;

import net.kaleidoscope.cookery.util.MessageKeys;
import net.kaleidoscope.cookery.block.behavior.PotBehavior;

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
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ApplianceFoodRegistry;
import net.kaleidoscope.cookery.recipe.DeviceCrafting;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.FoodRecipeResult;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.recipe.ExactFoodRecipe;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.EventUtils;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.ItemNames;
import net.kaleidoscope.cookery.api.PotCookConditions;
import net.kaleidoscope.cookery.api.event.PotStirFryEvent;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

public class PotController extends BlockEntityController {
    static final int MAX_INGREDIENTS = 9;
    private static final String DATA_KEY = "kaleidoscopecookery:cooking_pot";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_SEED = "seed";
    private static final String K_HAS_OIL = "has_oil";
    private static final String K_STIR_FRY_COUNT = "stir_fry_count";
    private static final String K_COOKING_STATUS = "cooking_status";
    private static final String K_CURRENT_TICK = "current_tick";
    private static final String K_INGREDIENTS = "ingredients";
    private static final String K_RESULTS = "results";
    private static final String K_CARRIER = "carrier";
    private static final String K_CARRIER_TAG = "carrier_tag";
    private static final String K_COOKED_ING = "cooked_ing";
    private static final String K_COOKED_DISH = "cooked_dish";
    private static final String K_PROCESSING_PLAN = "processing_plan";
    private static final String K_STIR_ANIMATION_TICKS = "stir_animation_ticks";
    private static final String K_PROCESSING_BLOCKED = "processing_blocked";
    private static final String K_EXACT_COOKING = "exact_cooking";
    private static final int STIR_ANIMATION_TICKS = 24;
    private static final Key DAMAGE_GENERIC = Key.of("minecraft:generic");
    private static final Key SOUND_FIRE_AMBIENT = Key.of("minecraft:block.fire.ambient");

    private PotStage stage = PotStage.IDLE;
    private int currentTick = 0;
    // 一锅只出一种成品 count 为可盛出的份数
    private Item result = Item.empty();
    // 这锅成品的盛装容器 null 表示空手就能取 出锅提示与盛出判定都看它
    private Key resultCarrier = null;
    private Key resultCarrierTag;
    private final List<Item> ingredients = new ArrayList<>();
    private final List<Item> ingredientsView = Collections.unmodifiableList(ingredients);
    private final PotElement element;
    private boolean animating = false;
    private boolean dispatchingStir;
    private int stirAnimationTicks;
    private Player stirringPlayer;
    private net.kaleidoscope.cookery.recipe.DishQuality finishedGrade;
    public net.kaleidoscope.cookery.recipe.DishQuality grade() { return finishedGrade; }
    private CookingPlan cookingPlan;
    private ExactPotCooking exactCooking;
    private boolean processingBlocked;
    private boolean hasOil = false;
    private int stirFryCount = 0;
    private long seed = System.currentTimeMillis();
    private int lastSentBrightness = -1;
    private boolean heated = false;
    private int heatCheckTick = 0;
    private int cookedIngredientCount = 0;
    private int cookedDishCount = 0;
    private boolean removed;
    private BiConsumer<Player, PotController> onStirFryCallback;
    private Map<String, Object> extensionData;
    private Map<String, CompoundTag> preservedExtensionTags;

    private final PotBehavior behavior;
    private final SleepingBlockEntityTicker<PotController> ticker =
            new SleepingBlockEntityTicker<>((w, pos, state, controller) -> controller.tick());

    private KitchenPort port;
    public KitchenPort automation() {
        if (port == null) port = new KitchenPort(this);
        return port;
    }

    public PotController(BlockEntity entity, PotBehavior behavior) {
        super(entity);
        this.behavior = behavior;
        this.element = new PotElement(this, new WorldPosition(
                null, entity.pos.x() + 0.5, entity.pos.y() + 0.1, entity.pos.z() + 0.5
        ));
        CookeryExtensionRegistry.instance().firePotCreated(this);
    }

    @Override
    public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState blockState) {
        return createTickerHelper(this.ticker);
    }

    public int animChunkRadius() {
        return behavior.animChunkRadius;
    }

    public void refreshDynamicElement(BiConsumer<PotElement, Player> consumer) {
        TrackedPlayers.forEach(blockEntity, player -> consumer.accept(element, player));
    }

    private boolean hasHeatBelowCached() {
        if (this.heatCheckTick++ % 20 == 0) {
            this.heated = hasHeatBelow();
        }
        return this.heated;
    }

    public void tick() {
        tickInternal();
        CookeryExtensionRegistry.instance().firePotTick(this);
        if (canSleep()) {
            this.ticker.sleep();
        }
    }

    private boolean canSleep() {
        if (animating || stirAnimationTicks > 0) {
            return false;
        }
        if (processingBlocked) {
            return true;
        }
        if (stage == PotStage.IDLE) {
            return (!hasOil || ingredients.isEmpty() || currentTick <= 0) && result.isEmpty();
        }
        if (stage == PotStage.COOKING && exactCooking == null) {
            return stirFryCount == 0
                    || (cookingPlan != null && cookingPlan.valid() && stirFryCount < cookingPlan.workRequired());
        }
        return false;
    }

    private void tickInternal() {
        if (processingBlocked) return;
        if (stage == PotStage.IDLE) {
            if (hasOil && !ingredients.isEmpty() && currentTick > 0 && hasHeatBelowCached()) {
                currentTick--;
                if (currentTick % 20 == 0 || currentTick == 0) {
                    blockEntity.world.blockEntityChanged(blockEntity.pos);
                }
                if (currentTick == 0) {
                    // shortcut: automatic preparation applies only to exact recipes; legacy flex pots retain manual startup.
                    FoodRecipeRegistry.instance().findExactRecipe(ApplianceType.POT,
                            ingredients.stream().map(Item::id).toList(), null).ifPresent(this::startExactCooking);
                }
            }
            return;
        }

        // 翻炒逻辑随已加载厨具 tick，展示任务/玩家追踪不能取消出锅判定。
        if (stage == PotStage.COOKING) {
            if (exactCooking != null) {
                if (stirAnimationTicks > 0) stirAnimationTicks--;
                animating = stirAnimationTicks > 0;
                boolean hasHeat = hasHeatBelowCached();
                boolean finished = exactCooking.tick(hasHeat);
                if (hasHeat) {
                    int remaining = exactCooking.remainingTicks();
                    if (remaining % 20 == 0 || finished) {
                        blockEntity.world.blockEntityChanged(blockEntity.pos);
                    }
                    if (remaining % 20 == 0) playCookingSound();
                }
                if (finished) completeCooking(null);
                stirringPlayer = null;
                return;
            }
            if (stirAnimationTicks > 0 && --stirAnimationTicks > 0) return;
            if (animating) {
                animating = false;
                blockEntity.world.blockEntityChanged(blockEntity.pos);
            }
            if (stirFryCount > 0) {
                ensureCookingPlan();
                if (!cookingPlan.valid()) {
                    blockProcessing();
                } else if (stirFryCount >= cookingPlan.workRequired()) {
                    completeCooking(stirringPlayer);
                }
            }
            stirringPlayer = null;
            return;
        }

        if (stage == PotStage.DONE || stage == PotStage.BURNT) {
            if (!hasHeatBelowCached()) return;
        }
        if (currentTick <= 0) return;
        currentTick--;
        if (exactCooking != null && (currentTick % 20 == 0 || currentTick == 0)) {
            blockEntity.world.blockEntityChanged(blockEntity.pos);
        }

        if (currentTick % 20 == 0) {
            playCookingSound();
            if (stage == PotStage.BURNT) {
                int newBrightness = PotElement.burntBrightness(currentTick, burntToCharcoalTime());
                if (newBrightness != lastSentBrightness) {
                    lastSentBrightness = newBrightness;
                    refreshDynamicElement((e, p) -> e.updateBrightness(p, newBrightness));
                }
            }
        }

        if (currentTick == 0) {
            if (stage == PotStage.DONE) {
                burnDish();
            } else if (stage == PotStage.BURNT) {
                dropCharcoal();
                resetPot();
            }
        }
    }

    // 盛出窗口过点烧焦成黑暗料理
    private void burnDish() {
        int prevCount = result.isEmpty() ? 0 : result.count();
        Item dark = InventoryUtils.createOrEmpty(behavior.burntResultItem);
        result = ItemUtils.isEmpty(dark) ? Item.empty() : dark.count(Math.max(1, prevCount));
        resultCarrier = result.isEmpty() ? null : behavior.burntResultCarrier;
        resultCarrierTag = null;
        cookedIngredientCount = ingredients.size();
        cookedDishCount = Math.max(1, prevCount);

        finishedGrade = null;
        stage = PotStage.BURNT;
        KitchenPort.notifyComparators(this);
        result = CookeryExtensionRegistry.instance().transformPotCookedResult(this, result, stage);
        currentTick = burntToCharcoalTime();
        lastSentBrightness = -1;
        element.deactivate();
        updateBlockState();
        blockEntity.updateConstantRenderers();
        element.refreshPackets();
        refreshDynamicElement(PotElement::update);
        blockEntity.world.blockEntityChanged(blockEntity.pos);
    }

    public void setOnStirFryCallback(BiConsumer<Player, PotController> callback) {
        this.onStirFryCallback = callback;
    }

    // 起炒条件 内置规则是在火上且已倒油 可用 PotCookConditions 整条覆写
    // 翻炒与一键投料共用起炒判定；无自定义条件时不构造快照
    public PotCookConditions.Verdict cookVerdict(boolean hasHeatSource, Player player) {
        if (player != null && PotCookConditions.instance().hasConditions()) {
            PotCookConditions.Verdict custom = PotCookConditions.instance().evaluate(
                    (org.bukkit.entity.Player) player.platformPlayer(), potState(hasHeatSource));
            if (custom != null) {
                return custom;
            }
        }
        if (!hasHeatSource) {
            return PotCookConditions.Verdict.deny(MessageKeys.POT_NEED_HEAT);
        }
        if (!hasOil) {
            return PotCookConditions.Verdict.deny(MessageKeys.POT_NEED_OIL_FIRST);
        }
        return PotCookConditions.Verdict.ALLOW;
    }

    private PotCookConditions.PotState potState(boolean hasHeatSource) {
        List<ItemStack> stacks = new ArrayList<>(ingredients.size());
        for (Item item : ingredients) {
            stacks.add(ItemStackUtils.getBukkitStack(item.minecraftItem()));
        }
        Location loc = new Location((World) blockEntity.world.world().platformWorld(),
                blockEntity.pos.x(), blockEntity.pos.y(), blockEntity.pos.z());
        return new PotCookConditions.PotState(loc, hasOil, hasHeatSource, List.copyOf(stacks), stirFryCount);
    }

    // 翻炒结果 IDLE 表示锅里没得炒 交回主手逻辑 DENIED 表示起炒条件没满足 已经提示过玩家
    public enum StirResult { OK, IDLE, DENIED }

    public StirResult stirFry(boolean hasHeatSource, Player player) {
        if (stage == PotStage.DONE || stage == PotStage.BURNT || animating || ingredients.isEmpty()
                || (exactCooking != null && exactCooking.enoughStirs(stirFryCount))) {
            return StirResult.IDLE;
        }
        if (processingBlocked || dispatchingStir) return StirResult.DENIED;
        dispatchingStir = true;
        try {
            return tryStir(hasHeatSource, player);
        } finally {
            dispatchingStir = false;
        }
    }

    private StirResult tryStir(boolean hasHeatSource, Player player) {
        // 起炒条件不满足就彻底拦下 不播动画不挥手 只提示 想改规则走 PotCookConditions
        PotCookConditions.Verdict verdict = cookVerdict(hasHeatSource, player);
        if (!verdict.allowed()) {
            if (player != null && verdict.message() != null) {
                player.sendActionBar(Localization.component(verdict.message()));
            }
            return StirResult.DENIED;
        }

        if (player != null) {
            Location stirLoc = new Location((World) blockEntity.world.world().platformWorld(), blockEntity.pos.x(), blockEntity.pos.y(), blockEntity.pos.z());
            PotStirFryEvent event = new PotStirFryEvent((org.bukkit.entity.Player) player.platformPlayer(), stirLoc, stirFryCount + 1);
            if (EventUtils.fireAndCheckCancel(event) || !blockEntity.isValid() || ingredients.isEmpty()
                    || stage == PotStage.DONE || stage == PotStage.BURNT) return StirResult.DENIED;
        }

        ensureCookingPlan();
        if (!cookingPlan.valid() || (!cookingPlan.matched() && !DeviceCrafting.allowedResult(behavior.failedResultItem))) {
            // A denied start is not a corrupt saved batch. Leave the pot editable and retryable.
            if (stage == PotStage.IDLE) cookingPlan = null;
            else blockProcessing();
            return StirResult.DENIED;
        }

        this.animating = true;
        this.stirAnimationTicks = STIR_ANIMATION_TICKS;
        this.stirringPlayer = player;
        this.seed = System.currentTimeMillis();

        if (onStirFryCallback != null && player != null) {
            try {
                onStirFryCallback.accept(player, this);
            } catch (RuntimeException | Error failure) {
                // An idle pot never ticks its animation timer. Don't leave it permanently locked.
                animating = false;
                stirAnimationTicks = 0;
                stirringPlayer = null;
                throw failure;
            }
            if (!animating || !blockEntity.isValid()) return StirResult.DENIED;
        }
        boolean firstStir = stirFryCount == 0;
        stirFryCount++;
        if (stage == PotStage.IDLE) stage = PotStage.COOKING;
        KitchenPort.notifyComparators(this);
        if (firstStir && player != null) player.sendActionBar(Localization.component(MessageKeys.POT_START_COOKING));

        element.refreshPackets();
        element.playStirFryAnimation();
        this.ticker.wakeUp();
        blockEntity.world.blockEntityChanged(blockEntity.pos);
        return StirResult.OK;
    }

    private void ensureCookingPlan() {
        if (cookingPlan == null) {
            if (exactCooking != null) {
                blockProcessing();
                cookingPlan = CookingPlan.invalid();
                return;
            }
            if (stage == PotStage.IDLE && stirFryCount == 0) {
                ExactFoodRecipe exact = FoodRecipeRegistry.instance().findExactRecipe(ApplianceType.POT,
                        ingredients.stream().map(Item::id).toList(), null).orElse(null);
                if (exact != null) {
                    startExactCooking(exact);
                    return;
                }
            }
            cookingPlan = FoodRecipeRegistry.instance().planFlex(ApplianceType.POT,
                    ingredients.stream().map(Item::id).toList(), null, Math.max(1, behavior.stirFryCount), ((org.bukkit.World) blockEntity.world.world().platformWorld()).getSeed());
            // 旧档已翻炒的批次仍沿用原厨具默认阈值。
            if (stirFryCount > 0) cookingPlan = cookingPlan.withWorkRequired(Math.max(1, behavior.stirFryCount));
        }
    }

    private void startExactCooking(ExactFoodRecipe recipe) {
        CookingPlan plan = recipe.plan(behavior.stirFryCount, ingredients.stream().map(Item::id).toList(), ((org.bukkit.World) blockEntity.world.world().platformWorld()).getSeed());
        cookingPlan = plan;
        if (!plan.valid()) return;
        exactCooking = new ExactPotCooking(recipe.cookingTime(), recipe.stirFryCount());
        currentTick = 0;
        stage = PotStage.COOKING;
        KitchenPort.notifyComparators(this);
        this.ticker.wakeUp();
        blockEntity.world.blockEntityChanged(blockEntity.pos);
    }

    private void blockProcessing() {
        if (processingBlocked) return;
        processingBlocked = true;
        animating = false;
        stirAnimationTicks = 0;
        stirringPlayer = null;
        java.util.logging.Logger.getLogger(PotController.class.getName()).warning(
                "炒锅配方快照无效或产物不可用，保留原料并暂停：" + blockEntity.pos);
        blockEntity.world.blockEntityChanged(blockEntity.pos);
    }

    private void completeCooking(Player triggerPlayer) {
        ensureCookingPlan();
        if (!cookingPlan.valid()) {
            blockProcessing();
            return;
        }
        boolean underStirred = exactCooking != null && !exactCooking.enoughStirs(stirFryCount);
        FoodRecipeResult fr = cookingPlan.matched() && !underStirred ? cookingPlan.buildResult().orElse(null) : null;
        if (cookingPlan.matched() && !underStirred && fr == null) {
            blockProcessing();
            return;
        }

        if (fr == null && !DeviceCrafting.allowedResult(behavior.failedResultItem)) {
            // Under-stirred exact recipes may fail even when their normal result was allowed.
            stage = PotStage.IDLE;
            exactCooking = null;
            cookingPlan = null;
            currentTick = 0;
            stirFryCount = 0;
            animating = false;
            stirAnimationTicks = 0;
            blockEntity.world.blockEntityChanged(blockEntity.pos);
            return;
        }
        Item failed;
        try {
            failed = fr == null ? InventoryUtils.createOrEmpty(behavior.failedResultItem) : Item.empty();
        } catch (RuntimeException unavailableOutput) {
            blockProcessing();
            return;
        }
        if (fr == null && ItemUtils.isEmpty(failed)) {
            blockProcessing();
            return;
        }

        this.stirFryCount = 0;
        this.hasOil = false;
        this.animating = false;
        this.stirAnimationTicks = 0;

        finishedGrade = fr == null ? null : cookingPlan.grade();
        if (fr != null) {
            result = fr.item().count(fr.count());
            resultCarrier = fr.carrier();
            resultCarrierTag = fr.carrierTag();
            stage = PotStage.DONE;
            currentTick = exactCooking == null ? behavior.cookDoneTime : ExactPotCooking.TAKEOUT_TICKS;
            // 出锅时才提示要拿什么盛 开炒前不提示 那会逼着每次都去查一遍配方表
            if (triggerPlayer != null) {
                notifyCooker(triggerPlayer, resultCarrier == null
                        ? Localization.component(MessageKeys.POT_DISH_READY_HAND)
                        : Localization.componentWithReplacement(MessageKeys.POT_DISH_READY, "%s",
                                ItemNames.displayName(resultCarrier)));
            }
        } else {
            result = failed.count(1);
            resultCarrier = result.isEmpty() ? null : behavior.failedResultCarrier;
            resultCarrierTag = null;
            stage = exactCooking == null ? PotStage.BURNT : PotStage.DONE;
            currentTick = exactCooking == null ? behavior.burntToCharcoalTime : ExactPotCooking.TAKEOUT_TICKS;
            lastSentBrightness = -1;
            if (triggerPlayer != null) notifyCooker(triggerPlayer, Localization.component(MessageKeys.POT_ALL_BURNT));
        }
        cookingPlan = null;
        result = CookeryExtensionRegistry.instance().transformPotCookedResult(this, result, stage);
        cookedIngredientCount = ingredients.size();
        cookedDishCount = result.isEmpty() ? 0 : result.count();
        KitchenPort.notifyComparators(this);
        heated = hasHeatBelow();

        element.deactivate();
        updateBlockState();
        blockEntity.updateConstantRenderers();
        element.refreshPackets();
        refreshDynamicElement(PotElement::update);
        blockEntity.world.blockEntityChanged(blockEntity.pos);
    }

    private void notifyCooker(Player player, net.momirealms.craftengine.libraries.adventure.text.Component message) {
        if (player.platformPlayer() instanceof org.bukkit.entity.Player bukkitPlayer) {
            SafeScheduler.runEntityOrNow(KaleidoscopeCookeryPlugin.instance(), bukkitPlayer, () -> player.sendActionBar(message));
        } else {
            player.sendActionBar(message);
        }
    }

    // 返回是否真的收下 一键投料据此决定扣不扣背包 拒收还扣就是凭空销毁材料
    public void stirByRedstone() {
        if (hasOil && !ingredients.isEmpty()) stirFry(hasHeatBelow(), null);
    }

    public boolean canAutomate(Item item) {
        if (stage != PotStage.IDLE || animating || processingBlocked || item.isEmpty()) return false;
        if (item.id().equals(behavior.oilItem)) return !hasOil && hasHeatBelow();
        return hasOil && ingredients.size() < MAX_INGREDIENTS && !StockpotIngredientRules.blocks(item)
                && !CookeryExtensionRegistry.instance().isPotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.ADD)
                && ApplianceFoodRegistry.instance().isAllowed(ApplianceType.POT, item.id());
    }

    public boolean automate(Item item) {
        if (!canAutomate(item)) return false;
        if (hasOil) return addIngredient(item.copyWithCount(1), hasHeatBelow(), null);
        setHasOil(true);
        return true;
    }

    public boolean addIngredient(Item item, boolean hasHeatSource, Player player) {
        if (CookeryExtensionRegistry.instance().isPotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.ADD)) {
            return false;
        }
        if (stage == PotStage.COOKING && exactCooking != null && !processingBlocked) return false;
        if (!ApplianceFoodRegistry.instance().isAllowed(ApplianceType.POT, item.id())) {
            if (player != null) player.sendActionBar(Localization.component(MessageKeys.POT_NOT_INGREDIENT));
            return false;
        }
        if (stage == PotStage.DONE || stage == PotStage.BURNT || animating || ingredients.size() >= MAX_INGREDIENTS) {
            return false;
        }
        resetBatchAfterEdit();
        int index = ingredients.size();
        ingredients.add(item);
        KitchenPort.notifyComparators(this);
        if (stage == PotStage.IDLE && hasOil) {
            currentTick = ExactPotCooking.PREPARATION_TICKS;
        }
        element.refreshSlotPacket(index);
        refreshDynamicElement((el, p) -> el.showIndex(p, index));
        this.ticker.wakeUp();
        blockEntity.world.blockEntityChanged(blockEntity.pos);
        return true;
    }

    public Item extractItem(Player player) {
        return extractItem(player, null);
    }

    public Item extractItem(Player player, Consumer<Item> deliver) {
        if (CookeryExtensionRegistry.instance().isPotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.EXTRACT)) {
            return null;
        }
        if (stage == PotStage.COOKING && exactCooking != null && !processingBlocked) return null;
        if (stage == PotStage.DONE || stage == PotStage.BURNT || animating || ingredients.isEmpty()) return null;
        boolean hotOil = hasOil;
        resetBatchAfterEdit();
        int index = ingredients.size() - 1;
        Item extracted = ingredients.remove(index);
        KitchenPort.notifyComparators(this);
        if (stage == PotStage.IDLE && hasOil) {
            currentTick = ingredients.isEmpty() ? 0 : ExactPotCooking.PREPARATION_TICKS;
        }
        element.refreshSlotPacket(index);
        refreshDynamicElement((el, p) -> el.hideIndex(p, index));
        this.ticker.wakeUp();
        blockEntity.world.blockEntityChanged(blockEntity.pos);
        // Commit removal and hand over the item before damage listeners can kill the player or change the pot.
        if (deliver != null) deliver.accept(extracted);
        if (hotOil && player != null) {
            org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
            double health = bukkitPlayer.getHealth() + bukkitPlayer.getAbsorptionAmount();
            player.damage(2, DAMAGE_GENERIC, null);
            if (bukkitPlayer.getHealth() + bukkitPlayer.getAbsorptionAmount() < health) {
                KaleidoscopeAdvancements.recordEvent(player, "hurt_when_takeout_from_pot");
            }
        }
        return extracted;
    }

    private void resetBatchAfterEdit() {
        // A discarded flex plan cannot remain COOKING with zero stirs and no active clock.
        if (stage == PotStage.COOKING || processingBlocked) {
            stage = PotStage.IDLE;
            currentTick = (hasOil && !ingredients.isEmpty()) ? ExactPotCooking.PREPARATION_TICKS : 0;
        }
        stirFryCount = 0;
        cookingPlan = null;
        exactCooking = null;
        processingBlocked = false;
    }

    public void resetPot() {
        finishedGrade = null;
        element.deactivate();
        animating = false;
        stirAnimationTicks = 0;
        stirringPlayer = null;
        cookingPlan = null;
        exactCooking = null;
        processingBlocked = false;
        ingredients.clear();
        hasOil = false;
        stirFryCount = 0;
        result = Item.empty();
        resultCarrier = null;
        resultCarrierTag = null;
        stage = PotStage.IDLE;
        currentTick = 0;
        KitchenPort.notifyComparators(this);
        lastSentBrightness = -1;
        heated = false;
        cookedIngredientCount = 0;
        cookedDishCount = 0;
        updateBlockState();
        blockEntity.updateConstantRenderers();
        element.refreshPackets();
        refreshDynamicElement(PotElement::hideAll);
        blockEntity.world.blockEntityChanged(blockEntity.pos);
        CookeryExtensionRegistry.instance().afterPotReset(this);
        this.ticker.wakeUp();
    }

    // 盛出后按剩余份数等比例回收食材 无论食材有没有跟着减都必须落盘
    // 只在 changed 时标脏会漏掉部分取出 区块卸载后成品数回滚可无限盛
    private void syncIngredientsToResult() {
        if (result.isEmpty()) {
            resetPot();
            return;
        }
        int remainingDishes = result.count();
        int target = cookedDishCount <= 0 ? ingredients.size()
                : Math.round((float) cookedIngredientCount * remainingDishes / cookedDishCount);

        boolean changed = false;
        while (ingredients.size() > target && !ingredients.isEmpty()) {
            ingredients.remove(ingredients.size() - 1);
            changed = true;
        }
        if (changed) {
            element.refreshPackets();
            refreshDynamicElement(PotElement::update);
        }
        blockEntity.world.blockEntityChanged(blockEntity.pos);
    }

    public void setHasOil(boolean hasOil) {
        if (this.hasOil != hasOil) {
            this.hasOil = hasOil;
            if (stage == PotStage.IDLE) currentTick = (hasOil && !ingredients.isEmpty()) ? ExactPotCooking.PREPARATION_TICKS : 0;
            updateBlockState();
            this.ticker.wakeUp();
            blockEntity.world.blockEntityChanged(blockEntity.pos);
        }
    }

    private boolean hasHeatBelow() {
        Object level = blockEntity.world.world().minecraftWorld();
        Object belowPos = LocationUtils.below(LocationUtils.toBlockPos(blockEntity.pos));
        return HeatSourceUtils.isHeatSource(level, belowPos);
    }

    private void updateBlockState() {
        var hasOilProperty = behavior.getHasOilProperty();
        if (hasOilProperty == null) return;
        ImmutableBlockState state = blockEntity.blockState;
        ImmutableBlockState newState = BlockStates.with(state, hasOilProperty, hasOil);
        var hasBaseProperty = behavior.getHasBaseProperty();
        if (hasBaseProperty != null) {
            newState = BlockStates.with(
                    newState,
                    hasBaseProperty,
                    BlockStates.value(state, hasBaseProperty, hasBaseProperty.defaultValue())
            );
        }
        var facingProperty = behavior.getFacingProperty();
        if (facingProperty != null) {
            newState = BlockStates.with(
                    newState,
                    facingProperty,
                    BlockStates.value(state, facingProperty, facingProperty.defaultValue())
            );
        }
        BlockStates.sync(blockEntity, newState);
    }

    private void dropCharcoal() {
        DropUtils.dropAtCenter(blockEntity, InventoryUtils.createOrEmpty(ItemKeys.CHARCOAL));
    }

    private void playCookingSound() {
        float volume = 0.5f + ThreadLocalRandom.current().nextFloat() * 0.5f;
        float pitch = 0.8f + ThreadLocalRandom.current().nextFloat() * 0.5f;
        blockEntity.world.world().playSound(Vec3d.atCenterOf(blockEntity.pos), SOUND_FIRE_AMBIENT, volume, pitch, SoundSource.BLOCK);
    }

    public PotStage stage() {
        return stage;
    }

    public boolean hasOil() {
        return hasOil;
    }

    public boolean isHeated() {
        return this.heated || hasHeatBelow();
    }

    public int stirFryCount() {
        return this.stirFryCount;
    }

    public int workRequired() {
        if (this.exactCooking != null) return this.exactCooking.requiredStirs();
        if (this.cookingPlan != null && this.cookingPlan.valid()) {
            return Math.max(1, this.cookingPlan.workRequired());
        }
        return Math.max(1, this.behavior.stirFryCount);
    }

    public boolean isExactCooking() {
        return this.exactCooking != null;
    }

    public int cookDoneTime() {
        return this.exactCooking == null ? this.behavior.cookDoneTime : ExactPotCooking.TAKEOUT_TICKS;
    }

    // 可盛出的份数
    // null 表示空手就能取
    public Key resultCarrierTag() {
        return resultCarrierTag;
    }

    public Key resultCarrier() {
        return resultCarrier;
    }

    public int resultCount() {
        return result.isEmpty() ? 0 : result.count();
    }

    public Item result() {
        return this.result;
    }

    public void setResult(Item result) {
        this.result = result == null ? Item.empty() : result;
        markDirty();
    }

    public void markDirty() {
        this.ticker.wakeUp();
        if (this.blockEntity.world != null) {
            this.blockEntity.world.blockEntityChanged(this.blockEntity.pos);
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

    // 只看不扣 供调用方在发可取消事件前预览
    public Item peekResult() {
        if (result.isEmpty()) {
            return Item.empty();
        }
        return CookeryExtensionRegistry.instance().transformPotServedItem(this, result.copyWithCount(1));
    }

    // 盛出后统一扣份数并落盘 别把 result 暴露出去让调用方自己改
    public void consumeResult(int amount) {
        if (amount <= 0 || result.isEmpty()) {
            return;
        }
        result.shrink(Math.min(amount, result.count()));
        this.ticker.wakeUp();
        syncIngredientsToResult();
    }

    public List<Item> ingredients() {
        return ingredientsView;
    }

    public long seed() {
        return seed;
    }

    public int currentTick() {
        return stage == PotStage.COOKING && exactCooking != null ? exactCooking.remainingTicks() : currentTick;
    }

    public int burntToCharcoalTime() {
        return exactCooking == null ? behavior.burntToCharcoalTime : ExactPotCooking.BURNT_TICKS;
    }

    @Override
    public boolean hasElement() {
        return true;
    }

    @Override
    public void gatherElements(Consumer<BlockEntityElement> consumer) {
        consumer.accept(element);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        automation().samplePower();
        CookeryExtensionRegistry.instance().firePotLoad(this);
        this.ticker.wakeUp();
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        CookeryExtensionRegistry.instance().firePotRemove(this);
        element.deactivate();
        animating = false;
        stirAnimationTicks = 0;
        stirringPlayer = null;
        if (!ingredients.isEmpty()) {
            List<Item> toDrop = new ArrayList<>(ingredients);
            ingredients.clear();
            for (Item item : toDrop) {
                DropUtils.dropOnRemove(blockEntity, item);
            }
        }
        super.onRemove();
    }

    @Override
    public void onUnload() {
        CookeryExtensionRegistry.instance().firePotUnload(this);
        element.deactivate();
        stirringPlayer = null;
        super.onUnload();
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        data.putLong(K_SEED, seed);
        data.putBoolean(K_HAS_OIL, hasOil);
        data.putInt(K_STIR_FRY_COUNT, stirFryCount);
        data.putInt(K_COOKING_STATUS, stage.ordinal());
        data.putInt(K_CURRENT_TICK, currentTick);
        data.putInt(K_STIR_ANIMATION_TICKS, stirAnimationTicks);
        data.putBoolean(K_PROCESSING_BLOCKED, processingBlocked);
        if (cookingPlan != null) data.put(K_PROCESSING_PLAN, cookingPlan.save());
        if (exactCooking != null) data.put(K_EXACT_COOKING, exactCooking.save());
        data.put(K_INGREDIENTS, BlockEntityNbt.saveItems(ingredients));
        // 继续使用列表格式以兼容旧存档中的多成品数据
        data.put(K_RESULTS, BlockEntityNbt.saveItems(result.isEmpty() ? List.of() : List.of(result)));
        if (resultCarrier != null) {
            data.putString(K_CARRIER, resultCarrier.asString());
            if (resultCarrierTag != null) data.putString(K_CARRIER_TAG, resultCarrierTag.asString());
        }
        data.putInt(K_COOKED_ING, cookedIngredientCount);
        data.putInt(K_COOKED_DISH, cookedDishCount);
        if (finishedGrade != null) data.putString("finished_grade", finishedGrade.name());
        tag.put(DATA_KEY, data);
        if (this.preservedExtensionTags != null && !this.preservedExtensionTags.isEmpty()) {
            for (Map.Entry<String, CompoundTag> entry : this.preservedExtensionTags.entrySet()) {
                tag.put(entry.getKey(), entry.getValue().copy());
            }
        }
        CookeryExtensionRegistry.instance().savePotCustomData(this, tag);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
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
            CookeryExtensionRegistry.instance().loadPotCustomData(this, tag);
            this.ticker.wakeUp();
            return;
        }

        int dataVersion = data.getInt(K_DATA_VERSION, Config.itemDataFixerUpperFallbackVersion());
        if (!CookeryExtensionRegistry.instance().isPotIngredientTransferGuarded(this, CookeryExtensionRegistry.TransferKind.LOAD)) {
            BlockEntityNbt.loadItems(data, K_INGREDIENTS, dataVersion, ingredients);
        }
        List<Item> loadedResults = new ArrayList<>(1);
        BlockEntityNbt.loadItems(data, K_RESULTS, dataVersion, loadedResults);
        result = loadedResults.isEmpty() ? Item.empty() : loadedResults.get(0);
        String carrier = data.getString(K_CARRIER, null);
        resultCarrier = carrier == null || carrier.isEmpty() ? null : Key.of(carrier);
        String carrierTag = data.getString(K_CARRIER_TAG, "");
        resultCarrierTag = resultCarrier == null || carrierTag.isEmpty() ? null : Key.of(carrierTag);

        seed = data.getLong(K_SEED, System.currentTimeMillis());
        hasOil = data.getBoolean(K_HAS_OIL, false);
        stirFryCount = data.getInt(K_STIR_FRY_COUNT, 0);
        stage = PotStage.fromOrdinal(data.getInt(K_COOKING_STATUS, 0));
        currentTick = data.getInt(K_CURRENT_TICK, 0);
        stirAnimationTicks = stage == PotStage.COOKING
                ? Math.max(0, Math.min(STIR_ANIMATION_TICKS, data.getInt(K_STIR_ANIMATION_TICKS, 0))) : 0;
        animating = stirAnimationTicks > 0;
        stirringPlayer = null;
        processingBlocked = data.getBoolean(K_PROCESSING_BLOCKED, false);
        cookingPlan = data.containsKey(K_PROCESSING_PLAN) ? CookingPlan.load(data.getCompound(K_PROCESSING_PLAN)) : null;
        exactCooking = null;
        if (data.containsKey(K_EXACT_COOKING)) {
            try {
                exactCooking = ExactPotCooking.load(data.getCompound(K_EXACT_COOKING));
                if (stage == PotStage.IDLE) throw new IllegalArgumentException("Idle pot has an exact batch");
                if (stage == PotStage.COOKING && (cookingPlan == null || !cookingPlan.valid() || !cookingPlan.matched()))
                    throw new IllegalArgumentException("Missing exact pot batch plan");
            } catch (RuntimeException malformed) {
                processingBlocked = true;
                cookingPlan = CookingPlan.invalid();
                animating = false;
                stirAnimationTicks = 0;
            }
        }
        // Older saves could retain a discarded flex batch after the last ingredient was taken out.
        if (stage == PotStage.COOKING && !processingBlocked && !animating && stirFryCount == 0
                && cookingPlan == null && exactCooking == null && result.isEmpty()) {
            resetBatchAfterEdit();
        }
        cookedIngredientCount = data.getInt(K_COOKED_ING, ingredients.size());
        cookedDishCount = data.getInt(K_COOKED_DISH, 0);
        finishedGrade = null;
        for (var grade : net.kaleidoscope.cookery.recipe.DishQuality.values()) {
            if (grade.name().equals(data.getString("finished_grade", ""))) finishedGrade = grade;
        }
        // 读档时先校验下方区块已加载且归当前区域所有 避免吞异常掩盖真实故障
        heated = false;
        if ((stage == PotStage.DONE || stage == PotStage.BURNT) && super.blockEntity.world != null) {
            org.bukkit.World bukkitWorld = (org.bukkit.World) super.blockEntity.world.world().platformWorld();
            int cx = super.blockEntity.pos.x() >> 4;
            int cz = super.blockEntity.pos.z() >> 4;
            if (bukkitWorld.isChunkLoaded(cx, cz) && org.bukkit.Bukkit.isOwnedByCurrentRegion(bukkitWorld, cx, cz)) {
                heated = hasHeatBelow();
            }
        }
        element.refreshPackets();
        CookeryExtensionRegistry.instance().loadPotCustomData(this, tag);
        this.ticker.wakeUp();
    }
}
