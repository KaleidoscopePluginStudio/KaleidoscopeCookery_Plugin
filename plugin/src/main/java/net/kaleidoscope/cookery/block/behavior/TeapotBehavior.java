package net.kaleidoscope.cookery.block.behavior;
import net.kaleidoscope.cookery.block.entity.TeapotController;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.lib.compat.NmsCompat;

import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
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
import net.momirealms.craftengine.core.block.setting.PushReaction;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.core.DirectionProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.SupportTypeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.ItemMatch;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.SupportStateUtils;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TeapotBehavior extends BukkitBlockBehavior implements EntityBlock {
    public static final BlockBehaviorFactory<TeapotBehavior> FACTORY = new Factory();
    private static final String MOUNT_NONE = "none";
    private static final String MOUNT_CHAINS = "chains";
    private static final long PENDING_TTL_NANOS = 5_000_000_000L;
    private static final int PENDING_PRUNE_THRESHOLD = 64;

    private record PosKey(UUID worldId, int x, int y, int z) {
        static PosKey of(UUID worldId, BlockPos pos) {
            return new PosKey(worldId, pos.x(), pos.y(), pos.z());
        }
    }

    private record PendingFacing(Direction facing, long nanos) { }

    private final Map<PosKey, PendingFacing> pendingFacing = new ConcurrentHashMap<>();

    private int controllerId;
    private Property<String> mountProperty;
    public int animChunkRadius = TrackedPlayers.DEFAULT_ANIM_CHUNK_RADIUS;
    public int particleInterval = 20;
    public int particleCount = 3;


    private TeapotBehavior(BlockDefinition blockDefinition) {
        super(blockDefinition);
    }

    // 满液体桶加液体 空桶取液体(无食材) 原料放料 潜行空手取料/释放液体 空手取成品 只认主手
    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null || context.getHand() == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS;
        }
        World world = context.getLevel();
        if (!InteractGuard.canInteract(player, world, context.getClickedPos())) {
            return InteractionResult.PASS;
        }
        BlockEntity blockEntity = world.storageWorld().getBlockEntityAtIfLoaded(context.getClickedPos());
        if (blockEntity == null) {
            return InteractionResult.PASS;
        }
        TeapotController controller = blockEntity.controller.get(TeapotController.class, this.controllerId);
        if (controller == null) {
            return InteractionResult.PASS;
        }

        InteractionHand hand = InteractionHand.MAIN_HAND;
        Item held = player.getItemInHand(hand);
        boolean done;
        if (ItemMatch.is(held, ItemKeys.WATER_BUCKET)) {
            done = controller.addFluidBucket(player, hand, held, ItemKeys.WATER);
        } else if (ItemMatch.is(held, ItemKeys.LAVA_BUCKET)) {
            done = controller.addFluidBucket(player, hand, held, ItemKeys.LAVA);
        } else if (ItemMatch.is(held, ItemKeys.MILK_BUCKET)) {
            done = controller.addFluidBucket(player, hand, held, ItemKeys.MILK);
        } else if (ItemMatch.is(held, ItemKeys.BUCKET)) {
            done = controller.drainToBucket(player, hand, held);
        } else if (held.isEmpty()) {
            if (player.isSecondaryUseActive()) {
                done = controller.removeIngredient(player, hand);
            } else {
                done = controller.takeTeapot(player, hand);
            }
        } else {
            done = controller.addIngredient(player, held);
        }

        if (done) {
            player.swingHand(hand);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    public Direction consumePendingFacing(UUID worldId, BlockPos pos) {
        PendingFacing entry = this.pendingFacing.remove(PosKey.of(worldId, pos));
        if (entry != null && (System.nanoTime() - entry.nanos()) <= PENDING_TTL_NANOS) {
            return entry.facing();
        }
        return null;
    }

    private void recordPendingFacing(UUID worldId, BlockPos pos, Direction facing) {
        long now = System.nanoTime();
        if (this.pendingFacing.size() >= PENDING_PRUNE_THRESHOLD) {
            this.pendingFacing.entrySet().removeIf(e -> (now - e.getValue().nanos()) > PENDING_TTL_NANOS);
        }
        this.pendingFacing.put(PosKey.of(worldId, pos), new PendingFacing(facing, now));
    }

    private Direction resolveFacing(Object level, Object blockPos) {
        org.bukkit.World bukkitWorld = LevelProxy.INSTANCE.getWorld(level);
        if (bukkitWorld == null) {
            return Direction.NORTH;
        }
        BlockPos pos = LocationUtils.fromBlockPos(blockPos);
        if (Bukkit.isOwnedByCurrentRegion(bukkitWorld, pos.x() >> 4, pos.z() >> 4)) {
            var ceWorldWrapper = BukkitWorldManager.instance().getWorld(bukkitWorld.getUID());
            if (ceWorldWrapper != null) {
                BlockEntity be = ceWorldWrapper.storageWorld().getBlockEntityAtIfLoaded(pos);
                if (be != null) {
                    TeapotController controller = be.controller.get(TeapotController.class, this.controllerId);
                    if (controller != null) {
                        return controller.facing();
                    }
                }
            }
        }
        PendingFacing pending = this.pendingFacing.get(PosKey.of(bukkitWorld.getUID(), pos));
        if (pending != null && (System.nanoTime() - pending.nanos()) <= PENDING_TTL_NANOS) {
            return pending.facing();
        }
        return Direction.NORTH;
    }

    private static String baseMount(Direction facing) {
        return switch (facing) {
            case SOUTH -> "south_base";
            case EAST -> "east_base";
            case WEST -> "west_base";
            default -> "north_base";
        };
    }

    // 上方有铁链显示链子 否则脚下无支撑显示底座 链子优先 与汤锅一致
    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        Direction facing = context.getHorizontalDirection().opposite();
        org.bukkit.World bukkitWorld = (org.bukkit.World) context.getLevel().platformWorld();
        recordPendingFacing(bukkitWorld.getUID(), context.getClickedPos(), facing);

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
            targetMount = !SupportStateUtils.isSturdyUp(level, belowPos, belowState) ? baseMount(facing) : MOUNT_NONE;
        }
        return state.with(this.mountProperty, targetMount);
    }

    @Override
    public Object updateShape(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        Object level = args[updateShape$level];
        Object blockPos = args[updateShape$blockPos];
        Object direction = args[updateShape$direction];

        ImmutableBlockState customState = BlockStateUtils.getOptionalCustomBlockState(blockState).orElse(null);
        if (customState == null || customState.isEmpty()) {
            return blockState;
        }

        Direction nmsDirection = DirectionUtils.fromNMSDirection(direction);
        String currentMount = customState.get(this.mountProperty);

        if (nmsDirection == Direction.DOWN) {
            if (!MOUNT_CHAINS.equals(currentMount)) {
                Object belowPos = LocationUtils.below(blockPos);
                Object belowState = BlockGetterProxy.INSTANCE.getBlockState(level, belowPos);
                String targetMount = !SupportStateUtils.isSturdyUp(level, belowPos, belowState)
                        ? baseMount(resolveFacing(level, blockPos))
                        : MOUNT_NONE;
                if (!targetMount.equals(currentMount)) {
                    return customState.with(this.mountProperty, targetMount).customBlockState().minecraftState();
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
                targetMount = !SupportStateUtils.isSturdyUp(level, belowPos, belowState)
                        ? baseMount(resolveFacing(level, blockPos))
                        : MOUNT_NONE;
            }
            if (!targetMount.equals(currentMount)) {
                return customState
                        .with(this.mountProperty, targetMount)
                        .customBlockState().minecraftState();
            }
        }
        return blockState;
    }

    // 创造破坏时标记 让 onRemove 不掉方块本体
    @Override
    public Object playerWillDestroy(Object thisBlock, Object[] args) {
        Object nmsPlayer = args.length > 3 ? args[3] : null;
        if (isCreativePlayer(nmsPlayer)) {
            CEWorld ceWorld = BukkitWorldManager.instance().getWorld(
                    LevelProxy.INSTANCE.getWorld(args[0]).getUID()).storageWorld();
            BlockEntity be = ceWorld.getBlockEntityAtIfLoaded(LocationUtils.fromBlockPos(args[1]));
            if (be != null) {
                be.controller.let(TeapotController.class, this.controllerId, TeapotController::markCreativeBreak);
            }
        }
        return args[2];
    }

    private static boolean isCreativePlayer(Object nmsPlayer) {
        if (nmsPlayer == null) {
            return false;
        }
        org.bukkit.entity.Player player = NmsCompat.bukkitPlayer(nmsPlayer);
        return player != null && player.getGameMode() == GameMode.CREATIVE;
    }

    private static volatile boolean warnedHangChains;

    private boolean canHangChains(Object level, Object abovePos, Object aboveState) {
        try {
            return BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(
                    aboveState, level, abovePos, DirectionProxy.DOWN, SupportTypeProxy.CENTER);
        } catch (RuntimeException e) {
            if (!warnedHangChains) {
                warnedHangChains = true;
                System.getLogger(TeapotBehavior.class.getName()).log(
                        System.Logger.Level.WARNING, "Failed to evaluate TeapotBehavior.canHangChains", e);
            }
            return false;
        }
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity blockEntity) {
        return new TeapotController(blockEntity, this);
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    public Property<String> getMountProperty() {
        return mountProperty;
    }

    private static class Factory implements BlockBehaviorFactory<TeapotBehavior> {
        @Override
        public TeapotBehavior create(BlockDefinition block, ConfigSection section) {
            for (ImmutableBlockState state : block.variantProvider().states()) {
                if (state.settings() != null) {
                    state.settings().pushReaction(PushReaction.IMMOVEABLE);
                }
            }
            TeapotBehavior b = new TeapotBehavior(block);
            b.mountProperty = BlockBehaviorFactory.getProperty(section.path(), block, "mount", String.class);
            b.animChunkRadius = BehaviorConfig.getInt(section, b.animChunkRadius, "animation_view_distance", "animation-view-distance");
            b.particleInterval = BehaviorConfig.getInt(section, b.particleInterval, "particle_interval", "particle-interval");
            b.particleCount = BehaviorConfig.getInt(section, b.particleCount, "particle_count", "particle-count");
            return b;
        }
    }
}
