package net.kaleidoscope.lib.item.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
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
 * Multi-version (1.21.1-26.3) native ByteBuddy hooks & collision helpers for boot walker enchantments.
 */
public final class WalkerCompat implements AutoCloseable {
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookKey { }

    private static final MethodHandle COLLIDE = bindCollide();

    private final String hookKey;
    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private boolean closed;

    private static MethodHandle bindCollide() {
        try {
            Method nativeCollide = Entity.class.getDeclaredMethod("collideWithShapes", Vec3.class, AABB.class, List.class);
            nativeCollide.setAccessible(true);
            return MethodHandles.lookup().unreflect(nativeCollide);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    public WalkerCompat(String hookKey, boolean lava, BiFunction<Object, Object, Object> callback) {
        this.hookKey = hookKey;
        try {
            Entity.class.getDeclaredMethod("collide", Vec3.class);
            net.minecraft.world.entity.LivingEntity.class.getDeclaredMethod(lava ? "tick" : "jumpFromGround");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native walker hook signatures changed", error);
        }
        this.serverLoader = Entity.class.getClassLoader();
        NativeHookInstaller.bind(this.serverLoader, hookKey, callback);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        Set<String> targets = Set.of("net.minecraft.world.entity.Entity", "net.minecraft.world.entity.LivingEntity");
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
                    if (type.getName().endsWith(".Entity")) {
                        return builder.visit(Advice.withCustomMapping().bind(HookKey.class, hookKey)
                                .to(Collision.class).on(named("collide").and(takesArguments(1))));
                    }
                    if (lava) {
                        return builder.visit(Advice.withCustomMapping().bind(HookKey.class, hookKey)
                                .to(Tick.class).on(named("tick").and(takesArguments(0))));
                    }
                    return builder.visit(Advice.withCustomMapping().bind(HookKey.class, hookKey)
                            .to(Jump.class).on(named("jumpFromGround").and(takesArguments(0))));
                })
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.containsAll(targets)) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, hookKey);
            throw new IllegalStateException("Native walker hooks not installed", failure.get());
        }
    }

    public static UUID entityUuid(Object nativeActor) {
        return ((Entity) nativeActor).getUUID();
    }

    public static double movementY(Object vec3) {
        return ((Vec3) vec3).y;
    }

    public static Object withY(Object vec3, double y) {
        Vec3 movement = (Vec3) vec3;
        return new Vec3(movement.x, y, movement.z);
    }

    public static void setOnGround(Object nativeActor, boolean onGround) {
        ((Entity) nativeActor).setOnGround(onGround);
    }

    public static Object collideWithBlock(Object nativeActor, Object vec3, int bx, int by, int bz) {
        try {
            Entity entity = (Entity) nativeActor;
            VoxelShape cube = Shapes.block().move(bx, by, bz);
            return COLLIDE.invoke((Vec3) vec3, entity.getBoundingBox(), List.of(cube));
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot compute walker block collision", error);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbind(this.serverLoader, this.hookKey);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native walker hooks reset rejected");
        }
    }

    public static final class Collision {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookKey String hookKey,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) {
            Object callback = NativeHookRegistry.get(hookKey);
            if (callback instanceof BiFunction function) {
                Object changed = function.apply(actor, result);
                if (changed != null) {
                    result = changed;
                }
            }
        }
    }

    public static final class Tick {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookKey String hookKey) {
            Object callback = NativeHookRegistry.get(hookKey);
            if (callback instanceof BiFunction function) {
                function.apply(actor, "tick");
            }
        }
    }

    public static final class Jump {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @HookKey String hookKey) {
            Object callback = NativeHookRegistry.get(hookKey);
            if (callback instanceof BiFunction function) {
                return Boolean.TRUE.equals(function.apply(actor, "jump"));
            }
            return false;
        }
    }
}
