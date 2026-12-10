package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.EffectStatusOverlay;
import ict.minesunshineone.kaleido.tundra.EffectStatusInventoryAccess;
import java.util.List;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BossHealthOverlay.class)
abstract class EffectStatusOverlayMixin implements EffectStatusInventoryAccess {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private Map<UUID,LerpingBossEvent> events;
    @Unique private final EffectStatusOverlay kaleido$effectStatus = new EffectStatusOverlay();

    @Override public List<EffectStatusOverlay.InventoryEntry> kaleido$inventoryEffects(){
        return kaleido$effectStatus.inventory(events.values());
    }

    @Redirect(method="extractRenderState",at=@At(value="INVOKE",target="Ljava/util/Map;values()Ljava/util/Collection;"))
    private Collection<LerpingBossEvent> kaleido$ordinaryBossEvents(Map<UUID,LerpingBossEvent> source){
        return kaleido$effectStatus.ordinary(source.values());
    }

    @Inject(method="extractRenderState",at=@At("TAIL"))
    private void kaleido$extractEffectStatus(GuiGraphicsExtractor graphics,CallbackInfo ci){
        kaleido$effectStatus.extract(graphics,minecraft.font,events.values());
    }
}
