package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;

/** The source pot is picked up whole; it is never eaten as a placed dish. */
public final class SourceMilkTeaBehavior extends BukkitBlockBehavior implements BlockShape {
    public static final Key TYPE=Key.of("kaleidoscopecookery:source_milk_tea");
    private final Object shape=ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(3/16d,0,3/16d,13/16d,10/16d,13/16d));
    public SourceMilkTeaBehavior(BlockDefinition block){super(block);}
    @Override public ImmutableBlockState updateStateForPlacement(net.momirealms.craftengine.core.world.context.BlockPlaceContext context,ImmutableBlockState state){return state.with(state.<net.momirealms.craftengine.core.util.Direction>getProperty("facing"),context.getHorizontalDirection().opposite());}
    private static boolean ready(Player player,Location at,ImmutableBlockState state){return Bukkit.isOwnedByCurrentRegion(player)&&Bukkit.isOwnedByCurrentRegion(at)&&player.isValid()&&!player.isDead()&&player.getWorld()==at.getWorld()&&player.getGameMode()!=GameMode.SPECTATOR&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state;}
    @Override public InteractionResult useOnBlock(UseOnContext context,ImmutableBlockState state){return useWithoutItem(context,state);}
    @Override public InteractionResult useWithoutItem(UseOnContext context,ImmutableBlockState state){
        if(context.getPlayer()==null||context.getHand()!=InteractionHand.MAIN_HAND)return InteractionResult.PASS;
        Player player=(Player)context.getPlayer().platformPlayer();var pos=context.getClickedPos();Location at=new Location((World)context.getLevel().platformWorld(),pos.x(),pos.y(),pos.z());
        if(!ready(player,at,state)||!InteractGuard.canInteract(context.getPlayer(),context.getLevel(),pos)||!InteractGuard.canBreak(context.getPlayer(),context.getLevel(),pos.x(),pos.y(),pos.z())||!ready(player,at,state))return InteractionResult.FAIL;
        Item item=Item.byId(state.owner().value().id());if(item==null||item.isEmpty())return InteractionResult.FAIL;
        BlockBreakEvent event=new BlockBreakEvent(at.getBlock(),player);Bukkit.getPluginManager().callEvent(event);
        if(event.isCancelled()||!ready(player,at,state)||!CraftEngineBlocks.remove(at.getBlock()))return InteractionResult.FAIL;
        if(event.isDropItems())InventoryUtils.give(context.getPlayer(),item.copyWithCount(1));
        at.getWorld().playSound(at,Sound.BLOCK_DECORATED_POT_BREAK,SoundCategory.BLOCKS,1,1);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return shape; }
}
