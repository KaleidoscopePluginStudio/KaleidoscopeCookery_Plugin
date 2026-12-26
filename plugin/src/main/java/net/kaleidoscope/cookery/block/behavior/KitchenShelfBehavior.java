package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.cookery.item.RecipeBinder;
import net.kaleidoscope.cookery.block.entity.KitchenShelfController;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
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
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kitchen shelf block behavior:
 * - Horizontal auto-connection for same-facing non-sneak-placed shelves (single/left/middle/right).
 * - Sneak-placed shelves stay single and do not connect to adjacent shelves.
 * - Normal right-click stores/takes 1 item; sneak right-click stores/takes a full batch.
 * - Right-clicking with a recorded recipe dispenses the required quantity of each needed ingredient across connected shelves.
 * - Redstone rising edge schedules a 4-tick synchronized dispense across connected shelves.
 */
public final class KitchenShelfBehavior extends BukkitBlockBehavior implements EntityBlock {
    public static final Key TYPE = Key.of("kaleidoscopecookery:kitchen_shelf");
    public static final BlockBehaviorFactory<KitchenShelfBehavior> FACTORY = new Factory();
    private static final int DISPENSE_DELAY_TICKS = 4;
    private static final int MAX_CONNECTED_SHELVES = 64;

    private static final long PENDING_TTL_NANOS = 5_000_000_000L;
    private static final int PENDING_PRUNE_THRESHOLD = 64;

    private record PosKey(UUID worldId, int x, int y, int z) {
        static PosKey of(UUID worldId, BlockPos pos) {
            return new PosKey(worldId, pos.x(), pos.y(), pos.z());
        }
    }

    private final Map<PosKey, Long> pendingSneakPlaced = new ConcurrentHashMap<>();

    private int controllerId;
    private Property<Direction> facingProperty;
    private Property<String> partProperty;

    private KitchenShelfBehavior(BlockDefinition blockDefinition) {
        super(blockDefinition);
    }

    public Property<Direction> facingProperty() {
        return this.facingProperty;
    }

    public Property<String> partProperty() {
        return this.partProperty;
    }

    public boolean consumePendingSneakPlaced(UUID worldId, BlockPos pos) {
        Long ts = this.pendingSneakPlaced.remove(PosKey.of(worldId, pos));
        return ts != null && (System.nanoTime() - ts) <= PENDING_TTL_NANOS;
    }

    private void recordPendingSneakPlaced(UUID worldId, BlockPos pos, boolean sneakPlaced) {
        PosKey key = PosKey.of(worldId, pos);
        if (!sneakPlaced) {
            this.pendingSneakPlaced.remove(key);
            return;
        }
        long now = System.nanoTime();
        if (this.pendingSneakPlaced.size() >= PENDING_PRUNE_THRESHOLD) {
            this.pendingSneakPlaced.entrySet().removeIf(e -> (now - e.getValue()) > PENDING_TTL_NANOS);
        }
        this.pendingSneakPlaced.put(key, now);
    }

