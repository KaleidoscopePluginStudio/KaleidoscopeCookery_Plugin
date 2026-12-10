package ict.minesunshineone.kaleidoscope.effect;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Shared native hook; status changes write metadata once, without particle tasks or viewer scans. */
public final class NativeEffectParticles implements AutoCloseable {
    static final String TARGET = net.minecraft.world.entity.LivingEntity.class.getName();
    static final String BRIDGE = EffectParticleBridge.class.getName();

    private record Actor(LivingEntity entity, Object nativeEntity, UUID id) { }

    private final UUID owner = UUID.randomUUID();
    private final Plugin plugin;
    private final Method update;
    private final Method remove;
    private final Method discard;
    private final Method disable;
    private final Method unregister;
    private final ConcurrentMap<UUID, Actor> actors = new ConcurrentHashMap<>();
    private final Map<Integer, ColorParticleOption> colors = new ConcurrentHashMap<>();
    private final AtomicBoolean reported = new AtomicBoolean();
    private volatile boolean closed;

    public NativeEffectParticles(Plugin plugin) {
        this.plugin = plugin;
        try {
            Class<?> living = net.minecraft.world.entity.LivingEntity.class;
            if (living.getDeclaredMethod("updateSynchronizedMobEffectParticles").getReturnType() != void.class
                    || living.getDeclaredMethod("removeEffectParticles").getReturnType() != void.class) {
                throw new IllegalStateException("Native particle update signatures changed");
            }
            Field particleField = living.getDeclaredField("DATA_EFFECT_PARTICLES");
            particleField.setAccessible(true);
            Field ambientField = living.getDeclaredField("DATA_EFFECT_AMBIENCE_ID");
            ambientField.setAccessible(true);
            ClassLoader loader = living.getClassLoader();
            Class<?> bridge;
            try {
                bridge = Class.forName(BRIDGE, false, loader);
            } catch (ClassNotFoundException absent) {
                var locator = BridgeBytecode.locator(this.getClass().getClassLoader());
                var projection = new ByteBuddy().redefine(TypePool.Default.of(locator).describe(EffectParticleProjection.class.getName()).resolve(), locator).make();
                bridge = new ByteBuddy().redefine(TypePool.Default.of(locator).describe(BRIDGE).resolve(), locator).make().include(projection).load(loader, ClassLoadingStrategy.Default.INJECTION).getLoaded();
            }
            bridge.getMethod("configure", Method.class, Method.class, Method.class, Object.class, Object.class)
                    .invoke(null, Entity.class.getMethod("getEntityData"),
                            SynchedEntityData.class.getMethod("get", EntityDataAccessor.class),
                            SynchedEntityData.class.getMethod("set", EntityDataAccessor.class, Object.class),
                            particleField.get(null), ambientField.get(null));
            this.update = bridge.getMethod("update", UUID.class, Object.class, UUID.class, List.class);
            this.remove = bridge.getMethod("remove", UUID.class, Object.class, UUID.class);
            this.discard = bridge.getMethod("discard", UUID.class, Object.class, UUID.class);
            this.disable = bridge.getMethod("disable", UUID.class);
            this.unregister = bridge.getMethod("unregister", UUID.class);
            bridge.getMethod("register", UUID.class, Supplier.class).invoke(null, this.owner, (Supplier<AutoCloseable>) Control::new);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind native status particles", error);
        }
    }

