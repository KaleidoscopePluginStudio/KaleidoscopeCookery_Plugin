package ict.minesunshineone.kaleido.tundra;

import ict.minesunshineone.kaleido.tundra.mixin.SkewerSoundSourceAccessor;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Binds only CE's private eating clip to the individual display entity that was sent for it. */
public final class SkewerLocalAudio {
    private static final Set<String> CUES=Set.of("one_skewer_eat","two_skewer_eat","three_skewer_eat","four_skewer_eat");
    private static final Map<Integer, Bound> ACTIVE=new HashMap<>();
    private static WeakReference<ClientLevel> world=new WeakReference<>(null);
    private record Bound(Entity entity,SoundInstance clip){}
    private SkewerLocalAudio(){}

    public static boolean ignore(SoundManager manager,SoundInstance sound){
        if(!(sound instanceof EntityBoundSoundInstance bound)||sound.getSource()!=SoundSource.PLAYERS||
                !sound.getIdentifier().getNamespace().equals("kaleidoscope_grilling")||!CUES.contains(sound.getIdentifier().getPath()))return false;
        var mc=Minecraft.getInstance();
        var entity=((SkewerSoundSourceAccessor)(Object)bound).kaleido$sourceEntity();
        if(!mc.isSameThread()||mc.getConnection()==null||mc.level==null||entity.level()!=mc.level||entity.getType()!=EntityTypes.ITEM_DISPLAY)return false;
        if(world.get()!=mc.level){clear(manager);world=new WeakReference<>(mc.level);}
        if(mc.level.getEntity(entity.getId())!=entity)return true;
        var old=ACTIVE.get(entity.getId());
        if(old!=null){
            if(old.entity==entity&&manager.isActive(old.clip))return true;
            manager.stop(old.clip);
        }
        if(ACTIVE.size()>=64&&old==null){ // Do not retain unbounded sounds from a remote server.
            ACTIVE.entrySet().removeIf(e->!manager.isActive(e.getValue().clip));
            if(ACTIVE.size()>=64)return true;
        }
        ACTIVE.put(entity.getId(),new Bound(entity,sound));
        return false;
    }
    public static void remove(IntList ids){
        var mc=Minecraft.getInstance();
        if(world.get()!=mc.level)return;
        ids.forEach((int id)->{var bound=ACTIVE.remove(id);if(bound!=null)mc.getSoundManager().stop(bound.clip);});
    }
    public static void clear(SoundManager manager){
        ACTIVE.values().forEach(bound->manager.stop(bound.clip));ACTIVE.clear();world.clear();
    }
}
