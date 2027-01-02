package net.kaleidoscope.cookery.block.behavior;
import net.kaleidoscope.cookery.api.event.SteamerBreakFullEvent;
import net.kaleidoscope.cookery.block.entity.SteamerController;
import net.kaleidoscope.cookery.block.entity.SteamerFlight;
import net.kaleidoscope.cookery.block.entity.SourcePrefilledSteamer;
import net.kaleidoscope.cookery.block.entity.SteamerLayerItem;
import net.kaleidoscope.lib.compat.NmsCompat;
import net.kaleidoscope.cookery.util.ConsoleMessages;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.WaterloggedBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitFallableBlock;
import net.momirealms.craftengine.bukkit.plugin.injector.FallingBlockEntityGenerator;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.item.behavior.BlockItem;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.sound.SoundSource;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.MutableBoolean;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.BlockHitResult;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.NBT;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.FallingBlock;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import net.momirealms.craftengine.proxy.minecraft.core.Vec3iProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.item.FallingBlockEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelAccessorProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelReaderProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.ScheduledTickAccessProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.dimension.DimensionTypeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BlocksProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.FallingBlockProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.StateHolderProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidStateProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidsProxy;
import org.bukkit.Location;
import net.kaleidoscope.cookery.util.EventUtils;
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.SupportStateUtils;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.MessageKeys;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import static net.momirealms.craftengine.core.block.UpdateFlags.UPDATE_ALL;

public final class SteamerBehavior extends WaterloggedBlockBehavior implements EntityBlock, BukkitFallableBlock {
    public static final BlockBehaviorFactory<SteamerBehavior> FACTORY = new Factory();

    // 掉落暂存 键为 FallingBlock 实体 值为下落前的蒸笼数据快照
    public static final Map<Object, PendingData> pendingData = new ConcurrentHashMap<>();
    private static final NamespacedKey PENDING_PDC_KEY = NamespacedKey.fromString("kaleidoscopecookery:steamer_pending");

    private static final Key PLACE_SOUND = Key.of("minecraft:block.wood.place");
    private static final Key BREAK_SOUND = Key.of("minecraft:block.wood.break");
    private static final Key LID_SOUND = Key.of("minecraft:block.barrel.close");
    public static final Key STOVE_BLOCK_KEY = Key.of("kaleidoscopecookery:stove");

    public int campfireStackHeight = Integer.MAX_VALUE;
    public int stoveStackHeight = Integer.MAX_VALUE;
    public int cookingTime = 200;
    public int particleInterval = 20;
    public int particleCount = 3;

    public static final String TYPE_BOTTOM = "bottom";
    public static final String TYPE_DOUBLE = "double";

    private int controllerId;
    private Property<String> typeProperty;
    private Property<Boolean> hasLidProperty;
    private Property<Boolean> hasBaseProperty;
    private Property<Direction> facingProperty;

    private SteamerBehavior(BlockDefinition blockDefinition, Property<Boolean> wet) {
        super(blockDefinition, wet);
    }

    @Override public boolean canPlaceLiquid(Object block, Object[] args) {
        return waterloggedProperty != null && super.canPlaceLiquid(block, args);
    }
    @Override public boolean placeLiquid(Object block, Object[] args) {
        return waterloggedProperty != null && super.placeLiquid(block, args);
    }
    @Override public Object pickupBlock(Object block, Object[] args) {
        return waterloggedProperty == null ? net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy.EMPTY : super.pickupBlock(block, args);
    }

    // 下落数据快照
    public static class PendingData {
        public final CompoundTag tag;
        public final ImmutableBlockState steamerState;
        public final int controllerId;
        public final SteamerFlight flight;

        public PendingData(CompoundTag tag, ImmutableBlockState steamerState, int controllerId) {
            this.tag = tag;
            this.steamerState = steamerState;
            this.controllerId = controllerId;
            this.flight = SteamerFlight.create(steamerState);
        }
    }

    private void persistPending(FallingBlock fb, PendingData data) {
        if (fb == null || PENDING_PDC_KEY == null) {
            return;
        }
        try {
            CompoundTag wrapper = new CompoundTag();
            wrapper.put("data", data.tag);
            wrapper.putString("block_id", data.steamerState.owner().value().id().asString());
            wrapper.putString("type", data.steamerState.get(this.typeProperty));
            wrapper.putBoolean("has_lid", data.steamerState.get(this.hasLidProperty));
            wrapper.putBoolean("has_base", data.steamerState.get(this.hasBaseProperty));
            wrapper.putString("facing", data.steamerState.get(this.facingProperty).name());
            fb.getPersistentDataContainer().set(PENDING_PDC_KEY, PersistentDataType.BYTE_ARRAY, NBT.toBytes(wrapper));
        } catch (IOException | RuntimeException e) {
            KaleidoscopeCookeryPlugin.instance().getLogger().log(Level.WARNING,
                    "Failed to persist falling steamer data into PDC", e);
        }
    }

