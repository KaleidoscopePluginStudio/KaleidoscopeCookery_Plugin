package ict.minesunshineone.cookery.entity.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) Villager wantsToPickUp hook (probes npc.villager.Villager vs npc.Villager & 1/2 args). */
public final class VillagerWantedHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:villager_wanted";
    private static final Set<Key> WANTED = Set.of(
            "tomato", "tomato_seed", "red_chili", "green_chili", "chili_seed", "lettuce", "lettuce_seed")
            .stream().map(id -> Key.of("kaleidoscopecookery:" + id)).collect(Collectors.toUnmodifiableSet());

    private final ClassLoader serverLoader;
    private final Predicate<Object> callback;
    private final Instrumentation agent;
    private final ResettableClassFileTransformer transformer;

    public VillagerWantedHooks() {
        Class<?> villagerClass = resolveVillagerClass();
        this.serverLoader = villagerClass.getClassLoader();
        this.callback = VillagerWantedHooks::wanted;
        Method targetMethod = resolveWantsToPickUp(villagerClass);
        int argCount = targetMethod.getParameterCount();
        Class<?> adviceClass = argCount == 2 ? WantedTwoArg.class : WantedOneArg.class;
        NativeHookInstaller.bind(this.serverLoader, HOOK_KEY, this.callback);
        this.agent = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean applied = new AtomicBoolean();
        String targetName = villagerClass.getName();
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
                }).type(named(targetName)).transform((builder, type, loader, module, domain) ->
                        builder.visit(Advice.to(adviceClass).on(named("wantsToPickUp").and(takesArguments(argCount)))))
                .installOn(this.agent);
        if (failure.get() != null || !applied.get()) {
            NativeHookInstaller.unbind(this.serverLoader, HOOK_KEY, this.callback);
            this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Villager source pickup hook failed", failure.get());
        }
    }

    private static Class<?> resolveVillagerClass() {
        for (String name : new String[]{
                "net.minecraft.world.entity.npc.villager.Villager",
                "net.minecraft.world.entity.npc.Villager"}) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException ignored) {
                // try next
            }
        }
        throw new IllegalStateException("Cannot resolve NMS Villager class");
    }

    private static Method resolveWantsToPickUp(Class<?> villagerClass) {
        try {
            return villagerClass.getDeclaredMethod("wantsToPickUp", ServerLevel.class, ItemStack.class);
        } catch (NoSuchMethodException legacyOneArg) {
            try {
                return villagerClass.getDeclaredMethod("wantsToPickUp", ItemStack.class);
            } catch (NoSuchMethodException error) {
                throw new IllegalStateException("Villager pickup native signature changed", error);
            }
        }
    }

    public static boolean wanted(Object stack) {
        return stack != null && WANTED.contains(ItemStackUtils.wrap(ItemStackUtils.asCraftMirror(stack)).id());
    }

    @Override
    public void close() {
        NativeHookInstaller.unbind(this.serverLoader, HOOK_KEY, this.callback);
        if (!this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Villager pickup hook reset rejected");
        }
    }

    public static final class WantedTwoArg {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.Argument(1) Object stack) {
            Object callback = NativeHookRegistry.get(HOOK_KEY);
            return callback instanceof Predicate predicate && predicate.test(stack);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean wanted, @Advice.Return(readOnly = false) boolean result) {
            if (wanted) {
                result = true;
            }
        }
    }

    public static final class WantedOneArg {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.Argument(0) Object stack) {
            Object callback = NativeHookRegistry.get(HOOK_KEY);
            return callback instanceof Predicate predicate && predicate.test(stack);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean wanted, @Advice.Return(readOnly = false) boolean result) {
            if (wanted) {
                result = true;
            }
        }
    }
}
