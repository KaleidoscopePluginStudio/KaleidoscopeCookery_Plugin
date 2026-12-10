package ict.minesunshineone.cookery.oaktable;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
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
    private final Instrumentation agent;
    private final ResettableClassFileTransformer transformer;

    public OakTablePistonSync() {
        try { PistonBaseBlock.class.getDeclaredMethod("triggerEvent", BlockState.class, Level.class, BlockPos.class, int.class, int.class); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Piston block event signature changed", error); }
        Instrumentation current;
        try { current = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException missing) { current = ByteBuddyAgent.install(); }
        agent = current;
        var failure = new AtomicReference<Throwable>();
        var applied = new AtomicBoolean();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) { applied.set(true); }
                })
                .type(named(PistonBaseBlock.class.getName()))
                .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(Retraction.class)
                        .on(named("triggerEvent").and(takesArguments(BlockState.class, Level.class, BlockPos.class, int.class, int.class)))))
                .installOn(agent);
        if (failure.get() != null || !applied.get()) {
            transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Oak Table sticky-piston projection hook failed", failure.get());
        }
    }

    public static void repair(Plugin owner, Object[] call) {
        if (!owner.isEnabled() || !(call[0] instanceof BlockState state) || !state.is(Blocks.STICKY_PISTON)
                || !(call[1] instanceof ServerLevel level) || !(call[2] instanceof BlockPos piston)) return;
        BlockPos front = piston.relative(state.getValue(PistonBaseBlock.FACING), 2);
        Location at = new Location(level.getWorld(), front.getX(), front.getY(), front.getZ());
        if (!OakTableStructure.known(at) || !OakTableStructure.table(CraftEngineBlocks.getCustomBlockState(at.getBlock()))
                || level.getBlockState(front).getPistonPushReaction() != PushReaction.IMMOVEABLE) return;
        // The native block event is broadcast after triggerEvent returns. Queue the real state afterwards;
        // CraftEngine's outgoing block mapping still supplies the client's carrier, not a server-only ID.
        Bukkit.getRegionScheduler().runDelayed(owner, at, task -> {
            if (owner.isEnabled() && OakTableStructure.known(at) && OakTableStructure.table(CraftEngineBlocks.getCustomBlockState(at.getBlock())))
                level.getChunkSource().blockChanged(front);
        }, 2);
    }

    @Override public void close() {
        if (!transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))
            throw new IllegalStateException("Oak Table piston hook reset rejected");
    }

    public static final class Retraction {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.Argument(0) Object state, @Advice.Argument(1) Object level,
                                @Advice.Argument(2) Object pos, @Advice.Argument(3) int event, @Advice.Return boolean success) {
            // Native event 1 may pull, event 2 already skips search, and event 0 is extension.
            if (!success || event != 1) return;
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");
            if (plugin != null && plugin.isEnabled() && plugin instanceof Function lookup
                    && lookup.apply("ictOakTablePiston") instanceof Consumer callback)
                callback.accept(new Object[]{state, level, pos});
        }
    }
}
