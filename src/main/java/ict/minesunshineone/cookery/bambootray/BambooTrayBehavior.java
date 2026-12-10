package ict.minesunshineone.cookery.bambootray;

import net.kaleidoscope.cookery.util.InventoryUtils;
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
import net.momirealms.craftengine.core.block.behavior.WorldlyContainerHolder;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;

public final class BambooTrayBehavior extends BukkitBlockBehavior implements EntityBlock, WorldlyContainerHolder, BlockShape {
    public static final Key TYPE=Key.of("kaleidoscopecookery:bamboo_tray");
    private static final Key CONTENT_LOOT=Key.of("kaleidoscopecookery:bamboo_tray_content");
    private final Object shape=ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0,0,0,1,.125,1));

    public BambooTrayBehavior(BlockDefinition block){super(block);BambooTrayRecipes.verify();}
    @Override public void initControllerId(int id){}
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity){return new BambooTrayController(entity);}
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object ctx) { return shape; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object ctx) { return shape; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return shape; }
    private static boolean tray(ImmutableBlockState state){return state!=null&&state.owner().value().id().equals(TYPE);}
    private static Location location(Object level,BlockPos p){return new Location(LevelProxy.INSTANCE.getWorld(level),p.x(),p.y(),p.z());}
    static BambooTrayController controller(Location at){
        if(!Bukkit.isOwnedByCurrentRegion(at)||!at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4))return null;
        var p=new BlockPos(at.getBlockX(),at.getBlockY(),at.getBlockZ());
        var entity=BukkitAdaptor.adapt(at.getWorld()).storageWorld().getBlockEntityAtIfLoaded(p);
        return entity==null?null:entity.controller.get(BambooTrayController.class,0);
    }
    @Override public Object getContainer(Object block,Object[] args){
        var c=controller(location(args[1],LocationUtils.fromBlockPos(args[2])));return c==null?null:c.container();
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext ctx,ImmutableBlockState state){
        var p=ctx.getClickedPos();return state.with(state.<Boolean>getProperty("stand"),ctx.getLevel().getBlock(p.relative(Direction.DOWN)).id().equals(TYPE));
    }
    @Override public Object updateShape(Object block,Object[] args){
        if(DirectionUtils.fromNMSDirection(args[updateShape$direction])!=Direction.DOWN)return args[0];
        var raw=BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if(!tray(raw))return args[0];
        var neighbor=BlockStateUtils.getOptionalCustomBlockState(args[updateShape$neighborState]).orElse(null);
        return raw.with(raw.<Boolean>getProperty("stand"),tray(neighbor)).customBlockState().minecraftState();
    }
    @Override public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext ctx,ImmutableBlockState state){
        return ctx.getClickedFace()==Direction.UP&&ctx.getHand()==InteractionHand.MAIN_HAND&&ctx.getItem().isEmpty();
    }
    @Override public InteractionResult useOnBlock(UseOnContext ctx,ImmutableBlockState state){return interact(ctx,state);}
    @Override public InteractionResult useWithoutItem(UseOnContext ctx,ImmutableBlockState state){return interact(ctx,state);}
    private InteractionResult interact(UseOnContext ctx,ImmutableBlockState state){
        var player=ctx.getPlayer();if(player==null||ctx.getHand()!=InteractionHand.MAIN_HAND||ctx.getClickedFace()!=Direction.UP)return InteractionResult.PASS;
        var actor=(org.bukkit.entity.Player)player.platformPlayer();var p=ctx.getClickedPos();
        var at=new Location((World)ctx.getLevel().platformWorld(),p.x(),p.y(),p.z());
        if(!Bukkit.isOwnedByCurrentRegion(actor)||!Bukkit.isOwnedByCurrentRegion(at)||actor.getGameMode()==GameMode.SPECTATOR)return InteractionResult.FAIL;
        var held=player.getItemInHand(ctx.getHand());if(held.id().equals(TYPE))return InteractionResult.PASS;
        var before=ItemStackUtils.getBukkitStack(held).clone();var initial=actor.getLocation();var c=controller(at);
        if(c==null)return InteractionResult.PASS;
        var gate=BukkitCraftEngine.instance().antiGriefProvider();
        if(!gate.test(actor,Flag.INTERACT,at)||!Bukkit.isOwnedByCurrentRegion(actor)||!Bukkit.isOwnedByCurrentRegion(at)||!initial.equals(actor.getLocation())
                ||!gate.test(actor,Flag.OPEN_CONTAINER,at)||!Bukkit.isOwnedByCurrentRegion(actor)||!Bukkit.isOwnedByCurrentRegion(at)||!initial.equals(actor.getLocation())
                ||CraftEngineBlocks.getCustomBlockState(at.getBlock())!=state||controller(at)!=c||!before.equals(ItemStackUtils.getBukkitStack(player.getItemInHand(ctx.getHand()))))return InteractionResult.FAIL;
        var hit=ctx.getClickedLocation();int slot=BambooTrayRules.slot(hit.x()-p.x(),hit.z()-p.z());
        Sound sound;
        if(held.isEmpty()){
            var taken=c.take(slot,player.isSecondaryUseActive()?Integer.MAX_VALUE:1);if(taken.isEmpty())return InteractionResult.SUCCESS_AND_CANCEL;
            InventoryUtils.give(player,taken);sound=Sound.ENTITY_ITEM_FRAME_REMOVE_ITEM;
        }else{
            int n=c.put(slot,held);if(n==0)return InteractionResult.SUCCESS_AND_CANCEL;
            if(!player.canInstabuild()){held.shrink(n);player.setItemInHand(ctx.getHand(),held);} sound=Sound.ENTITY_ITEM_FRAME_ADD_ITEM;
        }
        at.getWorld().playSound(at,sound,SoundCategory.PLAYERS,1,1);player.swingHand(ctx.getHand());return InteractionResult.SUCCESS_AND_CANCEL;
    }
    public static void registerLoot(){
        if(BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(CONTENT_LOOT)!=null)return;
        LootFunctions.register(CONTENT_LOOT,section->{
            int slot=section.getInt("slot",-1);if(slot<0||slot>=4)throw new IllegalArgumentException("Invalid bamboo tray loot slot "+slot);
            return (item,ctx)->{
                var pos=ctx.getParameterOrThrow(DirectContextParameters.POSITION);var block=pos.getBlock();
                var c=controller(new Location((World)block.world().platformWorld(),block.x(),block.y(),block.z()));
                if(c==null||c.item(slot).isEmpty())return Item.empty();
                return c.item(slot).copy();
            };
        });
    }
    public static final class PlaceItem extends BlockItemBehavior {
        public PlaceItem(){super(TYPE);}
        @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state,Item item){return state;}
    }
}