    public void update(LivingEntity entity, List<Integer> rgb) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(entity)) {
            return;
        }
        if (rgb.isEmpty()) {
            this.remove(entity);
            return;
        }
        try {
            List<Object> values = new ArrayList<>(rgb.size());
            for (int color : rgb) {
                if (color < 0 || color > 0xFFFFFF) {
                    throw new IllegalArgumentException("Invalid status RGB");
                }
                ColorParticleOption value = this.colors.computeIfAbsent(color,
                        c -> ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF000000 | c));
                values.add(value);
            }
            Actor actor = new Actor(entity, CraftEntityProxy.INSTANCE.getEntity(entity), entity.getUniqueId());
            synchronized (this.actors) {
                if (this.closed) {
                    return;
                }
                this.actors.put(actor.id, actor);
            }
            this.update.invoke(null, this.owner, actor.nativeEntity, actor.id, values);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            this.report(error);
        }
    }

    public void remove(LivingEntity entity) {
        Actor actor = this.actors.get(entity.getUniqueId());
        if (actor != null && actor.entity == entity && this.actors.remove(actor.id, actor)) {
            this.retire(actor);
        }
    }

    private void retire(Actor actor) {
        try {
            if (Bukkit.isOwnedByCurrentRegion(actor.entity) && actor.entity.isValid()
                    && CraftEntityProxy.INSTANCE.getEntity(actor.entity) == actor.nativeEntity) {
                this.remove.invoke(null, this.owner, actor.nativeEntity, actor.id);
            } else {
                this.discard.invoke(null, this.owner, actor.nativeEntity, actor.id);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            this.report(error);
        }
    }

    private void report(Throwable error) {
        if (this.reported.compareAndSet(false, true)) {
            this.plugin.getLogger().log(java.util.logging.Level.SEVERE, "Custom effect particle projection failed", error);
        }
    }

    @Override
    public void close() {
        List<Actor> retiring;
        synchronized (this.actors) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            retiring = List.copyOf(this.actors.values());
        }
        try {
            this.disable.invoke(null, this.owner);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            this.report(error);
        }
        Plugin scheduler = Bukkit.getPluginManager().getPlugin("CraftEngine");
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        for (Actor actor : retiring) {
            CompletableFuture<Void> done = new CompletableFuture<>();
            pending.add(done);
            Runnable cleanup = () -> {
                try {
                    this.retire(actor);
                } finally {
                    this.actors.remove(actor.id, actor);
                    done.complete(null);
                }
            };
            Runnable retired = () -> {
                try {
                    this.discard.invoke(null, this.owner, actor.nativeEntity, actor.id);
                } catch (ReflectiveOperationException error) {
                    this.report(error);
                } finally {
                    this.actors.remove(actor.id, actor);
                    done.complete(null);
                }
            };
            try {
                if (Bukkit.isOwnedByCurrentRegion(actor.entity)) {
                    cleanup.run();
                } else if (scheduler != null && scheduler.isEnabled()) {
                    if (actor.entity.getScheduler().run(scheduler, task -> cleanup.run(), retired) == null) {
                        retired.run();
                    }
                } else if (!((CraftEntity) actor.entity).taskScheduler.schedule(ignored -> cleanup.run(), ignored -> retired.run(), 1L)) {
                    retired.run();
                }
            } catch (RuntimeException error) {
                retired.run();
                this.report(error);
            }
        }
        CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).whenComplete((ignored, error) -> {
            this.colors.clear();
            try {
                this.unregister.invoke(null, this.owner);
            } catch (ReflectiveOperationException failure) {
                this.report(failure);
            }
        });
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder.visit(Advice.to(Updated.class).on(named("updateSynchronizedMobEffectParticles").or(named("removeEffectParticles")).and(takesArguments(0))));
    }

    public static final class Updated {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object actor, @Advice.FieldValue("uuid") UUID id, @Advice.Origin("#m") String method) {
            EffectParticleBridge.refresh(actor, id, method.equals("updateSynchronizedMobEffectParticles"));
        }
    }

    private static final class Control implements AutoCloseable {
        final Instrumentation instrumentation;
        final ResettableClassFileTransformer transformer;

        Control() {
            Instrumentation agent;
            try {
                agent = ByteBuddyAgent.getInstrumentation();
            } catch (IllegalStateException absent) {
                agent = ByteBuddyAgent.install();
            }
            this.instrumentation = agent;
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicInteger changed = new AtomicInteger();
            this.transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION).with(new AgentBuilder.Listener.Adapter() {
                @Override
                public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                    if (name.equals(TARGET)) {
                        failure.compareAndSet(null, error);
                    }
                }

                @Override
                public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                    if (type.getName().equals(TARGET)) {
                        changed.incrementAndGet();
                    }
                }
            }).type(named(TARGET)).transform((builder, type, loader, module, domain) -> visitor(builder)).installOn(this.instrumentation);
            if (failure.get() != null || changed.get() != 1) {
                this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
                throw new IllegalStateException("Native status particle hook incomplete", failure.get());
            }
        }

        @Override
        public void close() {
            if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Cannot restore native status particle methods");
            }
        }
    }
}
