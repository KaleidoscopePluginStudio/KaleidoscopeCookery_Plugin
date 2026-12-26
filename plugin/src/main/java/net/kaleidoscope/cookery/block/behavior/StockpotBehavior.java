package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.cookery.item.RecipeBinder;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.block.entity.StockpotStage;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;

import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.core.DirectionProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.SupportTypeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import org.bukkit.Location;
import net.momirealms.craftengine.core.entity.player.Player;
import org.bukkit.inventory.ItemStack;
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.kaleidoscope.cookery.util.SupportStateUtils;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.Hands;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.MessageKeys;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.ItemMatch;
import net.kaleidoscope.cookery.item.ItemNames;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.FlexFoodRecipe;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.SoupBaseRegistry;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.kaleidoscope.cookery.api.event.StockpotExtractDishEvent;
import net.kaleidoscope.cookery.util.EventUtils;

import java.util.List;
import java.util.Objects;
import org.bukkit.Bukkit;

public final class StockpotBehavior extends BukkitBlockBehavior implements EntityBlock, net.momirealms.craftengine.core.block.behavior.WorldlyContainerHolder {
    private static KitchenPort port(Object[] args) {
        var world = net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy.INSTANCE.getWorld(args[1]);
        var pos = net.momirealms.craftengine.bukkit.util.LocationUtils.fromBlockPos(args[2]);
        var owner = net.kaleidoscope.lib.block.BlockControllers.interactive(world, pos, StockpotController.class);
        return owner == null ? null : owner.automation();
    }

    @Override public Object getContainer(Object block, Object[] args) {
        var port = port(args);
        return port == null ? null : port.container();
    }
    @Override public boolean hasAnalogOutputSignal(Object block, Object[] args) { return true; }
    @Override public int getAnalogOutputSignal(Object block, Object[] args) {
        var port = port(args);
        return port == null ? 0 : port.signal();
    }
    @Override public void entityInside(Object block, Object[] args) {
        if (net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy.INSTANCE.getBukkitEntity(args[3])
                instanceof org.bukkit.entity.Item drop) {
            var port = port(args);
            if (port != null) port.absorb(drop);
        }
    }
    @Override public void neighborChanged(Object block, Object[] args) {
        var port = port(args);
        if (port != null) port.powerChanged();
    }


    private static final AtomicBoolean CHAIN_SUPPORT_WARNED = new AtomicBoolean();
    public static final BlockBehaviorFactory<StockpotBehavior> FACTORY = new Factory();
    private static final Key SOUND_LID_PLACE = Key.of("minecraft:block.lantern.place");
    private static final Key SOUND_LID_BREAK = Key.of("minecraft:block.lantern.break");
    private static final Key SOUND_BUCKET_EMPTY = Key.of("minecraft:item.bucket.empty");
    private static final Key SOUND_BUCKET_EMPTY_LAVA = Key.of("minecraft:item.bucket.empty_lava");
    private static final Key SOUND_BUCKET_FILL = Key.of("minecraft:item.bucket.fill");
    private static final Key SOUND_BUCKET_FILL_LAVA = Key.of("minecraft:item.bucket.fill_lava");
    private static final Key SOUND_ITEM_PICKUP = Key.of("minecraft:entity.item.pickup");
    private static final Key SOUND_EXTRACT_SOUP = Key.of("minecraft:block.honey_block.hit");
    private static final String MOUNT_NONE = "none";
    private static final String MOUNT_BASE = "base";
    private static final String MOUNT_CHAINS = "chains";
    private int controllerId;
    private Property<Boolean> hasLidProperty;
    private Property<String> mountProperty;
    private Property<Direction> facingProperty;

    public int animChunkRadius = TrackedPlayers.DEFAULT_ANIM_CHUNK_RADIUS;
    public int particleInterval = 20;
    public int particleCount = 3;
    public int cookingTime = 400;
    public int failedCookingTime = 300;
    public Key lidItem = ItemKeys.STOCKPOT_LID;
    public Key bowlItem = ItemKeys.BOWL;
    public Key recipeItemNoRecipe = ItemKeys.RECIPE_ITEM_NO_RECIPE;
    public Key recipeItemHasRecipe = ItemKeys.RECIPE_ITEM_HAS_RECIPE;
    // 没配出菜的产物与它的盛出容器 容器写 minecraft:air 表示空手就能盛
    // 原版谜之炖菜自带 use_remainder 吃完会自己退碗 别再登记进 dish_carrier 否则退两个
    public Key failedResultItem = ItemKeys.SUSPICIOUS_STEW;
    public Key failedResultCarrier = ItemKeys.BOWL;

