package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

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
    private final NativeHookInstaller.InstalledHook hook;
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
                this.callback = NativeHookInstaller.injectClass(serverLoader, VillageCookbookLootBridge.class).getField("binding");
                if (this.callback.get(null) != null) {
                    throw new IllegalStateException("Village cookbook loot is already bound");
                }
                this.hook = this.weave();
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

    private NativeHookInstaller.InstalledHook weave() {
        var signature = named("getRandomItemsRaw").and(takesArguments(LootContext.class, Consumer.class)).and(returns(void.class));
        return NativeHookInstaller.retransform(
                this.agent,
                "Native village cookbook",
                Set.of(LootTable.class.getName()),
                (builder, type, loader, module, domain) -> builder.visit(Advice.to(Cookbook.class).on(signature)));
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
            this.hook.close();
        }
    }
}
