package ict.minesunshineone.cookery.effect;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

public final class TundraHooks implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public TundraHooks() {
        try {
            Entity.class.getDeclaredMethod("getBlockSpeedFactor");
            PowderSnowBlock.class.getDeclaredMethod("canEntityWalkOnPowderSnow", Entity.class);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Tundra native signatures changed", error); }
        Instrumentation agent;
        try { agent = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException unavailable) { agent = ByteBuddyAgent.install(); }
        instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>(); Set<String> applied = ConcurrentHashMap.newKeySet();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                          net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic) { applied.add(type.getName()); }
                }).type(namedOneOf("net.minecraft.world.entity.Entity", "net.minecraft.world.level.block.PowderSnowBlock"))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith(".Entity")
                        ? builder.visit(Advice.to(SpeedAdvice.class).on(named("getBlockSpeedFactor").and(takesArguments(0))))
                        : builder.visit(Advice.to(WalkAdvice.class).on(named("canEntityWalkOnPowderSnow").and(takesArguments(1)))))
                .installOn(instrumentation);
        if (failure.get() != null || applied.size() != 2) {
            transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native tundra effects not fully installed: " + applied, failure.get());
        }
    }
    @Override public void close() { if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Native tundra reset rejected"); }
    public static final class SpeedAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Float enter(@Advice.This Object actor) {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin instanceof java.util.function.Function getter ? getter.apply("ictTundra") : null;
            return callback instanceof BiFunction function ? (Float) function.apply(actor, "speed") : null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Float override, @Advice.Return(readOnly = false) float result) { if (override != null) result = override; }
    }
    public static final class WalkAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.Argument(0) Object actor) {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin instanceof java.util.function.Function getter ? getter.apply("ictTundra") : null;
            return callback instanceof BiFunction function ? (Boolean) function.apply(actor, "walk") : null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean override, @Advice.Return(readOnly = false) boolean result) { if (override != null) result = override; }
    }
}
