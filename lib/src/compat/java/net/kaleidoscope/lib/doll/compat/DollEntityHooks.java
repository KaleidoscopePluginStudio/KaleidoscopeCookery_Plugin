package net.kaleidoscope.lib.doll.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native ByteBuddy hooks for entity dolls, dispatching through
 * {@link NativeHookRegistry} (handles hurtServer >=1.21.2 vs hurt 1.21.1, optional moonrise$isHardColliding,
 * and 0- or 1-arg canBeCollidedWith).
 */
public final class DollEntityHooks implements AutoCloseable {
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookPrefix { }

    private final String prefix;
    private final ClassLoader serverLoader;
    private final Instrumentation agent;
    private final ResettableClassFileTransformer transformer;
    private boolean closed;

    public DollEntityHooks(
            String prefix,
            Consumer<Object> tickCallback,
            Predicate<Object> ownsCallback,
            Consumer<Object> poseCallback,
            Function<Object, Object> attachmentCallback,
            BiFunction<Object, Object[], Boolean> hurtCallback,
            Function<Object, Object> pickCallback) {
        this.prefix = prefix;
        Class<?> entityClass;
        try {
            entityClass = Class.forName("net.minecraft.world.entity.Entity");
            entityClass.getDeclaredMethod("getPickResult");
            Class.forName("net.minecraft.world.entity.Interaction").getDeclaredMethod("tick");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native entity-doll signatures unavailable", error);
        }
        boolean hasMoonriseCollide = hasDeclaredMethod(entityClass, "moonrise$isHardColliding");
        boolean modernHurt = VersionHelper.isOrAbove1_21_2;
        this.serverLoader = entityClass.getClassLoader();
        NativeHookInstaller.bind(this.serverLoader, prefix + ":tick", tickCallback);
        NativeHookInstaller.bind(this.serverLoader, prefix + ":owns", ownsCallback);
        NativeHookInstaller.bind(this.serverLoader, prefix + ":pose", poseCallback);
        NativeHookInstaller.bind(this.serverLoader, prefix + ":attachment", attachmentCallback);
        NativeHookInstaller.bind(this.serverLoader, prefix + ":hurt", hurtCallback);
        NativeHookInstaller.bind(this.serverLoader, prefix + ":pick", pickCallback);
        this.agent = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        Set<String> targets = Set.of("net.minecraft.world.entity.Entity", "net.minecraft.world.entity.Interaction");
        this.transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                 boolean loaded, DynamicType dynamic) {
                        applied.add(type.getName());
                    }
                })
                .type(namedOneOf(targets.toArray(String[]::new)))
                .transform((builder, type, loader, module, domain) -> {
                    if (type.getName().endsWith(".Interaction")) {
                        DynamicType.Builder<?> out = builder
                                .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Tick.class)
                                        .on(named("tick").and(takesArguments(0))))
                                .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Positive.class)
                                        .on(named("canBeHitByProjectile").and(takesArguments(0))))
                                .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(IgnoreTriggers.class)
                                        .on(named("isIgnoringBlockTriggers").and(takesArguments(0))))
                                .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Movement.class)
                                        .on(named("getPistonPushReaction").and(takesArguments(0))))
                                .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Attack.class)
                                        .on(named("skipAttackInteraction").and(takesArguments(1))));
                        if (modernHurt) {
                            out = out.visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(HurtModern.class)
                                    .on(named("hurtServer").and(takesArguments(3))));
                        } else {
                            out = out.visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(HurtLegacy.class)
                                    .on(named("hurt").and(takesArguments(2))));
                        }
                        return out;
                    }
                    DynamicType.Builder<?> out = builder;
                    if (hasMoonriseCollide) {
                        out = out.visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Positive.class)
                                .on(named("moonrise$isHardColliding").or(named("canBeCollidedWith"))));
                    } else {
                        out = out.visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Positive.class)
                                .on(named("canBeCollidedWith")));
                    }
                    return out
                            .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Movement.class)
                                    .on(named("getMovementEmission").and(takesArguments(0))))
                            .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Tick.class)
                                    .on(named("inactiveTick").and(takesArguments(0))))
                            .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Ride.class)
                                    .on(named("rideTick").and(takesArguments(0))))
                            .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Attachment.class)
                                    .on(named("getPassengerAttachmentPoint").and(takesArguments(3))))
                            .visit(Advice.withCustomMapping().bind(HookPrefix.class, prefix).to(Pick.class)
                                    .on(named("getPickResult").and(takesArguments(0))));
                })
                .installOn(this.agent);
        if (failure.get() != null || !applied.containsAll(targets)) {
            this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            unbindAll();
            throw new IllegalStateException("Native entity-doll hooks not installed", failure.get());
        }
    }

    private static boolean hasDeclaredMethod(Class<?> type, String name) {
        for (Method method : type.getDeclaredMethods()) {
            if (name.equals(method.getName())) {
                return true;
            }
        }
        return false;
    }

    private void unbindAll() {
        NativeHookInstaller.unbind(this.serverLoader, this.prefix + ":tick");
        NativeHookInstaller.unbind(this.serverLoader, this.prefix + ":owns");
        NativeHookInstaller.unbind(this.serverLoader, this.prefix + ":pose");
        NativeHookInstaller.unbind(this.serverLoader, this.prefix + ":attachment");
        NativeHookInstaller.unbind(this.serverLoader, this.prefix + ":hurt");
        NativeHookInstaller.unbind(this.serverLoader, this.prefix + ":pick");
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        unbindAll();
        if (!this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native entity-doll hook reset rejected");
        }
    }

    public static final class Tick {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix) {
            if (!"net.minecraft.world.entity.Interaction".equals(actor.getClass().getName())) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":tick");
            if (callback instanceof Consumer tick) {
                tick.accept(actor);
            }
        }
    }

    public static final class Positive {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix,
                                @Advice.Return(readOnly = false) boolean value) {
            if (value || !"net.minecraft.world.entity.Interaction".equals(actor.getClass().getName())) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":owns");
            if (callback instanceof Predicate owns && owns.test(actor)) {
                value = true;
            }
        }
    }

    public static final class IgnoreTriggers {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix,
                                @Advice.Return(readOnly = false) boolean value) {
            if (!value) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":owns");
            if (callback instanceof Predicate owns && owns.test(actor)) {
                value = false;
            }
        }
    }

    public static final class Attack {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @HookPrefix String prefix) {
            Object callback = NativeHookRegistry.get(prefix + ":owns");
            return callback instanceof Predicate owns && owns.test(actor);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean ours, @Advice.Return(readOnly = false) boolean value) {
            if (ours) {
                value = true;
            }
        }
    }

    public static final class HurtModern {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.This Object actor, @Advice.Argument(1) Object source,
                                    @Advice.Argument(2) float amount, @HookPrefix String prefix) {
            Object callback = NativeHookRegistry.get(prefix + ":hurt");
            if (callback instanceof BiFunction hurt) {
                return (Boolean) hurt.apply(actor, new Object[] {source, amount});
            }
            return null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean ours, @Advice.Return(readOnly = false) boolean value) {
            if (ours != null) {
                value = ours;
            }
        }
    }

    public static final class HurtLegacy {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.This Object actor, @Advice.Argument(0) Object source,
                                    @Advice.Argument(1) float amount, @HookPrefix String prefix) {
            Object callback = NativeHookRegistry.get(prefix + ":hurt");
            if (callback instanceof BiFunction hurt) {
                return (Boolean) hurt.apply(actor, new Object[] {source, amount});
            }
            return null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean ours, @Advice.Return(readOnly = false) boolean value) {
            if (ours != null) {
                value = ours;
            }
        }
    }

    public static final class Pick {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            if (!"net.minecraft.world.entity.Interaction".equals(actor.getClass().getName())) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":pick");
            if (callback instanceof Function pick) {
                Object item = pick.apply(actor);
                if (item != null) {
                    value = item;
                }
            }
        }
    }

    public static final class Movement {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix,
                                @Advice.Origin("#m") String method,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            if (!"net.minecraft.world.entity.Interaction".equals(actor.getClass().getName())) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":owns");
            if (callback instanceof Predicate owns && owns.test(actor)) {
                value = Enum.valueOf(((Enum) value).getDeclaringClass(),
                        "getMovementEmission".equals(method) ? "NONE" : "NORMAL");
            }
        }
    }

    public static final class Ride {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix) {
            if (!"net.minecraft.world.entity.Interaction".equals(actor.getClass().getName())) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":pose");
            if (callback instanceof Consumer update) {
                update.accept(actor);
            }
        }
    }

    public static final class Attachment {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookPrefix String prefix,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            if (!"net.minecraft.world.entity.Interaction".equals(actor.getClass().getName())) {
                return;
            }
            Object callback = NativeHookRegistry.get(prefix + ":attachment");
            if (callback instanceof Function attachment) {
                Object pos = attachment.apply(actor);
                if (pos != null) {
                    value = pos;
                }
            }
        }
    }
}
