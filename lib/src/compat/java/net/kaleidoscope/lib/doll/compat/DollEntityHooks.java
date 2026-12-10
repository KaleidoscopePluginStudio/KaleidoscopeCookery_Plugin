package net.kaleidoscope.lib.doll.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Interaction;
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
 * Multi-version (1.21.1-26.3) native ByteBuddy hooks for entity dolls, dispatching through a
 * single shared transformer and {@link NativeHookRegistry} across all doll-owning addons.
 */
public final class DollEntityHooks implements AutoCloseable {
    public static final String KEY_TICK = "kaleidoscope:doll:shared:tick";
    public static final String KEY_OWNS = "kaleidoscope:doll:shared:owns";
    public static final String KEY_POSE = "kaleidoscope:doll:shared:pose";
    public static final String KEY_ATTACHMENT = "kaleidoscope:doll:shared:attachment";
    public static final String KEY_HURT = "kaleidoscope:doll:shared:hurt";
    public static final String KEY_PICK = "kaleidoscope:doll:shared:pick";

    private record Entry(
            String prefix,
            Consumer<Object> tick,
            Predicate<Object> owns,
            Consumer<Object> pose,
            Function<Object, Object> attachment,
            BiFunction<Object, Object[], Boolean> hurt,
            Function<Object, Object> pick) { }

    private static final Object SHARED_LOCK = new Object();
    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();

    private static final Consumer<Object> TICK_DISPATCH = actor -> {
        for (Entry entry : ENTRIES) {
            entry.tick().accept(actor);
        }
    };
    private static final Predicate<Object> OWNS_DISPATCH = actor -> {
        for (Entry entry : ENTRIES) {
            if (entry.owns().test(actor)) {
                return true;
            }
        }
        return false;
    };
    private static final Consumer<Object> POSE_DISPATCH = actor -> {
        for (Entry entry : ENTRIES) {
            entry.pose().accept(actor);
        }
    };
    private static final Function<Object, Object> ATTACHMENT_DISPATCH = actor -> {
        for (Entry entry : ENTRIES) {
            Object value = entry.attachment().apply(actor);
            if (value != null) {
                return value;
            }
        }
        return null;
    };
    private static final BiFunction<Object, Object[], Boolean> HURT_DISPATCH = (actor, args) -> {
        for (Entry entry : ENTRIES) {
            Boolean value = entry.hurt().apply(actor, args);
            if (value != null) {
                return value;
            }
        }
        return null;
    };
    private static final Function<Object, Object> PICK_DISPATCH = actor -> {
        for (Entry entry : ENTRIES) {
            Object value = entry.pick().apply(actor);
            if (value != null) {
                return value;
            }
        }
        return null;
    };

    private static ClassLoader sharedServerLoader;
    private static Instrumentation sharedAgent;
    private static ResettableClassFileTransformer sharedTransformer;

    private final Entry entry;
    private boolean closed;

    public DollEntityHooks(
            String prefix,
            Consumer<Object> tickCallback,
            Predicate<Object> ownsCallback,
            Consumer<Object> poseCallback,
            Function<Object, Object> attachmentCallback,
            BiFunction<Object, Object[], Boolean> hurtCallback,
            Function<Object, Object> pickCallback) {
        this.entry = new Entry(prefix, tickCallback, ownsCallback, poseCallback, attachmentCallback, hurtCallback, pickCallback);
        synchronized (SHARED_LOCK) {
            ENTRIES.add(this.entry);
            if (sharedTransformer == null) {
                try {
                    installSharedLocked();
                } catch (RuntimeException | Error error) {
                    ENTRIES.remove(this.entry);
                    throw error;
                }
            }
        }
    }

