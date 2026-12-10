package ict.minesunshineone.cookery.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Source VillagerMixin changes willingness only; native inventory, pickup events and debit stay intact. */
public final class VillagerWantedHooks implements AutoCloseable {
    private static final String TARGET = "net.minecraft.world.entity.npc.villager.Villager";
    private static final Set<Key> WANTED = Set.of("tomato", "tomato_seed", "red_chili", "green_chili", "chili_seed", "lettuce", "lettuce_seed")
            .stream().map(id -> Key.of("kaleidoscopecookery:" + id)).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private final Instrumentation agent;
    private final ResettableClassFileTransformer transformer;

    public VillagerWantedHooks() {
        try { Villager.class.getDeclaredMethod("wantsToPickUp", ServerLevel.class, ItemStack.class); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Villager pickup native signature changed", error); }
        Instrumentation current;
        try { current = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException missing) { current = ByteBuddyAgent.install(); }
        agent = current;
        var failure = new AtomicReference<Throwable>(); var applied = new AtomicBoolean();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic) { applied.set(true); }
                }).type(named(TARGET)).transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(Wanted.class).on(named("wantsToPickUp").and(takesArguments(2)))))
                .installOn(agent);
        if (failure.get() != null || !applied.get()) {
            transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Villager source pickup hook failed", failure.get());
        }
    }

    public static boolean wanted(Object stack) {
        return WANTED.contains(ItemStackUtils.wrap(ItemStackUtils.asCraftMirror(stack)).id());
    }

    @Override public void close() {
        if (!transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Villager pickup hook reset rejected");
    }

    public static final class Wanted {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"}) public static boolean enter(@Advice.Argument(1) Object stack) {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");
            if (plugin == null || !plugin.isEnabled() || !(plugin instanceof Function getter)) return false;
            Object callback = getter.apply("ictVillagerWanted");
            return callback instanceof Predicate predicate && predicate.test(stack);
        }
        @Advice.OnMethodExit public static void exit(@Advice.Enter boolean wanted, @Advice.Return(readOnly = false) boolean result) {
            if (wanted) result = true;
        }
    }
}
