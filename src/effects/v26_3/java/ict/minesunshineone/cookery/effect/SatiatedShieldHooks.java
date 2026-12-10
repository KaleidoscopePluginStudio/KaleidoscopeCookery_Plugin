package ict.minesunshineone.cookery.effect;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** After Bukkit listeners, before native callers cache final damage and apply absorption. */
public final class SatiatedShieldHooks implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;

    public SatiatedShieldHooks() {
        try {
            LivingEntity.class.getDeclaredMethod("handleEntityDamage", DamageSource.class, float.class, float.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native satiated shield damage phase changed", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException unavailable) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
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
                }).type(named(LivingEntity.class.getName()))
                .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(DamageAdvice.class).on(named("handleEntityDamage").and(takesArguments(3)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.get()) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native satiated shield damage hook not installed", failure.get());
        }
    }

    @Override
    public void close() {
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native satiated shield reset rejected");
        }
    }

    public static final class DamageAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @Advice.Return EntityDamageEvent event) {
            if (event.isCancelled() || !(event.getEntity() instanceof Player)) {
                return;
            }
            Plugin plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");
            if (plugin == null || !plugin.isEnabled() || !(plugin instanceof Function getter)) {
                return;
            }
            Object callback = getter.apply("ictSatiatedShield");
            if (callback instanceof BiConsumer consumer) {
                consumer.accept(actor, event);
            }
        }
    }
}
