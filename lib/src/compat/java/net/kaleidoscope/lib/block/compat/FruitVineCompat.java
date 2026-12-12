package net.kaleidoscope.lib.block.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.kaleidoscope.lib.compat.EntityClassResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.block.UpdateFlags;
import org.bukkit.craftbukkit.event.CraftEventFactory;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) native vine feedback and spread backend for {@link net.kaleidoscope.lib.block.FruitVineBehavior}.
 */
public final class FruitVineCompat {
    private static volatile Object itemUsedOnBlockTrigger;
    private static volatile Method triggerMethod;
    private static volatile MethodHandle playSoundHandle;

    private FruitVineCompat() { }

    private static MethodHandle resolvePlaySound() {
        MethodHandle cached = playSoundHandle;
        if (cached != null) {
            return cached;
        }
        try {
            Method method;
            try {
                method = Level.class.getMethod("playSound",
                        Entity.class, BlockPos.class, SoundEvent.class, SoundSource.class, float.class, float.class);
            } catch (NoSuchMethodException legacy1214) {
                method = Level.class.getMethod("playSound",
                        net.minecraft.world.entity.player.Player.class, BlockPos.class,
                        SoundEvent.class, SoundSource.class, float.class, float.class);
            }
            MethodHandle handle = MethodHandles.publicLookup().unreflect(method);
            playSoundHandle = handle;
            return handle;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve Level.playSound method", error);
        }
    }

    private static void playSound(Level level, Entity except, BlockPos pos,
                                  SoundEvent sound, SoundSource source, float volume, float pitch) {
        try {
            resolvePlaySound().invoke(level, except, pos, sound, source, volume, pitch);
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot play vine sound", error);
        }
    }

    public static int randomAge(Object level) {
        return ((LevelAccessor) level).getRandom().nextInt(25);
    }

    public static double randomDouble(Object random) {
        return ((RandomSource) random).nextDouble();
    }

    public static float randomFloat(Object level) {
        return ((LevelAccessor) level).getRandom().nextFloat();
    }

    public static void handleSpread(Object level, Object sourcePos, Object targetPos, Object state) {
        CraftEventFactory.handleBlockSpreadEvent(
                (LevelAccessor) level, (BlockPos) sourcePos, (BlockPos) targetPos,
                (BlockState) state, UpdateFlags.UPDATE_ALL);
    }

    public static void harvested(Object rawLevel, Object rawPos, Player actor, Object rawReplacement, List<ItemStack> drops) {
        Level level = (Level) rawLevel;
        BlockPos pos = (BlockPos) rawPos;
        for (ItemStack drop : drops) {
            if (drop != null && !drop.isEmpty()) {
                Block.popResource(level, pos, CraftItemStack.asNMSCopy(drop));
            }
        }
        float pitch = 0.8f + level.getRandom().nextFloat() * 0.4f;
        playSound(level, null, pos, SoundEvents.CAVE_VINES_PICK_BERRIES, SoundSource.BLOCKS, 1.0f, pitch);
        changed(level, pos, actor, (BlockState) rawReplacement);
    }

    public static void beforeShear(Player actor, Object rawPos, ItemStack shears) {
        try {
            if (triggerMethod == null) {
                Class<?> criteriaClass = EntityClassResolver.criteriaTriggers();
                Field field = criteriaClass.getField("ITEM_USED_ON_BLOCK");
                Object trigger = field.get(null);
                Method method = null;
                for (Class<?> itemType : new Class<?>[]{
                        EntityClassResolver.resolveOptional("net.minecraft.world.item.ItemInstance"),
                        net.minecraft.world.item.ItemStack.class}) {
                    if (itemType == null) {
                        continue;
                    }
                    try {
                        method = trigger.getClass().getMethod("trigger", ServerPlayer.class, BlockPos.class, itemType);
                        break;
                    } catch (NoSuchMethodException ignored) {
                        // Try next candidate
                    }
                }
                if (method == null) {
                    throw new NoSuchMethodException("trigger(ServerPlayer, BlockPos, ItemInstance|ItemStack)");
                }
                itemUsedOnBlockTrigger = trigger;
                triggerMethod = method;
            }
            triggerMethod.invoke(
                    itemUsedOnBlockTrigger,
                    BukkitAdaptor.adapt(actor).minecraftEntity(),
                    rawPos,
                    CraftItemStack.asNMSCopy(shears));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot trigger ITEM_USED_ON_BLOCK criterion", error);
        }
    }

    public static void sheared(Object rawLevel, Object rawPos, Player actor, Object rawReplacement, Object rawVisualBefore) {
        Level level = (Level) rawLevel;
        BlockPos pos = (BlockPos) rawPos;
        BlockState visualBefore = (BlockState) rawVisualBefore;
        boolean predicts = visualBefore.getBlock() instanceof GrowingPlantHeadBlock head && !head.isMaxAge(visualBefore);
        Entity except = predicts ? (Entity) BukkitAdaptor.adapt(actor).minecraftEntity() : null;
        playSound(level, except, pos, SoundEvents.GROWING_PLANT_CROP, SoundSource.BLOCKS, 1.0f, 1.0f);
        changed(level, pos, actor, (BlockState) rawReplacement);
    }

    private static void changed(Level level, BlockPos pos, Player actor, BlockState replacement) {
        Entity entity = actor == null ? null : (Entity) BukkitAdaptor.adapt(actor).minecraftEntity();
        level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(entity, replacement));
    }
}
