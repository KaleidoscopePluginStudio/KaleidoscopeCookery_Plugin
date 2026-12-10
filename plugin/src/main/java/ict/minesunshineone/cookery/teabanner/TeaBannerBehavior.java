package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.util.InventoryUtils;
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

import java.util.Locale;

/** Stateful original Tea Banner; only the outline is solid to ray tests. */
public final class TeaBannerBehavior extends BukkitBlockBehavior implements EntityBlock, BlockShape {
    public static final Key TYPE = Key.of("kaleidoscopecookery:tea_banner");
    private static final Key LOOT = Key.of("kaleidoscopecookery:tea_banner_state");
    private final Object floor = box(4,0,4,12,16,12), longX = box(0,7,4,16,15,12), longZ = box(4,7,0,12,15,16);
    private final Object empty = box(0,0,0,0,0,0);

    public TeaBannerBehavior(BlockDefinition block) { super(block); }
    private static Object box(int x,int y,int z,int a,int b,int c) {
        return ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(x/16d,y/16d,z/16d,a/16d,b/16d,c/16d));
    }
    static boolean wall(ImmutableBlockState state) { return state.get(state.<Boolean>getProperty("wall")); }
    static Direction facing(ImmutableBlockState state) { return state.get(state.<Direction>getProperty("facing")); }
    private static Direction support(ImmutableBlockState state) { return wall(state) ? facing(state).opposite() : Direction.DOWN; }
    private Object outline(Object raw) {
        var state = BlockStateUtils.getOptionalCustomBlockState(raw).orElse(null);
        return state == null || !wall(state) ? floor : facing(state).axis()==Direction.Axis.X ? longX : longZ;
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object ctx) { return outline(state); }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object ctx) { return empty; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return empty; }

    private static boolean supported(ImmutableBlockState state, Object level, BlockPos p) {
        Direction towardSupport = support(state);
        Object pos = LocationUtils.toBlockPos(p.relative(towardSupport));
        Object below = BlockGetterProxy.INSTANCE.getBlockState(level, pos);
        return BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(below,level,pos,DirectionUtils.toNMSDirection(towardSupport.opposite()),SupportTypeProxy.FULL);
    }
    @Override public boolean canSurvive(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        return state != null && supported(state,args[1],LocationUtils.fromBlockPos(args[2]));
    }
    @Override public Object updateShape(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null || support(state) != DirectionUtils.fromNMSDirection(args[updateShape$direction])) return args[0];
        return supported(state,args[updateShape$level],LocationUtils.fromBlockPos(args[updateShape$blockPos])) ? args[0] : BlocksProxy.AIR$defaultState;
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        // FaceAttachedHorizontalDirectionalBlock first tests support in nearest-look order. Reject a winning ceiling.
        for (var looking : context.getNearestLookingDirections()) {
            if (looking == Direction.UP) {
                var above = LocationUtils.toBlockPos(context.getClickedPos().relative(Direction.UP));
                Object level = context.getLevel().minecraftWorld();
                if (BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(BlockGetterProxy.INSTANCE.getBlockState(level,above),level,above,DirectionUtils.toNMSDirection(Direction.DOWN),SupportTypeProxy.FULL))
                    return null;
                continue;
            }
            boolean vertical = looking==Direction.DOWN;
            var next=state.with(state.<Boolean>getProperty("wall"),!vertical)
                    .with(state.<Direction>getProperty("facing"),vertical ? context.getHorizontalDirection() : looking.opposite());
            if (supported(next,context.getLevel().minecraftWorld(),context.getClickedPos())) return next;
        }
        return null;
    }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new TeaBannerController(entity); }
    private static TeaBannerController controller(World world, BlockPos pos) {
        var location = new Location((org.bukkit.World)world.platformWorld(),pos.x(),pos.y(),pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(location)) return null;
        var entity = world.storageWorld().getBlockEntityAtIfLoaded(pos);
        return entity == null ? null : entity.controller.get(TeaBannerController.class,0);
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
            var controller = controller(at.world(),new BlockPos(at.x(),at.y(),at.z()));
            return controller == null ? item : controller.content().intoItem(item);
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