    public StockpotBehavior(BlockDefinition blockDefinition) {
        super(blockDefinition);
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        CEWorld world = context.getLevel().storageWorld();
        BlockEntity blockEntity = world.getBlockEntityAtIfLoaded(context.getClickedPos());
        if (blockEntity == null) {
            return InteractionResult.PASS;
        }

        StockpotController controller = blockEntity.controller.get(StockpotController.class, this.controllerId);
        if (controller == null) {
            return InteractionResult.PASS;
        }

        World level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!InteractGuard.canInteract(player, level, pos)) {
            return InteractionResult.PASS;
        }

        // 只处理主手那次调用 避免主副手各触发一次
        if (context.getHand() == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS;
        }
        InteractionHand mainHand = InteractionHand.MAIN_HAND;
        Item mainItem = player.getItemInHand(mainHand);

        // 锅盖与食谱本 工具副手优先
        InteractionHand toolHand = Hands.toolHand(player, this::isStockpotTool);
        Item toolItem = player.getItemInHand(toolHand);

        // 盖上锅盖 工具
        InteractionResult result = handleAddLid(context, state, controller, player, toolHand, toolItem);
        if (result != InteractionResult.PASS) {
            return result;
        }

        // 取下锅盖 空手 只认主手
        result = handleRemoveLid(context, state, controller, player, mainHand, mainItem);
        if (result != InteractionResult.PASS) {
            return result;
        }

        // 无锅盖时处理汤底/食材/食谱
        if (!state.get(hasLidProperty)) {
            // 汤底 只认主手
            result = handleSoupBase(context, controller, player, mainHand, mainItem);
            if (result != InteractionResult.PASS) {
                return result;
            }

            // 食谱本 工具
            result = handleRecipe(context, controller, player, toolHand, toolItem);
            if (result != InteractionResult.PASS) {
                return result;
            }

            // 食材 只认主手
            result = handleIngredient(context, controller, player, mainHand, mainItem);
            if (result != InteractionResult.PASS) {
                return result;
            }
        }

        // 盛出成品 只认主手
        result = handleExtractDish(state, controller, player, mainHand, mainItem, pos, world);
        if (result != InteractionResult.PASS) {
            return result;
        }

