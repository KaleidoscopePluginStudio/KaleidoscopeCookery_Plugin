package ict.minesunshineone.kaleido.tundra;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

public final class OilPressClient {
    private OilPressClient() { }

    public interface Actor {
        void kaleido$startPress(int sequence,ItemStack tool);
        float kaleido$pressFraction(float partial);
        ItemStack kaleido$pressTool();
    }
    /** Reused render-state storage; no allocation of native item state on an ordinary render. */
    public interface Frame {
        float kaleido$pressTime();
        ItemStackRenderState kaleido$pressModel();
        void kaleido$pressTime(float time);
    }
    public static void receive(ClientPacketListener listener,byte[] data){
        var mc=Minecraft.getInstance();var strike=OilPressMotion.Strike.read(data);
        if(strike==null||mc.getConnection()!=listener||mc.level==null)return;
        var entity=mc.level.getEntity(strike.entityId());
        if(entity instanceof Player actor&&actor.isAlive()&&!actor.isSpectator()&&actor.getUUID().equals(strike.uuid()))
        {
            var kind=strike.toolId()<0?null:BuiltInRegistries.ITEM.byId(strike.toolId());
            if(strike.toolId()>=0&&(kind==null||BuiltInRegistries.ITEM.getId(kind)!=strike.toolId()))return;
            ((Actor)actor).kaleido$startPress(strike.sequence(),kind==null?ItemStack.EMPTY:kind.getDefaultInstance());
        }
    }
    public static void submit(OilPressMotion.ToolPose tool,ItemStackRenderState item,PoseStack stack,SubmitNodeCollector nodes,int light,int outline){
        stack.pushPose();
        try {
            stack.translate(tool.x(),tool.y(),tool.z());stack.rotateDegrees(Axis.XP,tool.xRot());stack.rotateDegrees(Axis.YP,180F);
            stack.scale(tool.scale(),tool.scale(),tool.scale());item.submit(stack,nodes,light,OverlayTexture.NO_OVERLAY,outline);
        } finally {stack.popPose();}
    }
}
