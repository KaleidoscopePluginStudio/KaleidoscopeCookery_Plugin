package ict.minesunshineone.cookery.oaktable.compat;

import ict.minesunshineone.cookery.oaktable.OakTableStructure;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Correct the client-only pull of a movable carrier when the authoritative table blocks a sticky piston. */
public final class OakTablePistonSync implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:oak_table_piston";

    // The native enum was renamed and reordered in 26.3. Never link its new fields on older servers.
    private static final PushReaction BLOCKED = PushReaction.values()[
            net.momirealms.craftengine.core.block.setting.PushReaction.IMMOVEABLE.minecraftIndex(
                    net.momirealms.craftengine.core.util.VersionHelper.isOrAbove26_3)];

    private final NativeHookInstaller.SlottedHook hook;

    public OakTablePistonSync(Plugin owner) {
        try {
            PistonBaseBlock.class.getDeclaredMethod("triggerEvent", BlockState.class, Level.class, BlockPos.class, int.class, int.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Piston block event signature changed", error);
        }
        Consumer<Object[]> callback = call -> repair(owner, call);
        this.hook = NativeHookInstaller.installSlotted(
                PistonBaseBlock.class.getClassLoader(),
                HOOK_KEY,
                callback,
                named(PistonBaseBlock.class.getName()),
                1,
                slot -> (builder, type, loader, module, domain) -> builder.visit(
                        NativeHookInstaller.adviceForSlot(Retraction.class, slot)
                                .on(named("triggerEvent").and(takesArguments(BlockState.class, Level.class, BlockPos.class, int.class, int.class)))));
    }

    public static void repair(Plugin owner, Object[] call) {
        if (!owner.isEnabled() || !(call[0] instanceof BlockState state) || state.getBlock() != Blocks.STICKY_PISTON
                || !(call[1] instanceof ServerLevel level) || !(call[2] instanceof BlockPos piston)) {
            return;
        }
        BlockPos front = piston.relative(state.getValue(PistonBaseBlock.FACING), 2);
        Location at = new Location(level.getWorld(), front.getX(), front.getY(), front.getZ());
        if (!OakTableStructure.known(at) || !OakTableStructure.table(CraftEngineBlocks.getCustomBlockState(at.getBlock()))
                || level.getBlockState(front).getPistonPushReaction() != BLOCKED) {
            return;
        }
        SafeScheduler.runRegionDelayed(owner, at, () -> {
            if (owner.isEnabled() && OakTableStructure.known(at)
                    && OakTableStructure.table(CraftEngineBlocks.getCustomBlockState(at.getBlock()))) {
                level.getChunkSource().blockChanged(front);
            }
        }, 2);
    }

    @Override
    public void close() {
        this.hook.close();
    }

    public static final class Retraction {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.Argument(0) Object state, @Advice.Argument(1) Object level,
                                @Advice.Argument(2) Object pos, @Advice.Argument(3) int event,
                                @NativeHookInstaller.HookSlot int slot,
                                @Advice.Return boolean success) {
            if (!success || event != 1 || (NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (callback instanceof Consumer consumer) {
                consumer.accept(new Object[]{state, level, pos});
            }
        }
    }
}