    public static boolean hasPendingPdc(FallingBlock fb) {
        return fb != null && PENDING_PDC_KEY != null
                && fb.getPersistentDataContainer().has(PENDING_PDC_KEY, PersistentDataType.BYTE_ARRAY);
    }

    private static PendingData readPendingPdc(FallingBlock fb) {
        if (!hasPendingPdc(fb)) {
            return null;
        }
        byte[] bytes = fb.getPersistentDataContainer().get(PENDING_PDC_KEY, PersistentDataType.BYTE_ARRAY);
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            CompoundTag wrapper = NBT.fromBytes(bytes);
            if (wrapper == null) {
                return null;
            }
            String blockIdStr = wrapper.getString("block_id");
            if (blockIdStr == null || blockIdStr.isEmpty()) {
                return null;
            }
            BlockDefinition def = CraftEngineBlocks.byId(Key.of(blockIdStr));
            if (def == null) {
                return null;
            }
            SteamerBehavior behavior = def.defaultState().behavior().getFirst(SteamerBehavior.class);
            if (behavior == null) {
                return null;
            }
            String type = wrapper.getString("type", TYPE_BOTTOM);
            boolean hasLid = wrapper.getBoolean("has_lid", false);
            boolean hasBase = wrapper.getBoolean("has_base", false);
            Direction facing = Direction.NORTH;
            String facingStr = wrapper.getString("facing");
            if (facingStr != null && !facingStr.isEmpty()) {
                try {
                    Direction parsed = Direction.valueOf(facingStr);
                    if (parsed.axis().isHorizontal()) {
                        facing = parsed;
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
            ImmutableBlockState state = def.defaultState()
                    .with(behavior.typeProperty, TYPE_DOUBLE.equals(type) ? TYPE_DOUBLE : TYPE_BOTTOM)
                    .with(behavior.hasLidProperty, hasLid)
                    .with(behavior.hasBaseProperty, hasBase)
                    .with(behavior.facingProperty, facing);
            if (behavior.waterloggedProperty != null) {
                state = state.with(behavior.waterloggedProperty, false);
            }
            CompoundTag dataTag = wrapper.getCompound("data");
            return new PendingData(dataTag != null ? dataTag : new CompoundTag(), state, behavior.controllerId);
        } catch (IOException | RuntimeException e) {
            KaleidoscopeCookeryPlugin.instance().getLogger().log(Level.WARNING,
                    "Failed to restore falling steamer data from PDC", e);
            return null;
        }
    }

    public static PendingData restorePendingIfPresent(FallingBlock fb, Object nmsEntity) {
        if (fb == null || nmsEntity == null) {
            return null;
        }
        PendingData existing = pendingData.get(nmsEntity);
        if (existing != null) {
            return existing;
        }
        PendingData restored = readPendingPdc(fb);
        if (restored == null) {
            return null;
        }
        fb.setDropItem(false);
        PendingData raced = pendingData.putIfAbsent(nmsEntity, restored);
        if (raced != null) {
            if (restored.flight != null) {
                restored.flight.close();
            }
            return raced;
        }
        return restored;
    }

    public static void detachMemoryPending(Object fallingBlock) {
        PendingData data = pendingData.remove(fallingBlock);
        if (data != null && data.flight != null) {
            data.flight.close();
        }
    }

    public static PendingData takePending(Object fallingBlock) {
        PendingData data = pendingData.remove(fallingBlock);
        FallingBlock fb = null;
        if (fallingBlock != null) {
            org.bukkit.entity.Entity bukkitEntity = EntityProxy.INSTANCE.getBukkitEntity(fallingBlock);
            if (bukkitEntity instanceof FallingBlock falling) {
                fb = falling;
            }
        }
        if (data == null && fb != null) {
            data = readPendingPdc(fb);
        }
        if (fb != null && PENDING_PDC_KEY != null) {
            fb.getPersistentDataContainer().remove(PENDING_PDC_KEY);
        }
        if (data != null && data.flight != null) {
            data.flight.close();
        }
        return data;
    }

    // 由 SteamerFallingBlockListener 在领地插件取消落地事件、且落点不受支撑时调用 
    // 此时 CE 不会再触发 onLand / onBrokenAfterFall 需手动掉落以免蒸笼及内容物丢失 
    public static void dropPendingSteamer(Object level, Object blockPos, Object fallingBlockEntity) {
        PendingData data = takePending(fallingBlockEntity);
        if (data == null) {
            return;
        }
        SteamerBehavior behavior = data.steamerState.behavior().getFirst(SteamerBehavior.class);
        if (behavior != null) {
            behavior.dropSteamer(level, blockPos, data);
        }
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        World level = context.getLevel();
        CEWorld world = level.storageWorld();
        BlockEntity blockEntity = world.getBlockEntityAtIfLoaded(context.getClickedPos());
        if (blockEntity == null) {
            return InteractionResult.PASS;
        }
        SteamerController controller = blockEntity.controller.get(SteamerController.class, this.controllerId);
        if (controller == null) {
            return InteractionResult.PASS;
        }

        BlockPos clickedPos = context.getClickedPos();
        if (!InteractGuard.canInteract(player, level, clickedPos)) {
            return InteractionResult.PASS;
        }

        // 蒸笼操作不涉及工具 只认主手 副手触发直接放行
        if (context.getHand() == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS;
        }
        InteractionHand hand = InteractionHand.MAIN_HAND;
        Item itemInHand = player.getItemInHand(hand);

        ImmutableBlockState above = level.getBlock(clickedPos.above()).customBlockState();
        boolean steamAbove = above != null && above.owner().value() == super.blockDefinition;
        if (itemInHand.isEmpty() && player.isSecondaryUseActive() && (state.get(hasLidProperty) || !steamAbove)) {
            return handleLid(level, clickedPos, state, player, hand);
        }
        if (!itemInHand.isEmpty() && isThisSteamerItem(itemInHand)) {
            return handleStackSteamer(context, state, level, player, hand, itemInHand);
        }
        var nmsLevel = level.minecraftWorld();
        var abovePos = LocationUtils.toBlockPos(clickedPos.above());
        // The original steamer has an inset footprint; a CE visual carrier may instead be sturdy.
        if (!steamAbove && SupportStateUtils.isSturdyDown(nmsLevel, abovePos, BlockGetterProxy.INSTANCE.getBlockState(nmsLevel, abovePos))) {
            return InteractionResult.PASS;
        }
        if (!itemInHand.isEmpty() && controller.canSteam(itemInHand)) {
            int placed = 0;
            while (placed < itemInHand.count() && controller.tryAddOne(itemInHand)) placed++;
            if (placed > 0) {
                InventoryUtils.shrinkHeld(player, itemInHand, placed);
                player.swingHand(hand);
                playSound(level, Vec3d.atCenterOf(clickedPos), PLACE_SOUND);
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }
        return handleTakeFood(level, clickedPos, state, controller, player, hand, steamAbove);
    }

    private InteractionResult handleLid(World level, BlockPos pos, ImmutableBlockState state, Player player, InteractionHand hand) {
        boolean covered = !state.get(hasLidProperty);
        var next = state.with(hasLidProperty, covered);
        if (!LevelWriterProxy.INSTANCE.setBlock(level.minecraftWorld(), LocationUtils.toBlockPos(pos),
                next.customBlockState().minecraftState(), UPDATE_ALL)) return InteractionResult.FAIL;
        var actual = controllerAt(level.storageWorld(), pos);
        if (actual != null) actual.setHasLid(covered);
        player.swingHand(hand);
        playSound(level, Vec3d.atCenterOf(pos), LID_SOUND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private InteractionResult handleStackSteamer(UseOnContext context, ImmutableBlockState state, World level, Player player, InteractionHand hand, Item itemInHand) {
        int cap = stackHeightCap(level, context.getClickedPos());
        if (stackLayerCount(level, context.getClickedPos()) >= cap) {
            player.sendActionBar(Localization.componentWithReplacement(MessageKeys.STEAMER_MAX_LAYERS, "{max}", String.valueOf(cap)));
            return InteractionResult.SUCCESS_AND_CANCEL;
        }

        // 向上找到第一个可放置的层
        BlockPos placePos = context.getClickedPos();
        ImmutableBlockState walkState = state;
        int maxY = ((org.bukkit.World) level.platformWorld()).getMaxHeight();
        while (walkState != null
                && walkState.owner().value() == super.blockDefinition
                && !walkState.get(hasLidProperty)
                && TYPE_DOUBLE.equals(walkState.get(typeProperty))
                && placePos.y() < maxY - 1) {
            placePos = placePos.above();
            walkState = level.getBlock(placePos).customBlockState();
        }

        BlockHitResult hitResult = new BlockHitResult(context.getClickedLocation(), Direction.UP, placePos, false);
        BlockPlaceContext placeContext = new BlockPlaceContext(level, player, hand, itemInHand, hitResult);
        // 叠笼实际放置点是向上 walk 出的新位置 与点击位可能跨领地 放动作前再校验目标位置
        if (!InteractGuard.canPlace(player, level, placePos)) {
            return InteractionResult.PASS;
        }

        ImmutableBlockState targetState = level.getBlock(placePos).customBlockState();

        boolean sameSteamer = targetState != null && targetState.owner().value() == super.blockDefinition;
        boolean canStackHere = sameSteamer
                ? TYPE_BOTTOM.equals(targetState.get(typeProperty)) && !targetState.get(hasLidProperty)
                : level.getBlock(placePos).canBeReplaced(placeContext);
        if (canStackHere) {
            return placeSteamer(placeContext);
        }
        return InteractionResult.PASS;
    }

    private InteractionResult handleTakeFood(World level, BlockPos pos, ImmutableBlockState state, SteamerController controller,
                                             Player player, InteractionHand hand, boolean steamAbove) {
        var extracted = controller.takeFoods();
        if (!extracted.isEmpty()) {
            for (Item stack : extracted) deliver(player, stack);
            player.swingHand(hand);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (state.get(hasLidProperty) || steamAbove || controller.getItemCount() != 0) return InteractionResult.PASS;
        if (!InteractGuard.canBreak(player, level, pos.x(), pos.y(), pos.z())) return InteractionResult.PASS;
        Item returned = InventoryUtils.createOrEmpty(super.blockDefinition.id(), player);
        if (returned.isEmpty()) return InteractionResult.FAIL;
        var nmsLevel = level.minecraftWorld();
        var nmsPos = LocationUtils.toBlockPos(pos);
        boolean changed = TYPE_DOUBLE.equals(state.get(typeProperty))
                ? LevelWriterProxy.INSTANCE.setBlock(nmsLevel, nmsPos,
                    state.with(typeProperty, TYPE_BOTTOM).customBlockState().minecraftState(), UPDATE_ALL)
                // Original takeFood explicitly clears the final half, even in an isolated water cell.
                // Ordinary mining remains on the native removeBlock path and its fluid semantics.
                : LevelWriterProxy.INSTANCE.setBlock(nmsLevel, nmsPos, BlocksProxy.AIR$defaultState, UPDATE_ALL);
        if (!changed) return InteractionResult.FAIL;
        deliver(player, returned);
        player.swingHand(hand);
        playSound(level, Vec3d.atCenterOf(pos), BREAK_SOUND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private static void deliver(Player player, Item stack) {
        if (player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty()) player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        else InventoryUtils.give(player, stack);
    }

    private boolean isThisSteamerItem(Item item) {
        Optional<ItemDefinition> def = item.getDefinition();
        if (def.isEmpty()) {
            return false;
        }
        MutableBoolean sameId = new MutableBoolean(false);
        def.get().behavior().let(BlockItem.class, b -> {
            if (b.block().equals(super.blockDefinition.id())) {
                sameId.set(true);
            }
        });
        return sameId.booleanValue();
    }

    private BlockPos stackBottom(World level, BlockPos anyPos) {
        BlockPos bottom = anyPos;
        while (true) {
            BlockPos below = bottom.below();
            ImmutableBlockState s = level.getBlock(below).customBlockState();
            if (s == null || s.owner().value() != super.blockDefinition) {
                break;
            }
            bottom = below;
        }
        return bottom;
    }

    private int stackLayerCount(World level, BlockPos anyPos) {
        int layers = 0;
        BlockPos p = stackBottom(level, anyPos);
        while (true) {
            ImmutableBlockState s = level.getBlock(p).customBlockState();
            if (s == null || s.owner().value() != super.blockDefinition) {
                break;
            }
            layers += TYPE_DOUBLE.equals(s.get(typeProperty)) ? 2 : 1;
            p = p.above();
        }
        return layers;
    }

    private int stackHeightCap(World level, BlockPos anyPos) {
        Object nmsLevel = level.minecraftWorld();
        Object belowPos = LocationUtils.below(LocationUtils.toBlockPos(stackBottom(level, anyPos)));
        Object belowState = BlockGetterProxy.INSTANCE.getBlockState(nmsLevel, belowPos);
        ImmutableBlockState belowCustom = BlockStateUtils.getOptionalCustomBlockState(belowState).orElse(null);
        if (belowCustom != null && belowCustom.owner().value().id().equals(STOVE_BLOCK_KEY)) {
            return stoveStackHeight;
        }
        if (HeatSourceUtils.isHeatSource(nmsLevel, belowPos)) {
            return campfireStackHeight;
        }
        return Integer.MAX_VALUE;
    }

    private InteractionResult placeSteamer(BlockPlaceContext context) {
        ImmutableBlockState newState = placementState(context, super.blockDefinition.defaultState(), true);
        if (newState == null) {
            return InteractionResult.PASS;
        }

        BlockPos pos = context.getClickedPos();
        World level = context.getLevel();
        CEWorld storage = level.storageWorld();
        var nmsPos = LocationUtils.toBlockPos(pos);
        var nmsLevel = level.minecraftWorld();
        var before = BlockGetterProxy.INSTANCE.getBlockState(nmsLevel, nmsPos);
        var existing = level.getBlock(pos).customBlockState();
        boolean merging = existing != null && existing.owner().value() == super.blockDefinition;
        Item held = context.getItem();
        boolean prefilled = SourcePrefilledSteamer.isMarked(held);
        boolean portable = SteamerLayerItem.isMarked(held);
        var payload = prefilled ? SourcePrefilledSteamer.prepare(held) : null;
        var layer = portable ? SteamerLayerItem.read(held) : null;
        if ((prefilled && payload == null) || (portable && layer == null) || (prefilled && portable)) return InteractionResult.FAIL;
        boolean marked = prefilled || portable;

        var prior = controllerAt(storage, pos);
        CompoundTag saved = null;
        if (merging) {
            if (prior == null || (marked && !prior.canLoadPrefilledLayer(SourcePrefilledSteamer.LAYER_SIZE))) return InteractionResult.FAIL;
            saved = new CompoundTag();
            prior.saveCustomData(saved);
            // A change of native carrier may recreate the CE controller. Do not also drop its inputs.
            prior.markFallingAway();
        }
        try {
            if (!LevelWriterProxy.INSTANCE.setBlock(nmsLevel, nmsPos, newState.customBlockState().minecraftState(), UPDATE_ALL)) {
                return InteractionResult.FAIL;
            }
            var placed = controllerAt(storage, pos);
            if (placed != null && saved != null && placed != prior) placed.loadCustomData(saved);
            int offset = merging ? SteamerLayerItem.SLOTS : 0;
            if (placed == null || (prefilled && !placed.loadPrefilledLayer(payload, offset)) || (portable && !placed.restoreLayer(layer, offset))) {
                if (placed != null) placed.markFallingAway();
                try {
                    if (!LevelWriterProxy.INSTANCE.setBlock(nmsLevel, nmsPos, before, UPDATE_ALL)) {
                        throw new IllegalStateException("Could not restore steamer before item debit: " + pos);
                    }
                    var restored = controllerAt(storage, pos);
                    if (saved != null) {
                        if (restored == null) throw new IllegalStateException("Could not restore steamer contents: " + pos);
                        restored.loadCustomData(saved);
                        restored.clearFallingAway();
                        restored.refreshElementState();
                    }
                } finally {
                    if (placed != null) placed.clearFallingAway();
                }
                return InteractionResult.FAIL;
            }
            placed.refreshElementState();
        } finally {
            if (prior != null && merging) prior.clearFallingAway();
        }

        InventoryUtils.shrinkHeld(context.getPlayer(), context.getItem(), 1);
        context.getPlayer().swingHand(context.getHand());
        playSound(context.getLevel(), Vec3d.atCenterOf(pos), PLACE_SOUND);

        BlockEntity belowEntity = context.getLevel().storageWorld().getBlockEntityAtIfLoaded(pos.below());
        if (belowEntity != null) {
            SteamerController belowController = belowEntity.controller.get(SteamerController.class, this.controllerId);
            if (belowController != null) {
                belowController.refreshElementState();
            }
        }
        return InteractionResult.SUCCESS;
    }

    private SteamerController controllerAt(CEWorld storage, BlockPos pos) {
        var entity = storage.getBlockEntityAtIfLoaded(pos);
        return entity == null ? null : entity.controller.get(SteamerController.class, controllerId);
    }

    @Override
    public void neighborChanged(Object thisBlock, Object[] args) {
        LevelAccessorProxy.INSTANCE.scheduleTick$0(args[1], args[2], thisBlock, 2);
        org.bukkit.World bukkitWorld = LevelProxy.INSTANCE.getWorld(args[1]);
        if (bukkitWorld != null) {
            var ceWorld = BukkitWorldManager.instance().getWorld(bukkitWorld.getUID());
            if (ceWorld != null) {
                SteamerController controller = controllerAt(ceWorld.storageWorld(), LocationUtils.fromBlockPos(args[2]));
                if (controller != null) {
                    controller.onEnvironmentChanged();
                }
            }
        }
    }

    @Override
    public void tick(Object thisBlock, Object[] args) {
        Object blockState = args[0], level = args[1], blockPos = args[2];
        Optional<ImmutableBlockState> optionalCustomState = BlockStateUtils.getOptionalCustomBlockState(blockState);
        if (optionalCustomState.isEmpty()) {
            return;
        }
        ImmutableBlockState customState = optionalCustomState.get();

        // 世界底部以下不触发下落
        int minY = DimensionTypeProxy.INSTANCE.getMinY(LevelReaderProxy.INSTANCE.dimensionType(level));
        if (Vec3iProxy.INSTANCE.getY(blockPos) < minY) {
            return;
        }

        Object belowPos = LocationUtils.below(blockPos);
        Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowPos);

        if (!FallingBlockProxy.INSTANCE.isFree(belowState)) {
            return;
        }

        // 快照 NBT 并切断原方块实体的掉落 转交给下落实体
        BlockPos pos = LocationUtils.fromBlockPos(blockPos);
        CompoundTag tag = new CompoundTag();
        BlockEntity blockEntity = BukkitWorldManager.instance().getWorld(
                LevelProxy.INSTANCE.getWorld(level).getUID()).storageWorld().getBlockEntityAtIfLoaded(pos);
        SteamerController controller = blockEntity == null ? null
                : blockEntity.controller.get(SteamerController.class, this.controllerId);
        if (controller != null) {
            controller.saveCustomData(tag);
            controller.markFallingAway();
        }

        Object fallingBlockEntity;
        net.kaleidoscope.cookery.block.listener.SteamerTransientBlockListener.beginFall();
        try {
            fallingBlockEntity = FallingBlockEntityGenerator.fall(level, blockPos, blockState);
        } finally {
            net.kaleidoscope.cookery.block.listener.SteamerTransientBlockListener.endFall();
        }
        var airborne = customState.with(hasBaseProperty, false);
        if (waterloggedProperty != null) airborne = airborne.with(waterloggedProperty, false);
        PendingData pending = new PendingData(tag, airborne, this.controllerId);
        // CE 26.9 returns an unspawned entity when the change-block event is cancelled.
        if (fallingBlockEntity == null || !EntityProxy.INSTANCE.getBukkitEntity(fallingBlockEntity).isValid()) {
            if (BlockGetterProxy.INSTANCE.getBlockState(level, blockPos) == blockState) {
                if (controller != null) {
                    controller.clearFallingAway();
                }
            } else {
                dropSteamer(level, blockPos, pending);
            }
            return;
        }
        var entity = EntityProxy.INSTANCE.getBukkitEntity(fallingBlockEntity);
        if (entity instanceof FallingBlock f) {
            f.setDropItem(false);
            persistPending(f, pending);
        }
        // The generator must read the wet original to leave its water behind; flight is dry.
        FallingBlockEntityProxy.INSTANCE.setBlockState(fallingBlockEntity, airborne.customBlockState().minecraftState());
        pendingData.put(fallingBlockEntity, pending);
        // Initial pairing can happen inside fall(), before the pending entry exists.
        if (pending.flight != null && entity instanceof org.bukkit.entity.FallingBlock block) {
            for (var viewer : block.getTrackedBy()) pending.flight.track(block, viewer);
        }
    }

    @Override
    public void onLand(Object thisBlock, Object[] args) {
        Object level = args[0];
        Object blockPos = args[1];
        Object fallingBlock = args[4];
        PendingData data = takePending(fallingBlock);
        if (data == null) {
            return;
        }

        BlockPos landPos = LocationUtils.fromBlockPos(blockPos);
        CEWorld ceWorld = BukkitWorldManager.instance().getWorld(
                LevelProxy.INSTANCE.getWorld(level).getUID()).storageWorld();

        var placed = data.steamerState.with(hasBaseProperty, shouldHasBase(level, landPos));
        if (waterloggedProperty != null) placed = placed.with(waterloggedProperty, hasSourceWater(args[3]));
        if (FallingBlockProxy.INSTANCE.isFree(BlockGetterProxy.INSTANCE.getBlockState(level, LocationUtils.below(blockPos)))) {
            LevelWriterProxy.INSTANCE.setBlock(level, blockPos, args[3], UPDATE_ALL);
            dropSteamer(level, blockPos, data);
            return;
        }
        LevelWriterProxy.INSTANCE.setBlock(level, blockPos, placed.customBlockState().minecraftState(), UPDATE_ALL);
        SteamerController controller = controllerAt(ceWorld, landPos);
        if (controller == null) {
            dropSteamer(level, blockPos, data);
            return;
        }
        controller.loadCustomData(data.tag);
        controller.refreshElementState();
        ceWorld.blockEntityChanged(landPos);
    }

    @Override
    public void onBrokenAfterFall(Object thisBlock, Object[] args) {
        Object level = args[0];
        Object blockPos = args[1];
        Object fallingBlock = args[2];
        PendingData data = takePending(fallingBlock);
        if (data != null) {
            dropSteamer(level, blockPos, data);
        }
    }

    private void dropSteamer(Object level, Object blockPos, PendingData data) {
        try {
            CEWorld ceWorld = BukkitWorldManager.instance().getWorld(
                    LevelProxy.INSTANCE.getWorld(level).getUID()).storageWorld();
            BlockPos pos = LocationUtils.fromBlockPos(blockPos);
            Vec3d dropPos = Vec3d.atCenterOf(pos);

            var saved = data.tag.getCompound(SteamerController.DATA_KEY);
            int layers = TYPE_DOUBLE.equals(data.steamerState.get(typeProperty)) ? 2 : 1;
            Key steamerKey = data.steamerState.owner().value().id();
            for (int layer = 0; layer < layers; layer++) {
                Item basket = InventoryUtils.createOrEmpty(steamerKey);
                if (!basket.isEmpty()) ceWorld.world().dropItemNaturally(dropPos, SteamerController.packSavedLayer(basket, saved, layer));
            }
        } catch (Exception e) {
            KaleidoscopeCookeryPlugin.instance().getLogger().log(Level.SEVERE,
                    ConsoleMessages.t("steamer.drop_failed"), e);
        }
    }

    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return placementState(context, state, false);
    }

    private ImmutableBlockState placementState(BlockPlaceContext context, ImmutableBlockState state, boolean stackTransaction) {
        Item item = context.getItem();
        boolean prefilled = SourcePrefilledSteamer.isMarked(item), portable = SteamerLayerItem.isMarked(item);
        if ((prefilled && portable) || (prefilled && SourcePrefilledSteamer.prepare(item) == null) || (portable && SteamerLayerItem.read(item) == null)) return null;
        boolean marked = prefilled || portable;
        BlockPos clickedPos = context.getClickedPos();
        ImmutableBlockState existingState = context.getLevel().getBlock(clickedPos).customBlockState();

        // A filled stack may only replace a half through the transactional branch that keeps its existing slots.
        if (existingState != null && existingState.owner().value() == super.blockDefinition) {
            if (marked && !stackTransaction) return null;
            return existingState.with(this.typeProperty, TYPE_DOUBLE);
        }

        Object level = context.getLevel().minecraftWorld();
        boolean wet = hasSourceWater(BlockGetterProxy.INSTANCE.getBlockState(level, LocationUtils.toBlockPos(clickedPos)));
        if (wet && waterloggedProperty == null) return null; // An older external pack must not drain water.
        var placed = state.with(typeProperty, TYPE_BOTTOM).with(facingProperty, context.getHorizontalDirection().opposite())
                .with(hasBaseProperty, shouldHasBase(level, clickedPos));
        return waterloggedProperty == null ? placed : placed.with(waterloggedProperty, wet);
    }

    private static boolean hasSourceWater(Object state) {
        return FluidStateProxy.INSTANCE.getType(BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.getFluidState(state)) == FluidsProxy.WATER;
    }

    @Override
    public Object updateShape(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        Object level = args[updateShape$level];
        Object blockPos = args[updateShape$blockPos];
        Direction nmsDirection = DirectionUtils.fromNMSDirection(args[updateShape$direction]);

        LevelAccessorProxy.INSTANCE.scheduleTick$0(level, blockPos, thisBlock, 2);

        ImmutableBlockState customState = BlockStateUtils.getOptionalCustomBlockState(blockState).orElse(null);
        if (customState == null || customState.isEmpty()) {
            return blockState;
        }

        if (waterloggedProperty != null && customState.get(waterloggedProperty)) {
            if (VersionHelper.isOrAbove1_21_2) ScheduledTickAccessProxy.INSTANCE.scheduleTick$1(args[2], blockPos, FluidsProxy.WATER, 5);
            else LevelAccessorProxy.INSTANCE.scheduleTick$1(level, blockPos, FluidsProxy.WATER, 5);
        }

        // 上方接蒸笼时收起盖子
        if (nmsDirection == Direction.UP && this.hasLidProperty != null) {
            ImmutableBlockState neighborCustomState = BlockStateUtils.getOptionalCustomBlockState(args[updateShape$neighborState]).orElse(null);
            if (neighborCustomState != null && neighborCustomState.owner().value() == super.blockDefinition) {
                return customState.with(this.hasLidProperty, false).customBlockState().minecraftState();
            }
        }

        // 下方变化时同步底座
        if (nmsDirection == Direction.DOWN && this.hasBaseProperty != null) {
            boolean shouldHaveBase = shouldHasBase(level, LocationUtils.fromBlockPos(blockPos));
            if (customState.get(this.hasBaseProperty) != shouldHaveBase) {
                return customState.with(this.hasBaseProperty, shouldHaveBase).customBlockState().minecraftState();
            }
        }
        return blockState;
    }

    @Override
    public Object playerWillDestroy(Object thisBlock, Object[] args) {
        Object nmsPlayer = args.length > 3 ? args[3] : null;
        CEWorld ceWorld = BukkitWorldManager.instance().getWorld(
                LevelProxy.INSTANCE.getWorld(args[0]).getUID()).storageWorld();
        BlockEntity be = ceWorld.getBlockEntityAtIfLoaded(LocationUtils.fromBlockPos(args[1]));
        SteamerController c = be != null ? be.controller.get(SteamerController.class, this.controllerId) : null;
        if (c == null) {
            return args[2];
        }

        var actor = bukkitPlayer(nmsPlayer);
        var state = BlockStateUtils.getOptionalCustomBlockState(args[2]).orElse(null);
        if (actor != null && state != null) {
            BlockPos pos = LocationUtils.fromBlockPos(args[1]);
            Location location = new Location((org.bukkit.World) ceWorld.world().platformWorld(), pos.x(), pos.y(), pos.z());
            boolean suppressContents = c.isFullOfFinishedProducts()
                    && EventUtils.fireAndCheckCancel(new SteamerBreakFullEvent(actor, location, c.finishedProductStacks()));
            if (suppressContents) c.markSkipFoodDrop();
            try {
                SteamerLayerItem.captureBreak(KaleidoscopeCookeryPlugin.instance(), actor, location, state, c);
            } finally {
                if (suppressContents) c.clearSkipFoodDrop();
            }
        }
        return args[2];
    }

    private static org.bukkit.entity.Player bukkitPlayer(Object nmsPlayer) {
        return NmsCompat.bukkitPlayer(nmsPlayer);
    }

    @Override
    public boolean canBeReplaced(BlockPlaceContext context, ImmutableBlockState state) {
        String type = state.get(this.typeProperty);
        if (!TYPE_BOTTOM.equals(type)) {
            return false;
        }
        if (ItemUtils.isEmpty(context.getItem()) || context.getItem().getDefinition().isEmpty()) {
            return false;
        }
        return isThisSteamerItem(context.getItem());
    }

    @Override
    public boolean canSurvive(Object thisBlock, Object[] args) {
        return true;
    }

    private boolean shouldHasBase(Object level, BlockPos pos) {
        Object belowNmsPos = LocationUtils.below(LocationUtils.toBlockPos(pos));
        Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowNmsPos);
        ImmutableBlockState belowCustomState = BlockStateUtils.getOptionalCustomBlockState(belowState).orElse(null);
        if (belowCustomState != null && belowCustomState.owner().value() == super.blockDefinition) return false;
        if (FallingBlockProxy.INSTANCE.isFree(belowState)) return false;
        if (StateHolderProxy.INSTANCE.hasProperty(belowState, NmsCompat.litBlockStateProperty()) ||
                (belowCustomState != null && belowCustomState.getProperty("lit") != null) || HeatSourceUtils.isHeatSource(level, belowNmsPos)) return true;
        return !SupportStateUtils.isSturdyUp(level, belowNmsPos, belowState);
    }

    private void playSound(World world, Vec3d pos, Key sound) {
        world.playSound(pos, sound, 1.0f, 1.0f, SoundSource.BLOCK);
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity blockEntity) {
        return new SteamerController(blockEntity, this);
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    public int getControllerId() {
        return this.controllerId;
    }

    public Property<String> getTypeProperty() {
        return typeProperty;
    }

    public Property<Boolean> getHasLidProperty() {
        return hasLidProperty;
    }

    public Property<Boolean> getHasBaseProperty() {
        return hasBaseProperty;
    }

    public Property<Direction> getFacingProperty() {
        return facingProperty;
    }

    private static class Factory implements BlockBehaviorFactory<SteamerBehavior> {
        @Override
        public SteamerBehavior create(BlockDefinition block, ConfigSection section) {
            Property<Boolean> wet = block.getProperty("waterlogged") == null ? null
                    : BlockBehaviorFactory.getProperty(section.path(), block, "waterlogged", Boolean.class);
            SteamerBehavior behavior = new SteamerBehavior(block, wet);
            behavior.typeProperty = BlockBehaviorFactory.getProperty(section.path(), block, "type", String.class);
            behavior.hasLidProperty = BlockBehaviorFactory.getProperty(section.path(), block, "has_lid", Boolean.class);
            behavior.hasBaseProperty = BlockBehaviorFactory.getProperty(section.path(), block, "has_base", Boolean.class);
            behavior.facingProperty = BlockBehaviorFactory.getProperty(section.path(), block, "facing", Direction.class);

            behavior.cookingTime = BehaviorConfig.getInt(section, behavior.cookingTime, "cooking_time", "cooking-time");
            behavior.campfireStackHeight = BehaviorConfig.getInt(section, behavior.campfireStackHeight, "campfire_stack_height", "campfire-stack-height");
            behavior.stoveStackHeight = BehaviorConfig.getInt(section, behavior.stoveStackHeight, "stove_stack_height", "stove-stack-height");
            behavior.particleInterval = BehaviorConfig.getInt(section, behavior.particleInterval, "particle_interval", "particle-interval");
            behavior.particleCount = BehaviorConfig.getInt(section, behavior.particleCount, "particle_count", "particle-count");
            return behavior;
        }
    }

    // pendingData 握着 NMS 实体的强引用 关服时 runLater 不会再跑 必须显式清
    public static void clearAll() {
        pendingData.values().forEach(data -> {
            if (data.flight != null) data.flight.close();
        });
        pendingData.clear();
    }
}
