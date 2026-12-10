package ict.minesunshineone.cookery.effect.compat;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.ClassFileVersion;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.MemberSubstitution;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.FieldManifestation;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.Ownership;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.Visibility;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.MethodCall;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isDeclaredBy;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Only real dropResources calls are redirected; probes ItemInstance (26.3+) vs ItemStack (1.21.1-26.2) dynamically. */
public final class InstantSmeltingHooks implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field callback;
    private final Function<Object[], List<?>> handler;

    public InstantSmeltingHooks(Function<Object[], List<?>> handler) {
        this.handler = handler;
        try {
            Method dropResources = resolveDropResources();
            Method original = resolveGetDrops();
            String name = "net.minecraft.world.level.block.KitchenSmeltingDrops";
            Class<?> bridge;
            try {
                bridge = Class.forName(name, false, Block.class.getClassLoader());
            } catch (ClassNotFoundException absent) {
                bridge = new ByteBuddy(ClassFileVersion.JAVA_V21).subclass(Object.class).name(name)
                        .defineField("callback", Function.class, Visibility.PUBLIC, Ownership.STATIC, FieldManifestation.VOLATILE)
                        .defineMethod("drops", List.class, Visibility.PUBLIC, Ownership.STATIC).withParameters(original.getParameterTypes())
                        .intercept(MethodCall.invoke(original).withAllArguments())
                        .visit(Advice.to(DropsAdvice.class).on(named("drops")))
                        .make().load(Block.class.getClassLoader(),
                                ClassLoadingStrategy.UsingLookup.of(MethodHandles.privateLookupIn(Block.class, MethodHandles.lookup())))
                        .getLoaded();
            }
            this.callback = bridge.getField("callback");
            this.callback.set(null, null);
            Method replacement = bridge.getMethod("drops", original.getParameterTypes());
            this.instrumentation = NativeHookInstaller.instrumentation();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicBoolean changed = new AtomicBoolean();
            String blockName = Block.class.getName();
            int dropArgCount = dropResources.getParameterCount();
            this.transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String type, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            if (type.equals(blockName)) {
                                failure.compareAndSet(null, error);
                            }
                        }

                        @Override
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                            if (type.getName().equals(blockName)) {
                                changed.set(true);
                            }
                        }
                    }).type(named(blockName)).transform((builder, type, loader, module, domain) -> builder.visit(MemberSubstitution.strict()
                            .method(named("getDrops").and(isDeclaredBy(Block.class)).and(takesArguments(original.getParameterTypes())))
                            .replaceWith(replacement).on(named("dropResources").and(takesArguments(dropArgCount)))))
                    .installOn(this.instrumentation);
            if (failure.get() != null || !changed.get()) {
                this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
                throw new IllegalStateException("Native non-player smelting hook incomplete", failure.get());
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind native non-player smelting drops", error);
        }
    }

    private static Method resolveDropResources() throws NoSuchMethodException {
        try {
            return Block.class.getDeclaredMethod("dropResources",
                    BlockState.class, Level.class, BlockPos.class, BlockEntity.class, Entity.class, ItemStack.class, boolean.class);
        } catch (NoSuchMethodException sixArgFallback) {
            return Block.class.getDeclaredMethod("dropResources",
                    BlockState.class, Level.class, BlockPos.class, BlockEntity.class, Entity.class, ItemStack.class);
        }
    }

    private static Method resolveGetDrops() throws NoSuchMethodException {
        try {
            Class<?> itemInstance = Class.forName("net.minecraft.world.item.ItemInstance");
            return Block.class.getDeclaredMethod("getDrops",
                    BlockState.class, ServerLevel.class, BlockPos.class, BlockEntity.class, Entity.class, itemInstance);
        } catch (ClassNotFoundException | NoSuchMethodException legacy) {
            return Block.class.getDeclaredMethod("getDrops",
                    BlockState.class, ServerLevel.class, BlockPos.class, BlockEntity.class, Entity.class, ItemStack.class);
        }
    }

    public void active(boolean active) {
        try {
            this.callback.set(null, active ? this.handler : null);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot update smelting fast path", error);
        }
    }

    @Override
    public void close() {
        this.active(false);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native smelting reset rejected");
        }
    }

    public static final class DropsAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.Argument(0) Object state, @Advice.Argument(1) Object level,
                                @Advice.Argument(2) Object pos, @Advice.Argument(4) Object actor,
                                @Advice.FieldValue("callback") Function callback,
                                @Advice.Return(readOnly = false) List drops) {
            if (callback != null && actor != null && !drops.isEmpty() && !(actor instanceof ServerPlayer)) {
                drops = (List) callback.apply(new Object[]{state, level, pos, actor, drops});
            }
        }
    }
}
