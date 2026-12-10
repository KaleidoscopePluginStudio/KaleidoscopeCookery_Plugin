package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.OilPressClient;
import ict.minesunshineone.kaleido.tundra.OilPressMotion;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Player.class)
abstract class OilPressActorMixin implements OilPressClient.Actor {
    @Unique private OilPressMotion.Clock kaleido$press;
    @Unique private ItemStack kaleido$pressStartTool=ItemStack.EMPTY;
    @Unique private Level kaleido$pressLevel;
    @Unique private int kaleido$pressSlot;

    @Override public void kaleido$startPress(int sequence,ItemStack tool){
        var player=(Player)(Object)this;
        if(kaleido$press==null||kaleido$pressLevel!=player.level())kaleido$press=new OilPressMotion.Clock();
        if(kaleido$press.accept(sequence,player.tickCount)){
            kaleido$pressStartTool=tool;
            kaleido$pressLevel=player.level();
            kaleido$pressSlot=player.getInventory().getSelectedSlot();
        }
    }
    @Override public float kaleido$pressFraction(float partial){
        var player=(Player)(Object)this;
        return kaleido$press==null||player.level()!=kaleido$pressLevel||!player.isAlive()||player.isSpectator()?-1:kaleido$press.fraction(player.tickCount,partial);
    }
    @Override public ItemStack kaleido$pressTool(){
        var player=(Player)(Object)this;
        if(kaleido$pressStartTool.isEmpty()||player.getInventory().getSelectedSlot()!=kaleido$pressSlot)return ItemStack.EMPTY;
        var held=player.getMainHandItem();
        // Placeable stones/anvils can transiently become empty before the server rejects the predicted placement.
        if(held.isEmpty())return kaleido$pressStartTool;
        return held.is(kaleido$pressStartTool.getItem())?held:ItemStack.EMPTY;
    }
}
