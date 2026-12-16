package ict.minesunshineone.cookery.bambootray;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.lib.item.Items;
import io.papermc.paper.event.block.BlockPreDispenseEvent;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockHitResult;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.Dispenser;
import org.bukkit.block.data.Directional;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;

/** Original dispenser places the tray item itself; it never inserts cargo into the tray. */
public final class BambooTrayDispenser {
    private BambooTrayDispenser(){}
    public static void onDispense(JavaPlugin owner,BlockPreDispenseEvent event){
        if(owner==null||!owner.isEnabled()||!Items.key(event.getItemStack()).equals(BambooTrayBehavior.TYPE))return;
        Block source=event.getBlock();
        if(!known(source)||source.getType()!=Material.DISPENSER)return;
        event.setCancelled(true);
        if (!ItemPolicy.placeable(event.getItemStack())) return;
        var state=(Directional)source.getBlockData();var target=source.getRelative(state.getFacing());
        if(!known(target)||!(source.getState() instanceof Dispenser dispenser))return;
        var inv=dispenser.getInventory();var snapshot=Arrays.stream(inv.getContents()).map(s->s==null?null:s.clone()).toArray(ItemStack[]::new);
        int slot=event.getSlot();if(slot<0||slot>=snapshot.length||snapshot[slot]==null||!snapshot[slot].isSimilar(event.getItemStack()))return;
        var expected=target.getBlockData();Object sourceTile=tile(source);if(sourceTile==null)return;
        Runnable failure=()->source.getWorld().playSound(source.getLocation(),Sound.BLOCK_DISPENSER_FAIL,1,1);
        Bukkit.getRegionScheduler().run(owner,source.getLocation(),task->{
            if(!event.isCancelled()||!known(source)||!known(target)||!state.equals(source.getBlockData())||!expected.equals(target.getBlockData())
                    ||sourceTile!=tile(source)||!Arrays.equals(snapshot,inv.getContents()))return;
            var item=snapshot[slot].asOne();var action=new BlockDispenseEvent(source,item.clone(),target.getLocation().toVector());
            if(!action.callEvent()||!ItemPolicy.placeable(item)||!item.equals(action.getItem())||!known(source)||!known(target)||!state.equals(source.getBlockData())
                    ||!expected.equals(target.getBlockData())||sourceTile!=tile(source)||!Arrays.equals(snapshot,inv.getContents()))return;
            var world=BukkitAdaptor.adapt(source.getWorld());var p=new BlockPos(target.getX(),target.getY(),target.getZ());
            var ctx=new BlockPlaceContext(world,null,InteractionHand.MAIN_HAND,ItemStackUtils.wrap(item),
                    new BlockHitResult(new Vec3d(p.x()+.5,p.y()+.5,p.z()+.5),Direction.UP,p,false));
            var prior=target.getState();
            if(!p.equals(ctx.getClickedPos())||!ctx.canPlace()||!new BambooTrayBehavior.PlaceItem().place(ctx).success()){failure.run();return;}
            if(known(source)&&sourceTile==tile(source)&&Arrays.equals(snapshot,inv.getContents())){
                inv.setItem(slot,snapshot[slot].asQuantity(snapshot[slot].getAmount()-1));
                source.getWorld().playSound(source.getLocation(),Sound.BLOCK_DISPENSER_DISPENSE,1,1);
            }else if(known(target)){
                // A synchronous placement callback changed our source before debit. Revert only our empty tray.
                var live=CraftEngineBlocks.getCustomBlockState(target);
                var tray=BambooTrayBehavior.controller(target.getLocation());
                if(live!=null&&live.owner().value().id().equals(BambooTrayBehavior.TYPE)&&tray!=null&&tray.getInventory().isEmpty()){
                    CraftEngineBlocks.remove(target,null,false,false,false);
                    prior.update(true,false);
                }
            }
        });
    }
    private static boolean known(Block b){return b.getY()>=b.getWorld().getMinHeight()&&b.getY()<b.getWorld().getMaxHeight()
            &&b.getWorld().isChunkLoaded(b.getX()>>4,b.getZ()>>4)&&Bukkit.isOwnedByCurrentRegion(b.getLocation());}
    private static Object tile(Block block){var world=BukkitAdaptor.adapt(block.getWorld());return BlockGetterProxy.INSTANCE.getBlockEntity(world.minecraftWorld(),LocationUtils.toBlockPos(new BlockPos(block.getX(),block.getY(),block.getZ())));}
}