        return InteractionResult.PASS;
    }

    // 高汤锅的工具类物品 锅盖 食谱本 走副手优先
    private boolean isStockpotTool(Item item) {
        return ItemMatch.is(item, lidItem)
                || ItemMatch.is(item, recipeItemNoRecipe)
                || ItemMatch.is(item, recipeItemHasRecipe) || RecipeBinder.isBinder(item);
    }

    // 盖上锅盖
    private InteractionResult handleAddLid(UseOnContext context, ImmutableBlockState state, StockpotController controller,
                                           Player player,
                                           InteractionHand hand, Item itemInHand) {
        if (ItemMatch.is(itemInHand, lidItem) && !state.get(hasLidProperty)) {
            if (controller.addLid(itemInHand)) {
                InventoryUtils.shrinkHeld(player, itemInHand, 1);
                updateLidState(context, state, true);
                context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), SOUND_LID_PLACE, 0.5f, 0.5f);
                KaleidoscopeAdvancements.recordEvent(player, "use_lid_on_stockpot");
                player.swingHand(hand);
                if (controller.stage() == StockpotStage.PUT_INGREDIENT && !controller.ingredients().isEmpty()) {
                    player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_START_STEWING));
                }
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }
        return InteractionResult.PASS;
    }

    // 取下锅盖
    private InteractionResult handleRemoveLid(UseOnContext context, ImmutableBlockState state, StockpotController controller,
                                              Player player,
                                              InteractionHand hand, Item itemInHand) {
        if (itemInHand.isEmpty() && state.get(hasLidProperty)) {
            Item lid = controller.removeLid();
            if (lid != null) {
                InventoryUtils.giveOrHold(player, hand, lid);
                updateLidState(context, state, false);
                context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), SOUND_LID_BREAK, 0.5f, 0.5f);
                player.swingHand(hand);
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }
        return InteractionResult.PASS;
    }

    // 放入/舀出汤底
    private InteractionResult handleSoupBase(UseOnContext context, StockpotController controller,
                                             Player player,
                                             InteractionHand hand, Item itemInHand) {
        // 放入汤底
        if (SoupBaseRegistry.instance().isSoupBase(itemInHand.id())) {
            Key soupBucketId = itemInHand.id();
            if (controller.addSoupBase(soupBucketId, HeatSourceUtils.isHeatSourceBelow(context))) {
                KaleidoscopeAdvancements.recordEvent(player, "put_soup_base_in_stockpot");
                InventoryUtils.shrinkHeld(player, itemInHand, 1);
                InventoryUtils.giveOrHold(player, hand, InventoryUtils.createOrEmpty(ItemKeys.BUCKET));
                Key emptySound = ItemKeys.LAVA_BUCKET.equals(soupBucketId) ? SOUND_BUCKET_EMPTY_LAVA : SOUND_BUCKET_EMPTY;
                context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), emptySound, 1.0f, 1.0f);
                player.swingHand(hand);
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }

        // 舀出汤底
        if (ItemMatch.is(itemInHand, ItemKeys.BUCKET)) {
            if (controller.stage() == StockpotStage.PUT_INGREDIENT && controller.ingredients().isEmpty()) {
                Item extractedSoup = controller.extractSoupBase();
                if (extractedSoup != null) {
                    InventoryUtils.shrinkHeld(player, itemInHand, 1);
                    InventoryUtils.giveOrHold(player, hand, extractedSoup);
                    Key fillSound = ItemKeys.LAVA_BUCKET.equals(extractedSoup.id()) ? SOUND_BUCKET_FILL_LAVA : SOUND_BUCKET_FILL;
                    context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), fillSound, 1.0f, 1.0f);
                    player.swingHand(hand);
                    return InteractionResult.SUCCESS_AND_CANCEL;
                }
            }
            return InteractionResult.SUCCESS_AND_CANCEL;
        }

        return InteractionResult.PASS;
    }

    // 食谱 一键投料 / 记录食谱
    private InteractionResult handleRecipe(UseOnContext context, StockpotController controller,
                                           Player player,
                                           InteractionHand hand, Item itemInHand) {
        if (!ItemMatch.is(itemInHand, recipeItemNoRecipe) && !ItemMatch.is(itemInHand, recipeItemHasRecipe) && !RecipeBinder.isBinder(itemInHand)) {
            return InteractionResult.PASS;
        }
        InteractionResult intercepted = CookeryExtensionRegistry.instance().beforeStockpotRecipe(
                controller, player, hand, itemInHand);
        if (intercepted != null) {
            return intercepted;
        }

        ItemStack bukkitStack = RecipeBinder.resolve(itemInHand);
        if (bukkitStack == null) return InteractionResult.SUCCESS_AND_CANCEL;

        if (RecipeUtils.hasRecipe(bukkitStack)) {
            // 一键投料
            if (controller.stage() == StockpotStage.PUT_INGREDIENT && controller.ingredients().isEmpty()) {
                boolean filled = RecipeUtils.tryAutoFill(
                        (org.bukkit.entity.Player) player.platformPlayer(),
                        bukkitStack,
                        ApplianceType.STOCKPOT, controller.soupBaseId(), failedResultItem,
                        controller::addIngredient
                );
                if (filled) {
                    context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), SOUND_ITEM_PICKUP, 0.2f, 1.0f);
                    player.swingHand(hand);
                } else {
                    player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_NOT_ENOUGH_INGREDIENTS));
                }
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            return InteractionResult.PASS;
        }

        // 记录食谱
        if (controller.stage() == StockpotStage.PUT_INGREDIENT && !controller.ingredients().isEmpty()) {
            List<Key> inputs = controller.ingredients().stream().map(Item::id).toList();
            Key liquid = controller.soupBaseId();
            long seed = ((org.bukkit.entity.Player) player.platformPlayer()).getWorld().getSeed();
            var plan = FoodRecipeRegistry.instance().planFlex(ApplianceType.STOCKPOT, inputs, liquid, Math.max(1, cookingTime), seed);
            var record = RecipeUtils.recordCookingPlan(InventoryUtils.createOrEmpty(recipeItemHasRecipe), ApplianceType.STOCKPOT,
                    plan, failedResultItem, inputs, liquid);
            if (record.isEmpty()) player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_NO_RECIPE));
            else {
                InventoryUtils.shrinkHeld(player, itemInHand, 1);
                InventoryUtils.giveOrHold(player, hand, record.get());
                player.swingHand(hand);
                player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_RECIPE_SAVED));
            }
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        List<Key> ingredientIds = controller.stage() == StockpotStage.FINISHED && !controller.lastCookedIngredients().isEmpty()
                ? controller.lastCookedIngredients() : null;
        // 锅里没料也没有上一次的记录 什么都没发生 交回原版
        if (ingredientIds == null) {
            return InteractionResult.PASS;
        }
        FlexFoodRecipe matchedRecipe = FoodRecipeRegistry.instance()
                .findBestFlexRecipe(ApplianceType.STOCKPOT, ingredientIds, controller.soupBaseId())
                .orElse(null);
        if (matchedRecipe == null) {
            player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_NO_RECIPE));
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        Item hasRecipeItem = InventoryUtils.createOrEmpty(recipeItemHasRecipe);
        ItemStack recorded = ItemStackUtils.getBukkitStack(hasRecipeItem.minecraftItem());
        RecipeUtils.setRecipeItem(recorded, matchedRecipe.id(), "flex", ingredientIds, controller.soupBaseId());
        if (!RecipeUtils.hasRecipe(recorded)) return InteractionResult.SUCCESS_AND_CANCEL;
        InventoryUtils.shrinkHeld(player, itemInHand, 1);
        Item ceRecorded = BukkitItemManager.instance().wrap(recorded);
        InventoryUtils.giveOrHold(player, hand, ceRecorded);
        player.swingHand(hand);
        player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_RECIPE_SAVED));
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 加入/取出食材
    private InteractionResult handleIngredient(UseOnContext context, StockpotController controller,
                                               Player player,
                                               InteractionHand hand, Item itemInHand) {
        InteractionResult intercepted = CookeryExtensionRegistry.instance().beforeStockpotIngredient(
                controller, player, hand, itemInHand);
        if (intercepted != null) {
            return intercepted;
        }
        // 加入食材
        if (!itemInHand.isEmpty() && !isStockpotTool(itemInHand)
                && controller.ingredients().size() < StockpotController.MAX_INGREDIENTS) {
            if (controller.addIngredient(itemInHand.copyWithCount(1))) {
                InventoryUtils.shrinkHeld(player, itemInHand, 1);
                context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), SOUND_ITEM_PICKUP, 0.2f, 1.0f);
                player.swingHand(hand);
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }

        // 取出食材
        if (itemInHand.isEmpty()) {
            Item extracted = controller.extractIngredient(player, item -> InventoryUtils.giveOrHold(player, hand, item));
            if (!extracted.isEmpty()) {
                context.getLevel().playBlockSound(Vec3d.atCenterOf(context.getClickedPos()), SOUND_ITEM_PICKUP, 0.2f, 1.0f);
                player.swingHand(hand);
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }

        return InteractionResult.PASS;
    }

    // 盛出成品
    private InteractionResult handleExtractDish(ImmutableBlockState state, StockpotController controller,
                                                Player player, InteractionHand hand, Item itemInHand,
                                                BlockPos pos, CEWorld world) {
        if (controller.stage() != StockpotStage.FINISHED || state.get(hasLidProperty)) {
            return InteractionResult.PASS;
        }
        BlockEntity owner = controller.blockEntity();
        org.bukkit.entity.Player actor = (org.bukkit.entity.Player) player.platformPlayer();
        Location loc = new Location((org.bukkit.World) world.world().platformWorld(), pos.x, pos.y, pos.z);
        if (controller.syrupUses() > 0) {
            Item preview = itemInHand.isEmpty() ? Item.empty() : controller.peekSyrupResult(itemInHand.id());
            if (preview.isEmpty()) {
                player.sendActionBar(Localization.component(MessageKeys.STOCKPOT_NEED_FRUIT_SKEWER));
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            Key expectedCarrier = itemInHand.id();
            ItemStack dish = ItemStackUtils.getBukkitStack(preview.minecraftItem());
            StockpotExtractDishEvent event = new StockpotExtractDishEvent(actor, loc, dish);
            if (EventUtils.fireAndCheckCancel(event)) {
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(loc)
                    || !actor.isOnline() || !actor.isValid() || actor.isDead()
                    || !owner.isValid() || world.getBlockEntityAtIfLoaded(pos, false) != owner
                    || event.dish() == null || event.dish().isEmpty()) {
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            Item liveHeld = player.getItemInHand(hand);
            if (liveHeld.isEmpty() || !liveHeld.id().equals(expectedCarrier)) {
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            Item finalResult = BukkitItemManager.instance().wrap(event.dish());
            if (finalResult.isEmpty() || controller.takeOutSyrupResult(expectedCarrier).isEmpty()) {
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            InventoryUtils.shrinkHeld(player, liveHeld, 1);
            InventoryUtils.giveOrHold(player, hand, finalResult);
            world.world().playBlockSound(Vec3d.atCenterOf(pos), SOUND_EXTRACT_SOUP, 0.8f, 1.0f);
            player.swingHand(hand);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        // 盛装容器由配方的 carrier 决定 carrier 为空表示空手就能盛
        Key carrier = controller.resultCarrier();
        boolean holding = carrier == null ? itemInHand.isEmpty() : ItemMatch.is(itemInHand, carrier);
        if (!holding) {
            player.sendActionBar(carrier == null
                    ? Localization.component(MessageKeys.STOCKPOT_USE_HAND)
                    : Localization.componentWithReplacement(MessageKeys.STOCKPOT_USE_BOWL, "%s",
                            ItemNames.displayName(carrier)));
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        // 先预览再发事件 事件取消时不能已经扣掉份数 否则监听器一取消这份汤就没了
        Item preview = controller.peekResult();
        if (preview.isEmpty()) {
            return InteractionResult.PASS;
        }

        ItemStack dish = ItemStackUtils.getBukkitStack(preview.minecraftItem());
        StockpotExtractDishEvent event = new StockpotExtractDishEvent(actor, loc, dish);
        if (EventUtils.fireAndCheckCancel(event)) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        // 事件回调可能破坏汤锅、清空结果或替换玩家手持物品，提交前必须全量复验快照
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(loc)
                || !actor.isOnline() || !actor.isValid() || actor.isDead()
                || !owner.isValid() || world.getBlockEntityAtIfLoaded(pos, false) != owner
                || !Objects.equals(controller.resultCarrier(), carrier)
                || !ItemMatch.is(controller.peekResult(), preview.id())
                || event.dish() == null || event.dish().isEmpty()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        Item liveHeld = player.getItemInHand(hand);
        boolean stillHolding = carrier == null ? liveHeld.isEmpty() : ItemMatch.is(liveHeld, carrier);
        if (!stillHolding) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        Item finalResult = BukkitItemManager.instance().wrap(event.dish());
        var grade = controller.grade();
        int portions = controller.finishedMax();
        if (finalResult.isEmpty() || controller.takeOutResult().isEmpty()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (grade != null) player.sendActionBar(grade.tip(portions));
        // 空手盛出的菜不扣任何东西
        if (carrier != null) {
            InventoryUtils.shrinkHeld(player, liveHeld, 1);
        }
        InventoryUtils.giveOrHold(player, hand, finalResult);
        world.world().playBlockSound(Vec3d.atCenterOf(pos), SOUND_EXTRACT_SOUP, 0.8f, 1.0f);
        player.swingHand(hand);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private void updateLidState(UseOnContext context, ImmutableBlockState state, boolean hasLid) {
        ImmutableBlockState newState = state.with(hasLidProperty, hasLid);
        LevelWriterProxy.INSTANCE.setBlock(
                context.getLevel().minecraftWorld(),
                LocationUtils.toBlockPos(context.getClickedPos()),
                newState.customBlockState().minecraftState(),
                3
        );
    }

    @Override
    public Object updateShape(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        Object level = args[updateShape$level];
        Object blockPos = args[updateShape$blockPos];
        Object direction = args[updateShape$direction];
        Object neighborState = args[updateShape$neighborState];

        ImmutableBlockState customState = BlockStateUtils.getOptionalCustomBlockState(blockState).orElse(null);
        if (customState == null || customState.isEmpty()) return blockState;

        Direction nmsDirection = DirectionUtils.fromNMSDirection(direction);

        if (nmsDirection == Direction.DOWN) {
            String currentMount = customState.get(this.mountProperty);
            if (!MOUNT_CHAINS.equals(currentMount)) {
                Object belowPos = LocationUtils.below(blockPos);
                Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowPos);
                String targetMount = !SupportStateUtils.isSturdyUp(level, belowPos, belowState) ? MOUNT_BASE : MOUNT_NONE;
                if (!targetMount.equals(currentMount)) {
                    return customState.with(this.mountProperty, targetMount)
                            .customBlockState().minecraftState();
                }
            }
        }

        if (nmsDirection == Direction.UP) {
            Object abovePos = LocationUtils.above(blockPos);
            Object aboveState = BlockGetterProxy.INSTANCE.getBlockState(level, abovePos);
            boolean shouldHaveChains = canHangChains(level, abovePos, aboveState);
            String targetMount;
            if (shouldHaveChains) {
                targetMount = MOUNT_CHAINS;
            } else {
                Object belowPos = LocationUtils.below(blockPos);
                Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowPos);
                targetMount = !SupportStateUtils.isSturdyUp(level, belowPos, belowState) ? MOUNT_BASE : MOUNT_NONE;
            }
            if (!targetMount.equals(customState.get(this.mountProperty))) {
                return customState
                        .with(this.mountProperty, targetMount)
                        .customBlockState().minecraftState();
            }
        }

        return blockState;
    }

    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        Object level = context.getLevel().minecraftWorld();
        Object clickedPos = LocationUtils.toBlockPos(context.getClickedPos());

        Object abovePos = LocationUtils.above(clickedPos);
        Object aboveState = BlockGetterProxy.INSTANCE.getBlockState(level, abovePos);
        boolean shouldHaveChains = canHangChains(level, abovePos, aboveState);

        String targetMount;
        if (shouldHaveChains) {
            targetMount = MOUNT_CHAINS;
        } else {
            Object belowPos = LocationUtils.below(clickedPos);
            Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowPos);
            targetMount = !SupportStateUtils.isSturdyUp(level, belowPos, belowState) ? MOUNT_BASE : MOUNT_NONE;
        }

        return state.with(this.mountProperty, targetMount);
    }

    private boolean canHangChains(Object level, Object abovePos, Object aboveState) {
        try {
            return BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(
                    aboveState, level, abovePos, DirectionProxy.DOWN, SupportTypeProxy.CENTER);
        } catch (Exception e) {
            if (!CHAIN_SUPPORT_WARNED.compareAndSet(false, true)) {
                return false;
            }
            KaleidoscopeCookeryPlugin.instance().getLogger().log(Level.WARNING,
                    "无法检查方块能否挂链子 汤锅链子外观将不显示", e);
            return false;
        }
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity blockEntity) {
        return new StockpotController(blockEntity, this);
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    public Property<Boolean> getHasLidProperty() {
        return hasLidProperty;
    }

    public Property<String> getMountProperty() {
        return mountProperty;
    }

    public Property<Direction> getFacingProperty() {
        return facingProperty;
    }

    private static class Factory implements BlockBehaviorFactory<StockpotBehavior> {
        @Override
        public StockpotBehavior create(BlockDefinition block, ConfigSection section) {
            StockpotBehavior behavior = new StockpotBehavior(block);
            behavior.hasLidProperty = BlockBehaviorFactory.getProperty(section.path(), block, "has_lid", Boolean.class);
            behavior.mountProperty = BlockBehaviorFactory.getProperty(section.path(), block, "mount", String.class);
            behavior.facingProperty = BlockBehaviorFactory.getProperty(section.path(), block, "facing", Direction.class);

            behavior.animChunkRadius = BehaviorConfig.getInt(section, behavior.animChunkRadius, "animation_view_distance", "animation-view-distance");
            behavior.particleInterval = BehaviorConfig.getInt(section, behavior.particleInterval, "particle_interval", "particle-interval");
            behavior.particleCount = BehaviorConfig.getInt(section, behavior.particleCount, "particle_count", "particle-count");
            behavior.cookingTime = BehaviorConfig.getInt(section, behavior.cookingTime, "cooking_time", "cooking-time");
            behavior.failedCookingTime = Math.max(1, BehaviorConfig.getInt(section, behavior.failedCookingTime,
                    "failed_cooking_time", "failed-cooking-time"));
            behavior.lidItem = Key.of(BehaviorConfig.getString(section, behavior.lidItem.asString(), "lid_item", "lid-item"));
            behavior.bowlItem = Key.of(BehaviorConfig.getString(section, behavior.bowlItem.asString(), "bowl_item", "bowl-item"));
            behavior.recipeItemNoRecipe = Key.of(BehaviorConfig.getString(section, behavior.recipeItemNoRecipe.asString(), "recipe_item_no_recipe", "recipe-item-no-recipe"));
            behavior.recipeItemHasRecipe = Key.of(BehaviorConfig.getString(section, behavior.recipeItemHasRecipe.asString(), "recipe_item_has_recipe", "recipe-item-has-recipe"));
            behavior.failedResultItem = BehaviorConfig.getKey(section, behavior.failedResultItem, "failed_result_item", "failed-result-item");
            behavior.failedResultCarrier = BehaviorConfig.getCarrier(section, behavior.failedResultCarrier, "failed_result_carrier", "failed-result-carrier");
            return behavior;
        }
    }
}