    private boolean isSneakPlaced(World world, BlockPos pos) {
        Long pending = this.pendingSneakPlaced.get(PosKey.of(world.getUID(), pos));
        if (pending != null && (System.nanoTime() - pending) <= PENDING_TTL_NANOS) {
            return true;
        }
        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return false;
        }
        CEWorld ceWorld = BukkitAdaptor.adapt(world).storageWorld();
        BlockEntity be = ceWorld.getBlockEntityAtIfLoaded(pos);
        if (be == null) {
            return false;
        }
        KitchenShelfController controller = be.controller.get(KitchenShelfController.class, this.controllerId);
        return controller != null && controller.isSneakPlaced();
    }

    public int controllerId() {
        return this.controllerId;
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity blockEntity) {
        return new KitchenShelfController(blockEntity, this);
    }

    public static Direction clockwise(Direction facing) {
        return switch (facing) {
            case NORTH -> Direction.EAST;
            case EAST -> Direction.SOUTH;
            case SOUTH -> Direction.WEST;
            case WEST -> Direction.NORTH;
            default -> Direction.EAST;
        };
    }

    public static Direction counterClockwise(Direction facing) {
        return switch (facing) {
            case NORTH -> Direction.WEST;
            case EAST -> Direction.NORTH;
            case SOUTH -> Direction.EAST;
            case WEST -> Direction.SOUTH;
            default -> Direction.WEST;
        };
    }

    public static boolean isPowered(World world, BlockPos pos) {
        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return false;
        }
        Block block = world.getBlockAt(pos.x(), pos.y(), pos.z());
        return block.isBlockIndirectlyPowered() || block.isBlockPowered();
    }

    private boolean isConnectable(World world, BlockPos pos, Direction facing) {
        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return false;
        }
        ImmutableBlockState neighbor = CraftEngineBlocks.getCustomBlockState(world.getBlockAt(pos.x(), pos.y(), pos.z()));
        if (neighbor == null || neighbor.isEmpty() || neighbor.owner().value() != this.blockDefinition) {
            return false;
        }
        if (isSneakPlaced(world, pos)) {
            return false;
        }
        return facing == neighbor.get(this.facingProperty);
    }

    private ImmutableBlockState updatePart(World world, BlockPos pos, ImmutableBlockState state) {
        if (isSneakPlaced(world, pos)) {
            return state.with(this.partProperty, "single");
        }
        Direction facing = state.get(this.facingProperty);
        if (facing == null || !facing.axis().isHorizontal()) {
            return state.with(this.partProperty, "single");
        }
        BlockPos leftPos = pos.relative(counterClockwise(facing));
        BlockPos rightPos = pos.relative(clockwise(facing));
        boolean left = isConnectable(world, leftPos, facing);
        boolean right = isConnectable(world, rightPos, facing);
        String part;
        if (left && right) {
            part = "middle";
        } else if (left) {
            part = "right";
        } else if (right) {
            part = "left";
        } else {
            part = "single";
        }
        return state.with(this.partProperty, part);
    }

    public List<BlockPos> getConnectedShelves(World world, BlockPos origin) {
        if (!world.isChunkLoaded(origin.x() >> 4, origin.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(world, origin.x() >> 4, origin.z() >> 4)) {
            return List.of(origin);
        }
        ImmutableBlockState originState = CraftEngineBlocks.getCustomBlockState(
                world.getBlockAt(origin.x(), origin.y(), origin.z()));
        if (originState == null || originState.isEmpty()
                || originState.owner().value() != this.blockDefinition
                || isSneakPlaced(world, origin)) {
            return List.of(origin);
        }
        Direction facing = originState.get(this.facingProperty);
        if (facing == null || !facing.axis().isHorizontal()) {
            return List.of(origin);
        }
        Direction rightDir = clockwise(facing);
        Direction leftDir = counterClockwise(facing);
        BlockPos start = origin;
        int steps = 0;
        while (steps < MAX_CONNECTED_SHELVES && isConnectable(world, start.relative(leftDir), facing)) {
            start = start.relative(leftDir);
            steps++;
        }
        List<BlockPos> shelves = new ArrayList<>();
        BlockPos current = start;
        while (shelves.size() < MAX_CONNECTED_SHELVES && isConnectable(world, current, facing)) {
            shelves.add(current);
            current = current.relative(rightDir);
        }
        return shelves.isEmpty() ? List.of(origin) : shelves;
    }

    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        Direction facing = context.getHorizontalDirection().opposite();
        boolean sneakPlaced = context.getPlayer() != null && context.getPlayer().isSecondaryUseActive();
        World world = (World) context.getLevel().platformWorld();
        BlockPos pos = context.getClickedPos();
        recordPendingSneakPlaced(world.getUID(), pos, sneakPlaced);
        ImmutableBlockState placed = state
                .with(this.facingProperty, facing)
                .with(this.partProperty, "single");
        if (sneakPlaced) {
            return placed;
        }
        return updatePart(world, pos, placed);
    }

    @Override
    public Object updateShape(Object thisBlock, Object[] args) {
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null || state.isEmpty() || state.owner().value() != this.blockDefinition) {
            return args[0];
        }
        World world = LevelProxy.INSTANCE.getWorld(args[updateShape$level]);
        if (world == null) {
            return args[0];
        }
        BlockPos pos = LocationUtils.fromBlockPos(args[updateShape$blockPos]);
        if (!Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return args[0];
        }
        ImmutableBlockState next = updatePart(world, pos, state);
        return next.customBlockState().minecraftState();
    }

    @Override
    public void onPlace(Object thisBlock, Object[] args) {
        ImmutableBlockState oldState = BlockStateUtils.getOptionalCustomBlockState(args[3]).orElse(null);
        if (oldState != null && !oldState.isEmpty() && oldState.owner().value() == this.blockDefinition) {
            return;
        }
        handleRedstone(args[1], args[2]);
    }

    @Override
    public void neighborChanged(Object thisBlock, Object[] args) {
        handleRedstone(args[1], args[2]);
    }

    private void handleRedstone(Object levelObj, Object blockPosObj) {
        World world = LevelProxy.INSTANCE.getWorld(levelObj);
        if (world == null) {
            return;
        }
        BlockPos pos = LocationUtils.fromBlockPos(blockPosObj);
        if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return;
        }
        CEWorld ceWorld = BukkitAdaptor.adapt(world).storageWorld();
        BlockEntity be = ceWorld.getBlockEntityAtIfLoaded(pos);
        if (be == null) {
            return;
        }
        KitchenShelfController controller = be.controller.get(KitchenShelfController.class, this.controllerId);
        if (controller == null) {
            return;
        }
        controller.onNeighborChanged();
        if (controller.updatePower(isPowered(world, pos))) {
            controller.scheduleDispense(DISPENSE_DELAY_TICKS);
        }
    }

    @Override
    public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) {
        if (context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return false;
        }
        Item held = context.getPlayer().getItemInHand(InteractionHand.MAIN_HAND);
        return !held.id().equals(TYPE);
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        return handleInteract(context, state);
    }

    @Override
    public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        return handleInteract(context, state);
    }

    private InteractionResult handleInteract(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        org.bukkit.entity.Player actor = (org.bukkit.entity.Player) player.platformPlayer();
        World world = (World) context.getLevel().platformWorld();
        BlockPos pos = context.getClickedPos();
        Location at = new Location(world, pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(at)
                || !actor.isValid() || actor.isDead() || actor.getGameMode() == GameMode.SPECTATOR) {
            return InteractionResult.FAIL;
        }
        if (!InteractGuard.canInteract(player, context.getLevel(), pos)) {
            return InteractionResult.FAIL;
        }

        Item held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.id().equals(TYPE)) {
            return InteractionResult.PASS;
        }

        CEWorld ceWorld = context.getLevel().storageWorld();
        BlockEntity be = ceWorld.getBlockEntityAtIfLoaded(pos);
        if (be == null) {
            return InteractionResult.PASS;
        }
        KitchenShelfController controller = be.controller.get(KitchenShelfController.class, this.controllerId);
        if (controller == null) {
            return InteractionResult.PASS;
        }

        if (!held.isEmpty()) {
            ItemStack bukkitHeld = RecipeBinder.resolve(held);
            if (bukkitHeld == null) return InteractionResult.SUCCESS_AND_CANCEL;
            if (RecipeUtils.hasRecipe(bukkitHeld)) {
                List<Key> ingredients = RecipeUtils.readIngredients(bukkitHeld);
                if (!ingredients.isEmpty() && controller.dispenseMatching(ingredients)) {
                    player.swingHand(InteractionHand.MAIN_HAND);
                }
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
        }

        if (controller.interact(player, player.isSecondaryUseActive())) {
            world.playSound(at.clone().add(0.5, 0.5, 0.5), Sound.BLOCK_WOOD_HIT, SoundCategory.BLOCKS, 1.0f, 1.0f);
            player.swingHand(InteractionHand.MAIN_HAND);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    private static final class Factory implements BlockBehaviorFactory<KitchenShelfBehavior> {
        @Override
        public KitchenShelfBehavior create(BlockDefinition block, ConfigSection section) {
            KitchenShelfBehavior behavior = new KitchenShelfBehavior(block);
            behavior.facingProperty = BlockBehaviorFactory.getProperty(section.path(), block, "facing", Direction.class);
            behavior.partProperty = BlockBehaviorFactory.getProperty(section.path(), block, "part", String.class);
            return behavior;
        }
    }
}
