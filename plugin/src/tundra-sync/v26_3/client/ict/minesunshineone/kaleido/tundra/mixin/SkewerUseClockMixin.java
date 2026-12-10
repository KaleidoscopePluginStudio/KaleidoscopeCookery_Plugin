package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.AlternateSkewerClock;
import ict.minesunshineone.kaleido.tundra.SkewerClockMarker;
import ict.minesunshineone.kaleido.tundra.SkewerClockState;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class SkewerUseClockMixin implements SkewerClockState {
    @Shadow private ItemStack useItem;
    @Shadow private int useItemRemaining;
    @Unique private AlternateSkewerClock kaleido$clock;
    @Unique private CustomData kaleido$checkedData;
    @Unique private String kaleido$marker;

    @Inject(method="updatingUsingItem", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/LivingEntity;updateUsingItem(Lnet/minecraft/world/item/ItemStack;)V"))
    private void kaleido$matchSkewerDuration(CallbackInfo ci){
        var local=Minecraft.getInstance().player;
        if(local!=(Object)this) return;
        // Vanilla has just rebound useItem to the actual stack in the selected hand.
        var data=useItem.get(DataComponents.CUSTOM_DATA);
        if(data!=kaleido$checkedData){
            kaleido$checkedData=data;
            kaleido$marker=SkewerClockMarker.alternate(data);
        }
        if(kaleido$clock==null){
            if(kaleido$marker==null) return;
            kaleido$clock=new AlternateSkewerClock();
        }
        if(kaleido$marker==null&&!kaleido$clock.adjusted()) return;
        int vanilla=useItem.getItem().getUseDuration(useItem,local);
        useItemRemaining=kaleido$clock.reconcile(kaleido$marker,vanilla,useItemRemaining);
    }

    @Inject(method="stopUsingItem", at=@At("RETURN"))
    private void kaleido$endSkewerClock(CallbackInfo ci){
        if(kaleido$clock!=null) kaleido$clock.stopped();
    }

    @Inject(method="onSyncedDataUpdated(Lnet/minecraft/network/syncher/EntityDataAccessor;)V",at=@At("RETURN"))
    private void kaleido$serverEndedSkewer(EntityDataAccessor<?> accessor,CallbackInfo ci){
        // The vanilla stop packet can clear useItem directly instead of calling stopUsingItem().
        if(kaleido$clock!=null&&useItem.isEmpty()) kaleido$clock.stopped();
    }

    @Override public boolean kaleido$alternateSkewerClock(ItemStack stack){
        return kaleido$clock!=null&&kaleido$clock.adjusted()&&useItem==stack;
    }
}
