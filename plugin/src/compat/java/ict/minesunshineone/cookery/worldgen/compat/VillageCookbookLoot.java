package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import net.kaleidoscope.lib.hook.BridgeBytecode;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Binds the ordinary, single-pool kitchen table without changing its registry identity or native fill algorithm. */
public final class VillageCookbookLoot implements AutoCloseable {
    private static final String TABLE = "kaleidoscope_cookery:chest/village_chest";
    private static final Field RANDOM_SEQUENCE = field(LootTable.class, "randomSequence");
    private static final Field POOLS = field(LootTable.class, "pools");
    private static final Field TABLE_MODIFIER = field(LootTable.class, "modifier");
    private static final Field ENTRIES = field(LootPool.class, "entries");
    private static final Field POOL_MODIFIER = field(LootPool.class, "modifier");
    private static final Field ROW_CONDITION = field(LootPoolEntryContainer.class, "condition");

    private final Instrumentation agent;
    private final Field callback;
    private final ResettableClassFileTransformer transformer;
    private final VillageCookbookSelector selector;
    private boolean closed;

    private static Field field(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            if (!f.trySetAccessible()) {
                throw new IllegalStateException("Cannot access " + owner.getName() + "." + name);
            }
            return f;
        } catch (NoSuchFieldException error) {
            throw new IllegalStateException("Missing field " + owner.getName() + "." + name, error);
        }
    }

    /** The caller must bind the verified ordinary table and the matching original registry/recipe snapshot. */
    public VillageCookbookLoot(Instrumentation agent, Object ordinaryTable, VillageCookbookSelector selector) {
        this.agent = Objects.requireNonNull(agent);
        this.selector = Objects.requireNonNull(selector);
        Objects.requireNonNull(ordinaryTable);
        try {
            LootTable.class.getMethod("getRandomItemsRaw", LootContext.class, Consumer.class);
            requirePinnedShape(ordinaryTable);
            ClassLoader serverLoader = LootTable.class.getClassLoader();
            synchronized (serverLoader) {
                this.callback = link(serverLoader).getField("binding");
                if (this.callback.get(null) != null) {
                    throw new IllegalStateException("Village cookbook loot is already bound");
                }
                this.transformer = this.weave();
                this.callback.set(null, new Object[]{ordinaryTable, (BiFunction<Object, Consumer<Object>, Consumer<Object>>) this::receiver});
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind native village cookbook loot", error);
        }
    }

    private static void requirePinnedShape(Object compiledTable) throws IllegalAccessException {
        if (!(compiledTable instanceof LootTable lootTable)
                || compiledTable.getClass() != LootTable.class
                || lootTable.getParamSet() != LootContextParamSets.CHEST
                || !((Optional<?>) RANDOM_SEQUENCE.get(lootTable)).map(Object::toString).orElse("").equals(TABLE)
                || ((Optional<?>) TABLE_MODIFIER.get(lootTable)).isPresent()
                || !(POOLS.get(lootTable) instanceof List<?> list)
                || list.size() != 1) {
            throw new IllegalArgumentException("Not the pinned village ordinary chest table");
        }
        Object pool = list.getFirst();
        if (((Optional<?>) POOL_MODIFIER.get(pool)).isPresent()
                || !(ENTRIES.get(pool) instanceof List<?> rows)
                || rows.size() != 12) {
            throw new IllegalArgumentException("Unexpected village ordinary chest modifier phase or entry count");
        }
        for (Object row : rows) {
            if (row.getClass() != LootItem.class || ((Optional<?>) ROW_CONDITION.get(row)).isPresent()) {
                throw new IllegalArgumentException("Village chest must contain only unconditional, single item entries");
            }
        }
    }

    private Consumer<Object> receiver(Object context, Consumer<Object> downstream) {
        return stack -> downstream.accept(this.inline(stack, (LootContext) context));
    }

    private Object inline(Object stack, LootContext context) {
        org.bukkit.inventory.ItemStack item = ItemStackUtils.asCraftMirror(stack);
        if (item.isEmpty() || !BukkitItemManager.instance().wrap(item).id().equals(ItemKeys.RECIPE_ITEM_NO_RECIPE)) {
            return stack;
        }
        RandomSource random = context.getRandom();
        Optional<VillageCookbookSelector.Book> draw = this.selector.select(random::nextInt);
        if (draw.isEmpty()) {
            return stack;
        }
        org.bukkit.inventory.ItemStack recorded = VillageCookbookItem.materialize(item, draw);
        if (recorded == item) {
            throw new IllegalStateException("Pinned village recipe could not be written: " + draw.get().recipe().id());
        }
        return ItemStackUtils.unwrap(recorded);
    }

    private static Class<?> link(ClassLoader server) throws ClassNotFoundException {
        String name = VillageCookbookLootBridge.class.getName();
        try {
            return Class.forName(name, false, server);
        } catch (ClassNotFoundException absent) {
            var bytes = BridgeBytecode.locator(VillageCookbookLoot.class.getClassLoader());
            return new ByteBuddy().redefine(TypePool.Default.of(bytes).describe(name).resolve(), bytes)
                    .make().load(server, ClassLoadingStrategy.Default.INJECTION).getLoaded();
        }
    }

    private ResettableClassFileTransformer weave() {
        Class<?> target = LootTable.class;
        AtomicBoolean applied = new AtomicBoolean();
        AtomicReference<Throwable> error = new AtomicReference<>();
        var signature = named("getRandomItemsRaw").and(takesArguments(LootContext.class, Consumer.class)).and(returns(void.class));
        ResettableClassFileTransformer handle = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable failure) {
                        if (name.equals(target.getName()) && loader == target.getClassLoader()) {
                            error.compareAndSet(null, failure);
                        }
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType bytes) {
                        if (type.getName().equals(target.getName()) && loader == target.getClassLoader()) {
                            applied.set(true);
                        }
                    }
                }).type(named(target.getName())).transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(Cookbook.class).on(signature)))
                .installOn(this.agent);
        if (!applied.get() || error.get() != null) {
            handle.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native village cookbook hook incomplete", error.get());
        }
        return handle;
    }

    public static final class Cookbook {
        @Advice.OnMethodEnter
        public static void enter(@Advice.This Object table, @Advice.Argument(0) Object context,
                                 @Advice.Argument(value = 1, readOnly = false) Consumer<Object> receiver) {
            receiver = VillageCookbookLootBridge.decorate(table, context, receiver);
        }
    }

    @Override
    public void close() {
        synchronized (LootTable.class.getClassLoader()) {
            if (this.closed) {
                return;
            }
            try {
                this.callback.set(null, null);
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot detach village cookbook loot", error);
            }
            this.closed = true;
            if (!this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Native village cookbook reset rejected");
            }
        }
    }
}
