package ict.minesunshineone.kaleido.tundra.mixin;

import ict.minesunshineone.kaleido.tundra.EffectStatusInventoryAccess;
import ict.minesunshineone.kaleido.tundra.EffectStatusNames;
import java.util.ArrayList;
import java.util.Collections;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Merge render rows, not MobEffectInstance objects: no fake registry IDs and no altered gameplay effects. */
@Mixin(EffectsInInventory.class)
abstract class EffectInventoryMixin {
    @Shadow @Final private AbstractContainerScreen<?> screen;
    @Shadow @Final private Minecraft minecraft;
    @Invoker("getEffectName") abstract Component kaleido$nativeName(MobEffectInstance effect);
    @Invoker("extractBackground") abstract int kaleido$background(GuiGraphicsExtractor graphics,Font font,Component name,Component time,int x,int y,boolean ambient,int width);
    @Invoker("extractText") abstract void kaleido$text(GuiGraphicsExtractor graphics,Component name,Component time,Font font,int x,int y,int width,int spacing,int mouseX,int mouseY);

    @Inject(method="extractRenderState",at=@At("HEAD"),cancellable=true)
    private void kaleido$mergeEffects(GuiGraphicsExtractor graphics,int mouseX,int mouseY,CallbackInfo ci){
        if(minecraft.player==null||minecraft.level==null)return;
        var geom=(EffectInventoryScreenAccessor)screen;
        int x=geom.kaleido$left()+geom.kaleido$canvasWidth()+2, right=screen.width-x;
        if(right<32)return;
        var extra=((EffectStatusInventoryAccess)minecraft.gui.hud.getBossOverlay()).kaleido$inventoryEffects();
        if(extra.isEmpty())return; // Completely native path without the structured server data.
        var normal=new ArrayList<>(minecraft.player.getActiveEffects());
        Collections.sort(normal);
        int total=normal.size()+extra.size(),spacing=total>5?Math.max(1,132/(total-1)):33;
        int width=right>=120?right-7:32;
        var font=screen.getFont();int y=geom.kaleido$top();
        for(var effect:normal){
            var name=kaleido$nativeName(effect);
            var clock=MobEffectUtil.formatDuration(effect,1f,minecraft.level.tickRateManager().tickrate());
            int box=kaleido$background(graphics,font,name,clock,x,y,effect.isAmbient(),width);
            kaleido$text(graphics,name,clock,font,x,y,box,spacing,mouseX,mouseY);
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED,Hud.getMobEffectSprite(effect.getEffect()),x+7,y+7,18,18);
            y+=spacing;
        }
        for(var effect:extra){
            var key=effect.id();var name=EffectStatusNames.name(key,minecraft.getLanguageManager().getSelected());
            if(effect.amplifier()>0&&effect.amplifier()<=9)name.append(" ").append(Component.translatable("enchantment.level."+(effect.amplifier()+1)));
            var clock=Component.literal(effect.time());
            int box=kaleido$background(graphics,font,name,clock,x,y,false,width);
            kaleido$text(graphics,name,clock,font,x,y,box,spacing,mouseX,mouseY);
            var texture=Identifier.fromNamespaceAndPath(key.getNamespace(),"textures/mob_effect/"+key.getPath()+".png");
            if(minecraft.getResourceManager().getResource(texture).isPresent())
                graphics.blit(RenderPipelines.GUI_TEXTURED,texture,x+7,y+7,0f,0f,18,18,18,18);
            else if(effect.fallbackIcon().getStyle().getFont() instanceof net.minecraft.network.chat.FontDescription.Resource glyphFont&&
                    !glyphFont.id().equals(Identifier.withDefaultNamespace("default")))
                graphics.text(font,effect.fallbackIcon(),x+10,y+11,-1);
            y+=spacing;
        }
        ci.cancel();
    }
}