    private static void installSharedLocked() {
        Class<?> entityClass;
        try {
            entityClass = Class.forName("net.minecraft.world.entity.Entity");
            entityClass.getDeclaredMethod("getPickResult");
            Interaction.class.getDeclaredMethod("tick");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native entity-doll signatures unavailable", error);
        }
        boolean hasMoonriseCollide = hasDeclaredMethod(entityClass, "moonrise$isHardColliding");
        boolean modernHurt = VersionHelper.isOrAbove1_21_2;
        ClassLoader loader = entityClass.getClassLoader();
        bindShared(loader);
        Instrumentation agent = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        Set<String> targets = Set.of("net.minecraft.world.entity.Entity", "net.minecraft.world.entity.Interaction");
        ResettableClassFileTransformer transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader classLoader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader classLoader, JavaModule module,
                                                 boolean loaded, DynamicType dynamic) {
                        applied.add(type.getName());
                    }
                })
                .type(namedOneOf(targets.toArray(String[]::new)))
                .transform((builder, type, classLoader, module, domain) -> {
                    if (type.getName().endsWith(".Interaction")) {
                        DynamicType.Builder<?> out = builder
                                .visit(Advice.to(Tick.class).on(named("tick").and(takesArguments(0))))
                                .visit(Advice.to(Positive.class).on(named("canBeHitByProjectile").and(takesArguments(0))))
                                .visit(Advice.to(IgnoreTriggers.class).on(named("isIgnoringBlockTriggers").and(takesArguments(0))))
                                .visit(Advice.to(Movement.class).on(named("getPistonPushReaction").and(takesArguments(0))))
                                .visit(Advice.to(Attack.class).on(named("skipAttackInteraction").and(takesArguments(1))));
                        if (modernHurt) {
                            out = out.visit(Advice.to(HurtModern.class).on(named("hurtServer").and(takesArguments(3))));
                        } else {
                            out = out.visit(Advice.to(HurtLegacy.class).on(named("hurt").and(takesArguments(2))));
                        }
                        return out;
                    }
                    DynamicType.Builder<?> out = builder;
                    if (hasMoonriseCollide) {
                        out = out.visit(Advice.to(Positive.class)
                                .on(named("moonrise$isHardColliding").or(named("canBeCollidedWith"))));
                    } else {
                        out = out.visit(Advice.to(Positive.class).on(named("canBeCollidedWith")));
                    }
                    return out
                            .visit(Advice.to(Movement.class).on(named("getMovementEmission").and(takesArguments(0))))
                            .visit(Advice.to(Tick.class).on(named("inactiveTick").and(takesArguments(0))))
                            .visit(Advice.to(Ride.class).on(named("rideTick").and(takesArguments(0))))
                            .visit(Advice.to(Attachment.class).on(named("getPassengerAttachmentPoint").and(takesArguments(3))))
                            .visit(Advice.to(Pick.class).on(named("getPickResult").and(takesArguments(0))));
                })
                .installOn(agent);
        if (failure.get() != null || !applied.containsAll(targets)) {
            transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            unbindShared(loader);
            throw new IllegalStateException("Native entity-doll hooks not installed", failure.get());
        }
        sharedServerLoader = loader;
        sharedAgent = agent;
        sharedTransformer = transformer;
    }

    private static boolean hasDeclaredMethod(Class<?> type, String name) {
        for (Method method : type.getDeclaredMethods()) {
            if (name.equals(method.getName())) {
                return true;
            }
        }
        return false;
    }

    private static void bindShared(ClassLoader loader) {
        NativeHookInstaller.bind(loader, KEY_TICK, TICK_DISPATCH);
        NativeHookInstaller.bind(loader, KEY_OWNS, OWNS_DISPATCH);
        NativeHookInstaller.bind(loader, KEY_POSE, POSE_DISPATCH);
        NativeHookInstaller.bind(loader, KEY_ATTACHMENT, ATTACHMENT_DISPATCH);
        NativeHookInstaller.bind(loader, KEY_HURT, HURT_DISPATCH);
        NativeHookInstaller.bind(loader, KEY_PICK, PICK_DISPATCH);
    }

    private static void unbindShared(ClassLoader loader) {
        NativeHookInstaller.unbind(loader, KEY_TICK, TICK_DISPATCH);
        NativeHookInstaller.unbind(loader, KEY_OWNS, OWNS_DISPATCH);
        NativeHookInstaller.unbind(loader, KEY_POSE, POSE_DISPATCH);
        NativeHookInstaller.unbind(loader, KEY_ATTACHMENT, ATTACHMENT_DISPATCH);
        NativeHookInstaller.unbind(loader, KEY_HURT, HURT_DISPATCH);
        NativeHookInstaller.unbind(loader, KEY_PICK, PICK_DISPATCH);
    }

    @Override
    public void close() {
        synchronized (SHARED_LOCK) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            ENTRIES.remove(this.entry);
            if (ENTRIES.isEmpty() && sharedTransformer != null) {
                ClassLoader loader = sharedServerLoader;
                Instrumentation agent = sharedAgent;
                ResettableClassFileTransformer transformer = sharedTransformer;
                sharedServerLoader = null;
                sharedAgent = null;
                sharedTransformer = null;
                unbindShared(loader);
                if (!transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                    throw new IllegalStateException("Native entity-doll hook reset rejected");
                }
            }
        }
    }

    public static final class Tick {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor) {
            if (!(actor instanceof Interaction)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_TICK);
            if (callback instanceof Consumer tick) {
                tick.accept(actor);
            }
        }
    }

    public static final class Positive {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor,
                                @Advice.Return(readOnly = false) boolean value) {
            if (value || !(actor instanceof Interaction)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_OWNS);
            if (callback instanceof Predicate owns && owns.test(actor)) {
                value = true;
            }
        }
    }

    public static final class IgnoreTriggers {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor,
                                @Advice.Return(readOnly = false) boolean value) {
            if (!value) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_OWNS);
            if (callback instanceof Predicate owns && owns.test(actor)) {
                value = false;
            }
        }
    }

    public static final class Attack {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor) {
            Object callback = NativeHookRegistry.get(KEY_OWNS);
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
                                    @Advice.Argument(2) float amount) {
            Object callback = NativeHookRegistry.get(KEY_HURT);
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
                                    @Advice.Argument(1) float amount) {
            Object callback = NativeHookRegistry.get(KEY_HURT);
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
        public static void exit(@Advice.This Object actor,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            if (!(actor instanceof Interaction)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_PICK);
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
        public static void exit(@Advice.This Object actor,
                                @Advice.Origin("#m") String method,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            if (!(actor instanceof Interaction)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_OWNS);
            if (callback instanceof Predicate owns && owns.test(actor)) {
                value = Enum.valueOf(((Enum) value).getDeclaringClass(),
                        "getMovementEmission".equals(method) ? "NONE" : "NORMAL");
            }
        }
    }

    public static final class Ride {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor) {
            if (!(actor instanceof Interaction)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_POSE);
            if (callback instanceof Consumer update) {
                update.accept(actor);
            }
        }
    }

    public static final class Attachment {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object value) {
            if (!(actor instanceof Interaction)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_ATTACHMENT);
            if (callback instanceof Function attachment) {
                Object pos = attachment.apply(actor);
                if (pos != null) {
                    value = pos;
                }
            }
        }
    }
}
