package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.block.ClientShapes;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.BlockShape;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BlocksProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.SupportTypeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.inventory.EquipmentSlot;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stateful original Tea Banner; only the outline is solid to ray tests. */
public final class TeaBannerBehavior extends BukkitBlockBehavior implements EntityBlock, BlockShape, ClientShapes.Variants {
    public static final Key TYPE = Key.of("kaleidoscopecookery:tea_banner");
    private static final Key LOOT = Key.of("kaleidoscopecookery:tea_banner_state");
    private static final long PENDING_TTL_NANOS = 5_000_000_000L;
    private static final int PENDING_PRUNE_THRESHOLD = 64;

    private record PosKey(UUID worldId, int x, int y, int z) {
        static PosKey of(UUID worldId, BlockPos pos) { return new PosKey(worldId, pos.x(), pos.y(), pos.z()); }
    }
    private record PendingFacing(Direction facing, long nanos) { }

    private final Map<PosKey, PendingFacing> pendingFacing = new ConcurrentHashMap<>();
    private final Object floor = box(4,0,4,12,16,12), longX = box(0,7,4,16,15,12), longZ = box(4,7,0,12,15,16);
    private final Object empty = box(0,0,0,0,0,0);
    private int controllerId;

    public TeaBannerBehavior(BlockDefinition block) { super(block); }
    private static Object box(int x,int y,int z,int a,int b,int c) {
        return ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(x/16d,y/16d,z/16d,a/16d,b/16d,c/16d));
    }
    static boolean wall(ImmutableBlockState state) { return state.get(state.<Boolean>getProperty("wall")); }
    private static Direction support(boolean wall, Direction facing) { return wall ? facing.opposite() : Direction.DOWN; }

    Direction consumePendingFacing(UUID worldId, BlockPos pos) {
        var entry = pendingFacing.remove(PosKey.of(worldId, pos));
        return entry != null && (System.nanoTime() - entry.nanos()) <= PENDING_TTL_NANOS ? entry.facing() : null;
    }

    private void recordPendingFacing(UUID worldId, BlockPos pos, Direction facing) {
        long now = System.nanoTime();
        if (pendingFacing.size() >= PENDING_PRUNE_THRESHOLD) {
            pendingFacing.entrySet().removeIf(e -> (now - e.getValue().nanos()) > PENDING_TTL_NANOS);
        }
        pendingFacing.put(PosKey.of(worldId, pos), new PendingFacing(facing, now));
    }

    private Direction facingAt(Object level, BlockPos pos) {
        if (level != null && LevelProxy.CLASS.isInstance(level)) {
            org.bukkit.World bukkitWorld = LevelProxy.INSTANCE.getWorld(level);
            if (bukkitWorld != null) {
                if (Bukkit.isOwnedByCurrentRegion(bukkitWorld, pos.x() >> 4, pos.z() >> 4)) {
                    var ceWorld = BukkitAdaptor.adapt(bukkitWorld);
                    if (ceWorld != null) {
                        var entity = ceWorld.storageWorld().getBlockEntityAtIfLoaded(pos);
                        if (entity != null) {
                            var ctrl = entity.controller.get(TeaBannerController.class, controllerId);
                            if (ctrl != null) return ctrl.facing();
                        }
                    }
                }
                var pending = pendingFacing.get(PosKey.of(bukkitWorld.getUID(), pos));
                if (pending != null && (System.nanoTime() - pending.nanos()) <= PENDING_TTL_NANOS) {
                    return pending.facing();
                }
            }
        }
        return Direction.NORTH;
    }

    @Override public List<Object> shapes(ImmutableBlockState state) {
        return wall(state) ? List.of(longX, longZ) : List.of();
    }
    @Override public Object current(BlockEntity entity) {
        var controller = entity.controller.get(TeaBannerController.class, controllerId);
        return controller == null ? null : wallOutline(controller.facing());
    }
    @Override public Object collision(Object outline) { return empty; }
    private Object wallOutline(Direction facing) { return facing.axis() == Direction.Axis.X ? longX : longZ; }

    private Object outline(Object raw, Object world, Object pos) {
        var state = BlockStateUtils.getOptionalCustomBlockState(raw).orElse(null);
        if (state == null || !wall(state)) return floor;
        Direction facing = pos == null ? Direction.NORTH : facingAt(world, LocationUtils.fromBlockPos(pos));
        return wallOutline(facing);
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object ctx) { return outline(state, world, pos); }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object ctx) { return empty; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return empty; }

    private static boolean supported(boolean wall, Direction facing, Object level, BlockPos p) {
        Direction towardSupport = support(wall, facing);
        Object pos = LocationUtils.toBlockPos(p.relative(towardSupport));
        Object below = BlockGetterProxy.INSTANCE.getBlockState(level, pos);
        return BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(below,level,pos,DirectionUtils.toNMSDirection(towardSupport.opposite()),SupportTypeProxy.FULL);
    }
    @Override public boolean canSurvive(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null) return false;
        BlockPos pos = LocationUtils.fromBlockPos(args[2]);
        boolean isWall = wall(state);
        Direction facing = isWall ? facingAt(args[1], pos) : Direction.NORTH;
        return supported(isWall, facing, args[1], pos);
    }
    @Override public Object updateShape(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null) return args[0];
        BlockPos pos = LocationUtils.fromBlockPos(args[updateShape$blockPos]);
        boolean isWall = wall(state);
        Direction facing = isWall ? facingAt(args[updateShape$level], pos) : Direction.NORTH;
        if (support(isWall, facing) != DirectionUtils.fromNMSDirection(args[updateShape$direction])) return args[0];
        return supported(isWall, facing, args[updateShape$level], pos) ? args[0] : BlocksProxy.AIR$defaultState;
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        // FaceAttachedHorizontalDirectionalBlock first tests support in nearest-look order. Reject a winning ceiling.
        Object level = context.getLevel().minecraftWorld();
        BlockPos pos = context.getClickedPos();
        for (var looking : context.getNearestLookingDirections()) {
            if (looking == Direction.UP) {
                var above = LocationUtils.toBlockPos(pos.relative(Direction.UP));
                if (BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(BlockGetterProxy.INSTANCE.getBlockState(level,above),level,above,DirectionUtils.toNMSDirection(Direction.DOWN),SupportTypeProxy.FULL))
                    return null;
                continue;
            }
            boolean vertical = looking==Direction.DOWN;
            boolean isWall = !vertical;
            Direction facing = vertical ? context.getHorizontalDirection() : looking.opposite();
            if (supported(isWall, facing, level, pos)) {
                org.bukkit.World bukkitWorld = (org.bukkit.World) context.getLevel().platformWorld();
                recordPendingFacing(bukkitWorld.getUID(), pos, facing);
                return state.with(state.<Boolean>getProperty("wall"), isWall);
            }
        }
        return null;
    }
    @Override public void initControllerId(int id) { this.controllerId = id; }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new TeaBannerController(entity, this); }
    private TeaBannerController controller(World world, BlockPos pos) {
        var location = new Location((org.bukkit.World)world.platformWorld(),pos.x(),pos.y(),pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(location)) return null;
        var entity = world.storageWorld().getBlockEntityAtIfLoaded(pos);
        return entity == null ? null : entity.controller.get(TeaBannerController.class, this.controllerId);
    }
    @Override public Item itemToPickup(World world, BlockPos p, ImmutableBlockState state, Player player) {
        var controller = controller(world,p);
        var item = InventoryUtils.createOrEmpty(TYPE);
        return item.isEmpty() || controller==null ? item : controller.content().intoItem(item);
    }
    public static void registerLoot() {
        if (BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(LOOT) != null) return;
        LootFunctions.register(LOOT, section -> (item, context) -> {
            var position = context.getParameterOrThrow(DirectContextParameters.POSITION);
            var at = position.getBlock();
            var world = (org.bukkit.World) at.world().platformWorld();
            var blockPos = new BlockPos(at.x(), at.y(), at.z());
            var state = context.getOptionalParameter(DirectContextParameters.CUSTOM_BLOCK_STATE).orElse(null);
            var behavior = state != null ? state.behavior().getFirst(TeaBannerBehavior.class) : null;
            if (behavior == null) {
                var def = CraftEngineBlocks.byId(TYPE);
                if (def != null) {
                    behavior = def.defaultState().behavior().getFirst(TeaBannerBehavior.class);
                }
            }
            var controller = behavior == null ? null : behavior.controller(at.world(), blockPos);
            if (controller != null) {
                return controller.content().intoItem(item);
            }
            var removed = TeaBannerController.claimRemoved(world, at.x(), at.y(), at.z());
            return removed == null ? item : removed.intoItem(item);
        });
    }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        var player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        var actor=(org.bukkit.entity.Player)player.platformPlayer();
        var p=context.getClickedPos(); var world=context.getLevel();
        var here=new Location((org.bukkit.World)world.platformWorld(),p.x(),p.y(),p.z());
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(here) || actor.getGameMode()==GameMode.SPECTATOR) return InteractionResult.FAIL;
        var held=player.getItemInHand(context.getHand()); var before=ItemStackUtils.getBukkitStack(held).clone();
        var c=controller(world,p);
        if (c==null || held.isEmpty()) return InteractionResult.PASS;
        var current=c.content();
        TeaBannerState next; Sound sound; Item returned = Item.empty(); boolean shears=false;
        var dye=dye(held.id());
        if (dye!=null && dye!=current.color()) {
            next=new TeaBannerState(dye,current.pattern());sound=Sound.ITEM_DYE_USE;
        } else if (TeaBannerState.art(held)!=null && (current.pattern().isEmpty()
                || !before.isSimilar(ItemStackUtils.getBukkitStack(current.pattern())))) {
            next=new TeaBannerState(current.color(),held.copyWithCount(1));returned=current.pattern();sound=Sound.BLOCK_WOOL_PLACE;
        } else if (held.id().asString().equals("minecraft:shears") && !current.pattern().isEmpty()) {
            next=new TeaBannerState(current.color(),Item.empty());returned=current.pattern();sound=Sound.ENTITY_SHEEP_SHEAR;shears=true;
        } else return InteractionResult.PASS;
        var oldPosition=actor.getLocation();
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT,here) || !Bukkit.isOwnedByCurrentRegion(actor)
                || !Bukkit.isOwnedByCurrentRegion(here) || !oldPosition.equals(actor.getLocation()) || CraftEngineBlocks.getCustomBlockState(here.getBlock())!=state
                || controller(world,p)!=c || c.content()!=current || !before.equals(ItemStackUtils.getBukkitStack(player.getItemInHand(context.getHand())))) return InteractionResult.FAIL;
        c.replace(next);
        if (!player.isCreativeMode()) {
            if (shears) {
                var slot=context.getHand()==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
                // Damage the live equipment slot; Paper mutates a CraftItemStack argument in place.
                actor.damageItemStack(slot,1);
            } else {
                held.shrink(1);player.setItemInHand(context.getHand(),held);
            }
        }
        if (!returned.isEmpty()) here.getWorld().dropItemNaturally(here.clone().add(.5,.5,.5),ItemStackUtils.getBukkitStack(returned));
        here.getWorld().playSound(here,sound,SoundCategory.BLOCKS,1,1);
        player.swingHand(context.getHand());return InteractionResult.SUCCESS_AND_CANCEL;
    }
    private static DyeColor dye(Key id) {
        String key=id.asString();
        if (!key.startsWith("minecraft:") || !key.endsWith("_dye")) return null;
        try { return DyeColor.valueOf(key.substring(10,key.length()-4).toUpperCase(Locale.ROOT)); }
        catch(IllegalArgumentException ignored) { return null; }
    }
    public static final class PlaceItem extends BlockItemBehavior {
        public PlaceItem() { super(TYPE); }
        @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) { return state; }
    }
}
