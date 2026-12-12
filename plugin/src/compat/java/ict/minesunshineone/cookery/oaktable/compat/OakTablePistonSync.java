package ict.minesunshineone.cookery.oaktable.compat;

import ict.minesunshineone.cookery.oaktable.OakTableStructure;
import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Correct the client-only pull of a movable carrier when the authoritative table blocks a sticky piston. */
public final class OakTablePistonSync implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:oak_table_piston";

    private final ClassLoader serverLoader;
    private final Consumer<Object[]> callback;
    private final Instrumentation agent;
    private final ResettableClassFileTransformer transformer;

    public OakTablePistonSync(Plugin owner) {
        this.serverLoader = PistonBaseBlock.class.getClassLoader();
        this.callback = call -> repair(owner, call);
        try {
            PistonBaseBlock.class.getDeclaredMethod("triggerEvent", BlockState.class, Level.class, BlockPos.class, int.class, int.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Piston block event signature changed", error);
        }
        NativeHookInstaller.bind(this.serverLoader, HOOK_KEY, this.callback);
        this.agent = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean applied = new AtomicBoolean();
        this.transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.set(true);
                    }
                })
                .type(named(PistonBaseBlock.class.getName()))
                .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(Retraction.class)
                        .on(named("triggerEvent").and(takesArguments(BlockState.class, Level.class, BlockPos.class, int.class, int.class)))))
                .installOn(this.agent);
        if (failure.get() != null || !applied.get()) {
            NativeHookInstaller.unbind(this.serverLoader, HOOK_KEY, this.callback);
            this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Oak Table sticky-piston projection hook failed", failure.get());
        }
    }

    public static void repair(Plugin owner, Object[] call) {
        if (!owner.isEnabled() || !(call[0] instanceof BlockState state) || state.getBlock() != Blocks.STICKY_PISTON
                || !(call[1] instanceof ServerLevel level) || !(call[2] instanceof BlockPos piston)) {
            return;
        }
        BlockPos front = piston.relative(state.getValue(PistonBaseBlock.FACING), 2);
        Location at = new Location(level.getWorld(), front.getX(), front.getY(), front.getZ());
        if (!OakTableStructure.known(at) || !OakTableStructure.table(CraftEngineBlocks.getCustomBlockState(at.getBlock()))
                || level.getBlockState(front).getPistonPushReaction() != PushReaction.IMMOVEABLE) {
            return;
        }
        Bukkit.getRegionScheduler().runDelayed(owner, at, task -> {
            if (owner.isEnabled() && OakTableStructure.known(at)
                    && OakTableStructure.table(CraftEngineBlocks.getCustomBlockState(at.getBlock()))) {
                level.getChunkSource().blockChanged(front);
            }
        }, 2);
    }

    @Override
    public void close() {
        NativeHookInstaller.unbind(this.serverLoader, HOOK_KEY, this.callback);
        if (!this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Oak Table piston hook reset rejected");
        }
    }

    public static final class Retraction {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.Argument(0) Object state, @Advice.Argument(1) Object level,
                                @Advice.Argument(2) Object pos, @Advice.Argument(3) int event,
                                @Advice.Return boolean success) {
            if (!success || event != 1) {
                return;
            }
            Object callback = NativeHookRegistry.get(HOOK_KEY);
            if (callback instanceof Consumer consumer) {
                consumer.accept(new Object[]{state, level, pos});
            }
        }
    }
}
