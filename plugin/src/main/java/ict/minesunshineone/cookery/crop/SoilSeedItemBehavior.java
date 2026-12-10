package ict.minesunshineone.cookery.crop;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import org.bukkit.*;

/** Optional addon crop selection; CE still owns placement events, rollback and item cost. */
public final class SoilSeedItemBehavior extends BlockItemBehavior {
    private static final Key SOUL_PEPPER=Key.of("kaleidoscope_nether:soul_pepper");
    public SoilSeedItemBehavior(Key normalCrop){super(normalCrop);}
    // CE applies item block_state after the crop chooses its initial growth stage.
    @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state,net.momirealms.craftengine.core.item.Item item){return state;}
    private static boolean known(UseOnContext context,BlockPos pos){
        var world=(World)context.getLevel().platformWorld();return world.isChunkLoaded(pos.x()>>4,pos.z()>>4)&&Bukkit.isOwnedByCurrentRegion(world,pos.x()>>4,pos.z()>>4);
    }
    @Override public InteractionResult useOnBlock(UseOnContext context){
        if(!known(context,context.getClickedPos())||!known(context,context.getClickedPos().relative(context.getClickedFace())))return InteractionResult.FAIL;
        return super.useOnBlock(context);
    }
    @Override public InteractionResult place(BlockPlaceContext context){
        if(!known(context,context.getClickedPos())||context.getPlayer()!=null&&!Bukkit.isOwnedByCurrentRegion((org.bukkit.entity.Player)context.getPlayer().platformPlayer()))return InteractionResult.FAIL;
        return super.place(context);
    }
    @Override protected ImmutableBlockState getPlacementState(BlockPlaceContext context,BlockDefinition normal){
        var pos=context.getClickedPos();var world=(World)context.getLevel().platformWorld();var at=new Location(world,pos.x(),pos.y(),pos.z());
        if(!world.isChunkLoaded(pos.x()>>4,pos.z()>>4)||!Bukkit.isOwnedByCurrentRegion(at))return null;
        if(context.getPlayer()!=null&&!Bukkit.isOwnedByCurrentRegion((org.bukkit.entity.Player)context.getPlayer().platformPlayer()))return null;
        if(context.getItem().id().asString().equals("kaleidoscopecookery:chili_seed")){
            var soil=world.getBlockAt(pos.x(),pos.y()-1,pos.z()).getType();
            if(soil==Material.SOUL_SOIL||soil==Material.SOUL_SAND){
                var alternate=CraftEngineBlocks.byId(SOUL_PEPPER);
                if(alternate!=null)return super.getPlacementState(context,alternate);
            }
        }
        return super.getPlacementState(context,normal);
    }
}
