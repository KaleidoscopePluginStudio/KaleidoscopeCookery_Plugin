package ict.minesunshineone.cookery.crop;

import net.kaleidoscope.lib.recipe.CropLoot;
import net.kaleidoscope.lib.recipe.CropSettings;
import net.kaleidoscope.cookery.block.behavior.HarvestableCrop;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.*;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.*;
import net.momirealms.craftengine.core.block.property.IntegerProperty;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.event.CraftEventFactoryProxy;
import net.momirealms.craftengine.proxy.minecraft.core.*;
import net.momirealms.craftengine.proxy.minecraft.world.level.*;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.inventory.*;
import java.util.*;

/** Native random ticks and CE interactions; no per-plant task or block entity. */
public final class TeaTreeBehavior extends BukkitBlockBehavior implements RandomTickBlock, BonemealableBlock, HarvestableCrop, BlockShape {
    public static final Key TYPE = Key.of("kaleidoscopecookery:tea_tree");
    public static final BlockBehaviorFactory<TeaTreeBehavior> FACTORY = TeaTreeBehavior::new;
    private final IntegerProperty age;
    private final CropBlockBehavior bonemeal;
    private final Object[] shapes = new Object[6];
    private final Object empty = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0,0,0,0,0,0));
    private TeaTreeBehavior(BlockDefinition block, ConfigSection section) {
        super(block);
        age = (IntegerProperty) block.<Integer>getProperty("age");
        if (age.min != 0 || age.max != 5) throw new IllegalArgumentException("Tea tree requires age 0..5");
        bonemeal = CropBlockBehavior.FACTORY.create(block, CropSettings.of(block).growthSection(section));
        for (int i=0;i<6;i++) shapes[i]=ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(3d/16,0,3d/16,13d/16,(4d+i)/16,13d/16));
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) { return state.with(age,0); }
    @Override public boolean canRandomlyTick(ImmutableBlockState state) { return state.get(age)<5; }
    public static int growthBound(boolean eastWest, boolean northSouth) { return eastWest != northSouth ? 4 : 5; }
    @Override public void randomTick(Object block, Object[] args) {
        var state=BlockStateUtils.getNullableCustomBlockState(args[0]);
        if(state==null||state.owner().value()!=blockDefinition||!canRandomlyTick(state))return;
        int x=Vec3iProxy.INSTANCE.getX(args[2]),y=Vec3iProxy.INSTANCE.getY(args[2]),z=Vec3iProxy.INSTANCE.getZ(args[2]);
        World world=LevelProxy.INSTANCE.getWorld(args[1]);
        for(int cx=(x-1)>>4;cx<=((x+1)>>4);cx++)for(int cz=(z-1)>>4;cz<=((z+1)>>4);cz++)
            if(!world.isChunkLoaded(cx,cz)||!Bukkit.isOwnedByCurrentRegion(world,cx,cz))return;
        Object sample=BlockPosProxy.MutableBlockPosProxy.INSTANCE.newInstance();
        Vec3iProxy.INSTANCE.setX(sample,x);Vec3iProxy.INSTANCE.setY(sample,y+1);Vec3iProxy.INSTANCE.setZ(sample,z);
        if(CropBlockBehavior.getRawBrightness(args[1],sample)<CropSettings.of(state).light(9))return;
        boolean ew=neighbor(args[1],sample,x-1,y,z)||neighbor(args[1],sample,x+1,y,z);
        boolean ns=neighbor(args[1],sample,x,y,z-1)||neighbor(args[1],sample,x,y,z+1);
        if(CropSettings.of(state).grows(growthBound(ew,ns))
                &&CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(args[1],args[2],state.with(age,state.get(age)+1).customBlockState().minecraftState(),UpdateFlags.UPDATE_CLIENTS))
            world.sendGameEvent(null,GameEvent.BLOCK_CHANGE,new org.bukkit.util.Vector(x+.5,y+.5,z+.5));
    }
    private boolean neighbor(Object level,Object pos,int x,int y,int z){
        Vec3iProxy.INSTANCE.setX(pos,x);Vec3iProxy.INSTANCE.setY(pos,y);Vec3iProxy.INSTANCE.setZ(pos,z);
        var state=BlockStateUtils.getNullableCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level,pos));
        return state!=null&&state.owner().value()==blockDefinition;
    }
    @Override public boolean isValidBonemealTarget(Object block,Object[] args){return bonemeal.isValidBonemealTarget(block,args);}
    @Override public boolean isBonemealSuccess(Object block,Object[] args){return true;}
    @Override public void performBonemeal(Object block,Object[] args){bonemeal.performBonemeal(block,args);}
    @Override public InteractionResult useOnBlock(UseOnContext context,ImmutableBlockState state){
        var player=context.getPlayer();
        if(player==null||player.isAdventureMode()||CropLoot.isRangeTool(context.getItem()))return InteractionResult.PASS;
        var pos=context.getClickedPos();
        if(!Bukkit.isOwnedByCurrentRegion((Player)player.platformPlayer())||!Bukkit.isOwnedByCurrentRegion((World)context.getLevel().platformWorld(),pos.x()>>4,pos.z()>>4))return InteractionResult.FAIL;
        if(state.get(age)<5)return bonemeal.useOnBlock(context,state);
        if(context.getHand()!=net.momirealms.craftengine.core.entity.player.InteractionHand.MAIN_HAND)return InteractionResult.PASS;
        if(!CropSettings.of(state).hand())return InteractionResult.PASS;
        if(!harvest((Player)player.platformPlayer(),context.getLevel(),pos,state,player,false,
                context.getHand()==net.momirealms.craftengine.core.entity.player.InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND))return InteractionResult.FAIL;
        player.swingHand(context.getHand());return InteractionResult.SUCCESS_AND_CANCEL;
    }
    @Override public boolean harvest(net.momirealms.craftengine.core.world.World world,net.momirealms.craftengine.core.world.BlockPos pos,ImmutableBlockState state,net.momirealms.craftengine.core.entity.player.Player player){
        return harvest((Player)player.platformPlayer(),world,pos,state,player,true,EquipmentSlot.HAND);
    }
    private boolean unchanged(Player actor,Location before,Location at,ImmutableBlockState state){
        return Bukkit.isOwnedByCurrentRegion(actor)&&Bukkit.isOwnedByCurrentRegion(at)&&actor.isValid()&&!actor.isDead()
                &&actor.getGameMode()!=GameMode.SPECTATOR&&actor.getGameMode()!=GameMode.ADVENTURE&&actor.getWorld()==at.getWorld()
                &&actor.getLocation().distanceSquared(before)==0&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state;
    }
    private boolean harvest(Player actor,net.momirealms.craftengine.core.world.World world,net.momirealms.craftengine.core.world.BlockPos pos,ImmutableBlockState state,net.momirealms.craftengine.core.entity.player.Player player,boolean sickle,EquipmentSlot hand){
        var rule=CropSettings.of(state);
        if(!rule.allow(sickle))return false;
        Location at=new Location((World)world.platformWorld(),pos.x(),pos.y(),pos.z());
        if(!Bukkit.isOwnedByCurrentRegion(actor)||!Bukkit.isOwnedByCurrentRegion(at)||state.owner().value()!=blockDefinition||state.get(age)!=5)return false;
        var before=actor.getLocation();
        if(!unchanged(actor,before,at,state)||!InteractGuard.canBreak(player,world,pos.x(),pos.y(),pos.z())||!unchanged(actor,before,at,state)
                ||!InteractGuard.canInteract(player,world,pos)||!unchanged(actor,before,at,state))return false;
        WorldPosition center=new WorldPosition(world,pos.x()+.5,pos.y()+.5,pos.z()+.5);
        List<ItemStack> drops;
        if (player.canInstabuild()) {
            drops = new ArrayList<>();
        } else if (sickle) {
            drops = CropLoot.stacks(CropLoot.roll(state, center, player, true, null, true, 0));
        } else {
            var leaves = net.kaleidoscope.lib.item.Items.create("kaleidoscopecookery:fresh_tea_leaves", 1);
            if (leaves == null) return false;
            drops = CropLoot.adjust(state, false, List.of(leaves));
        }
        var event=new PlayerHarvestBlockEvent(actor,at.getBlock(),hand,drops);
        if(!event.callEvent()||!unchanged(actor,before,at,state))return false;
        if(!LevelWriterProxy.INSTANCE.setBlock(world.minecraftWorld(),LocationUtils.toBlockPos(pos),state.with(age,rule.reset(sickle, sickle ? 0 : 3, 5)).customBlockState().minecraftState(),UpdateFlags.UPDATE_CLIENTS))return false;
        if(!player.canInstabuild()&&GameRuleCompat.blockDrops(at.getWorld()))for(var item:event.getItemsHarvested())if(item!=null&&!item.isEmpty())at.getWorld().dropItemNaturally(at.clone().add(.5,.5,.5),item);
        world.playBlockSound(center,Key.of("minecraft:block.crop.break"),1,1);
        at.getWorld().sendGameEvent(actor,GameEvent.BLOCK_CHANGE,at.toVector());
        return true;
    }
    private Object shape(Object state){var custom=BlockStateUtils.getNullableCustomBlockState(state);return custom==null?empty:shapes[custom.get(age)];}
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return shape(state); }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return empty; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return empty; }
}
