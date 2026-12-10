package ict.minesunshineone.addons.util;

import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.*;
import java.lang.invoke.*;

/** Resolve on the projectile's region; a returned foreign actor is an identity, never permission to read its state. */
public final class RangedActors {
    private static final MethodHandle OWNER;
    static {
        try {
            Class<?> projectile=Class.forName("net.minecraft.world.entity.projectile.Projectile"),entity=Class.forName("net.minecraft.world.entity.Entity");
            MethodHandle method;
            try { method=MethodHandles.publicLookup().findVirtual(projectile,"getOwnerRaw",MethodType.methodType(entity)); }
            catch(NoSuchMethodException ordinaryPaper){method=MethodHandles.publicLookup().findVirtual(projectile,"getOwner",MethodType.methodType(entity));}
            OWNER=method.asType(MethodType.methodType(Object.class,Object.class));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Projectile owner binding changed",error);}
    }
    private RangedActors(){}
    public static Object nativeOwner(Projectile projectile){
        if(!Bukkit.isOwnedByCurrentRegion(projectile))return null;
        try {return (Object)OWNER.invokeExact(CraftEntityProxy.INSTANCE.getEntity(projectile));}
        catch(Throwable error){throw new IllegalStateException("Cannot resolve local projectile owner",error);}
    }
    public static LivingEntity owner(Projectile projectile){Object raw=nativeOwner(projectile);return raw!=null&&EntityProxy.INSTANCE.getBukkitEntity(raw) instanceof LivingEntity living?living:null;}
    public static LivingEntity attacker(DamageSource source){
        Entity causing=source.getCausingEntity(),direct=source.getDirectEntity();
        if(causing instanceof LivingEntity living)return living;
        return direct instanceof Projectile projectile&&(causing==null||causing==direct)?foreignOwner(projectile):null;
    }
    public static LivingEntity foreignOwner(Projectile projectile){LivingEntity owner=owner(projectile);return owner!=null&&!Bukkit.isOwnedByCurrentRegion(owner)?owner:null;}
}
