package ict.minesunshineone.cookery.bambootray;

import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.util.Key;

import java.lang.reflect.Method;

/** Calls the exact vanilla rain and water-stalactite predicates used by the original tray. */
final class BambooTrayWeather {
    private static final Key COLORLESS_GLASS=Key.of("c:glass_blocks/colorless"), COLORLESS_PANE=Key.of("c:glass_panes/colorless");
    private static final class Native {
        static final Class<?> LEVEL=type("net.minecraft.world.level.Level"), SERVER=type("net.minecraft.server.level.ServerLevel"), POS=type("net.minecraft.core.BlockPos");
        static final Class<?> DRIP=type("net.minecraft.world.level.block.PointedDripstoneBlock");
        static final Method RAIN_AT=method(LEVEL,"isRainingAt",POS), SKY=method(LEVEL,"canSeeSky",POS);
        static final Method TIP=method(DRIP,"findStalactiteTipAboveCauldron",LEVEL,POS), FLUID=method(DRIP,"getCauldronFillFluidType",SERVER,POS);
        static final Object WATER=water();
        static Class<?> type(String name) {
            try {return Class.forName(name);} catch (ReflectiveOperationException e) {throw new IllegalStateException("Missing vanilla weather type: "+name,e);}
        }
        static Method method(Class<?> owner,String name,Class<?>... args) {
            try {return owner.getMethod(name,args);} catch (ReflectiveOperationException e) {throw new IllegalStateException("Missing vanilla weather method: "+name,e);}
        }
        static Object water() {
            try {return type("net.minecraft.world.level.material.Fluids").getField("WATER").get(null);} catch (ReflectiveOperationException e) {throw new IllegalStateException("Missing vanilla water fluid",e);}
        }
    }
    private BambooTrayWeather() { }

    static BambooTrayRules.Stage at(World world, BlockPos p) {
        var bukkit=(org.bukkit.World)world.platformWorld();Object level=world.minecraftWorld();
        var above=LocationUtils.toBlockPos(new BlockPos(p.x(),p.y()+1,p.z()));
        try {
            if ((boolean)Native.RAIN_AT.invoke(level,above)) return BambooTrayRules.Stage.WETTING;
            Object tip=Native.TIP.invoke(null,level,LocationUtils.toBlockPos(p));
            if (tip!=null && Native.FLUID.invoke(null,level,tip)==Native.WATER) return BambooTrayRules.Stage.WETTING;
            if (bukkit.hasStorm()) return BambooTrayRules.Stage.NONE;
            if ((boolean)Native.SKY.invoke(level,above)) return BambooTrayRules.Stage.DRYING;
            int maxY = Math.min(bukkit.getMaxHeight() - 1, bukkit.getHighestBlockYAt(p.x(), p.z()));
            for (int y=p.y()+1;y<=maxY;y++) {
                var raw=bukkit.getBlockAt(p.x(),y,p.z());
                if (raw.getType().isAir() || raw.getType()==org.bukkit.Material.GLASS || raw.getType()==org.bukkit.Material.GLASS_PANE) continue;
                var check=world.getBlock(new BlockPos(p.x(),y,p.z()));
                if (check.id().equals(BambooTrayBehavior.TYPE) || check.is(COLORLESS_GLASS) || check.is(COLORLESS_PANE)) continue;
                return BambooTrayRules.Stage.NONE;
            }
            return BambooTrayRules.Stage.DRYING;
        } catch (ReflectiveOperationException e) {throw new IllegalStateException("Cannot inspect original bamboo tray climate",e);}
    }
}
