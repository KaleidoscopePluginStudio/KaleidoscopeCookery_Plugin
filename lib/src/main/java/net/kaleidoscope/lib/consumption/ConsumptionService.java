package net.kaleidoscope.lib.consumption;

import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.logging.Level;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Unified consumption lifecycle service shared across all Kaleidoscope plugins.
 * Replaces all cross-plugin reflection hooks for ItemStack.finishUsingItem with typed registrations.
 */
public final class ConsumptionService {
    private static final ConsumptionService INSTANCE = new ConsumptionService();

    private record GateEntry(Plugin owner, int priority, BiPredicate<LivingEntity, ItemStack> gate) { }

    private record ReplacementEntry(Plugin owner, int priority, BiFunction<LivingEntity, ItemStack, ItemStack> replacement) { }

    private record ConsumerEntry(Plugin owner, int priority, BiConsumer<LivingEntity, ItemStack> consumer) { }

    private final CopyOnWriteArrayList<GateEntry> gates = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ReplacementEntry> replacements = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ConsumerEntry> beforeHandlers = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ConsumerEntry> consumeHandlers = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ConsumerEntry> afterHandlers = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ConsumerEntry> nestedHandlers = new CopyOnWriteArrayList<>();
    private final ThreadLocal<Set<UUID>> processing = ThreadLocal.withInitial(HashSet::new);
    private final ThreadLocal<Set<UUID>> containerManaged = ThreadLocal.withInitial(HashSet::new);
    private AutoCloseable nativeHook;

    private ConsumptionService() { }

    public static ConsumptionService instance() {
        return INSTANCE;
    }

    public void registerGate(Plugin owner, BiPredicate<LivingEntity, ItemStack> gate) {
        registerGate(owner, 100, gate);
    }

    public void registerGate(Plugin owner, int priority, BiPredicate<LivingEntity, ItemStack> gate) {
        Objects.requireNonNull(gate, "gate");
        this.gates.add(new GateEntry(owner, priority, gate));
        this.gates.sort(Comparator.comparingInt(GateEntry::priority));
        installIfNeeded();
    }

    public void registerReplacement(Plugin owner, BiFunction<LivingEntity, ItemStack, ItemStack> replacement) {
        registerReplacement(owner, 100, replacement);
    }

    public void registerReplacement(Plugin owner, int priority, BiFunction<LivingEntity, ItemStack, ItemStack> replacement) {
        Objects.requireNonNull(replacement, "replacement");
        this.replacements.add(new ReplacementEntry(owner, priority, replacement));
        this.replacements.sort(Comparator.comparingInt(ReplacementEntry::priority));
        installIfNeeded();
    }

    public void registerBefore(Plugin owner, BiConsumer<LivingEntity, ItemStack> before) {
        registerBefore(owner, 100, before);
    }

    public void registerBefore(Plugin owner, int priority, BiConsumer<LivingEntity, ItemStack> before) {
        Objects.requireNonNull(before, "before");
        this.beforeHandlers.add(new ConsumerEntry(owner, priority, before));
        this.beforeHandlers.sort(Comparator.comparingInt(ConsumerEntry::priority));
        installIfNeeded();
    }

    public void registerConsume(Plugin owner, BiConsumer<LivingEntity, ItemStack> consume) {
        registerConsume(owner, 100, consume);
    }

    public void registerConsume(Plugin owner, int priority, BiConsumer<LivingEntity, ItemStack> consume) {
        Objects.requireNonNull(consume, "consume");
        this.consumeHandlers.add(new ConsumerEntry(owner, priority, consume));
        this.consumeHandlers.sort(Comparator.comparingInt(ConsumerEntry::priority));
        installIfNeeded();
    }

    public void registerAfter(Plugin owner, BiConsumer<LivingEntity, ItemStack> after) {
        registerAfter(owner, 100, after);
    }

    public void registerAfter(Plugin owner, int priority, BiConsumer<LivingEntity, ItemStack> after) {
        Objects.requireNonNull(after, "after");
        this.afterHandlers.add(new ConsumerEntry(owner, priority, after));
        this.afterHandlers.sort(Comparator.comparingInt(ConsumerEntry::priority));
        installIfNeeded();
    }

    public void registerNestedFood(Plugin owner, BiConsumer<LivingEntity, ItemStack> nested) {
        registerNestedFood(owner, 100, nested);
    }

    public void registerNestedFood(Plugin owner, int priority, BiConsumer<LivingEntity, ItemStack> nested) {
        Objects.requireNonNull(nested, "nested");
        this.nestedHandlers.add(new ConsumerEntry(owner, priority, nested));
        this.nestedHandlers.sort(Comparator.comparingInt(ConsumerEntry::priority));
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        this.gates.removeIf(e -> e.owner() == owner);
        this.replacements.removeIf(e -> e.owner() == owner);
        this.beforeHandlers.removeIf(e -> e.owner() == owner);
        this.consumeHandlers.removeIf(e -> e.owner() == owner);
        this.afterHandlers.removeIf(e -> e.owner() == owner);
        this.nestedHandlers.removeIf(e -> e.owner() == owner);
        uninstallIfUnused();
    }

    /** Clears all handlers (for isolated unit tests). */
    public void resetForTest() {
        this.gates.clear();
        this.replacements.clear();
        this.beforeHandlers.clear();
        this.consumeHandlers.clear();
        this.afterHandlers.clear();
        this.nestedHandlers.clear();
    }

    public boolean hasActiveHooks() {
        return !this.gates.isEmpty()
                || !this.replacements.isEmpty()
                || !this.beforeHandlers.isEmpty()
                || !this.consumeHandlers.isEmpty()
                || !this.afterHandlers.isEmpty();
    }

    public AutoCloseable beginNested(LivingEntity actor) {
        UUID id = actor.getUniqueId();
        Set<UUID> active = this.processing.get();
        boolean added = active.add(id);
        return () -> {
            if (added) {
                active.remove(id);
            }
            if (active.isEmpty()) {
                this.processing.remove();
            }
        };
    }

    /** Marks an actor as undergoing container-managed consumption so external carrier listeners skip duplicate returns. */
    public AutoCloseable beginContainerManaged(LivingEntity actor) {
        UUID id = actor.getUniqueId();
        Set<UUID> active = this.containerManaged.get();
        boolean added = active.add(id);
        return () -> {
            if (added) {
                active.remove(id);
            }
            if (active.isEmpty()) {
                this.containerManaged.remove();
            }
        };
    }

    public boolean isContainerManaged(LivingEntity actor) {
        if (actor == null) {
            return false;
        }
        Set<UUID> active = this.containerManaged.get();
        boolean result = active.contains(actor.getUniqueId());
        if (active.isEmpty()) {
            this.containerManaged.remove();
        }
        return result;
    }

    public void dispatchNested(LivingEntity actor, ItemStack food) {
        for (ConsumerEntry entry : this.nestedHandlers) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            try {
                entry.consumer().accept(actor, food);
            } catch (RuntimeException error) {
                logError(entry.owner(), "Nested food handler failed", error);
            }
        }
    }

    /**
     * Evaluates enter-stage hooks: returns {@code Boolean.FALSE} to cancel, an {@link ItemStack} to
     * replace the finished item and short-circuit vanilla completion, or {@code null} to continue.
     */
    public Object handleEnter(LivingEntity actor, ItemStack food) {
        if (!(actor instanceof Player) && !runNonPlayerGate(actor, food)) {
            return Boolean.FALSE;
        }
        for (GateEntry entry : this.gates) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            try {
                if (!entry.gate().test(actor, food)) {
                    return Boolean.FALSE;
                }
            } catch (RuntimeException error) {
                logError(entry.owner(), "Consumption gate failed", error);
            }
        }
        for (ReplacementEntry entry : this.replacements) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            try {
                ItemStack replaced = entry.replacement().apply(actor, food);
                if (replaced != null) {
                    return replaced;
                }
            } catch (RuntimeException error) {
                logError(entry.owner(), "Consumption replacement failed", error);
            }
        }
        for (ConsumerEntry entry : this.beforeHandlers) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            try {
                entry.consumer().accept(actor, food);
            } catch (RuntimeException error) {
                logError(entry.owner(), "Consumption before-handler failed", error);
            }
        }
        return null;
    }

    /**
     * Evaluates exit-stage consume and after handlers on the actor's owning region.
     */
    public void handleExit(LivingEntity actor, ItemStack food) {
        if (actor == null || food == null) {
            return;
        }
        if (Bukkit.getServer() != null && !Bukkit.isOwnedByCurrentRegion(actor)) {
            Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
            if (owner != null && owner.isEnabled()) {
                SafeScheduler.runEntity(owner, actor, () -> handleExit(actor, food));
            }
            return;
        }
        Set<UUID> active = this.processing.get();
        if (!active.add(actor.getUniqueId())) {
            return;
        }
        try {
            ItemStack single = food.asOne();
            for (ConsumerEntry entry : this.consumeHandlers) {
                if (entry.owner() != null && !entry.owner().isEnabled()) {
                    continue;
                }
                try {
                    entry.consumer().accept(actor, single);
                } catch (RuntimeException error) {
                    logError(entry.owner(), "Food completion callback failed", error);
                }
            }
            for (ConsumerEntry entry : this.afterHandlers) {
                if (entry.owner() != null && !entry.owner().isEnabled()) {
                    continue;
                }
                if (Bukkit.getServer() != null && (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid())) {
                    continue;
                }
                try {
                    entry.consumer().accept(actor, single);
                } catch (RuntimeException error) {
                    logError(entry.owner(), "Food post-completion callback failed", error);
                }
            }
        } finally {
            active.remove(actor.getUniqueId());
            if (active.isEmpty()) {
                this.processing.remove();
            }
        }
    }

    private boolean runNonPlayerGate(LivingEntity actor, ItemStack food) {
        if (Bukkit.getServer() == null) {
            return true;
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            return false;
        }
        Set<UUID> active = this.processing.get();
        if (!active.add(actor.getUniqueId())) {
            return true;
        }
        try {
            return ConsumptionFunctions.run(actor, food);
        } catch (RuntimeException error) {
            Plugin ce = Bukkit.getPluginManager().getPlugin("CraftEngine");
            logError(ce, "CE non-player consume function failed", error);
            return true;
        } finally {
            active.remove(actor.getUniqueId());
            if (active.isEmpty()) {
                this.processing.remove();
            }
        }
    }

    /**
     * Raw NMS entry point invoked by NativeConsumptionHook without linking CraftItemStack in server advice.
     * Returns {@code Object[]{Boolean cancelled, Object nmsReplacementOrNull, ItemStack bukkitFoodSnapshot}}.
     */
    public Object[] handleEnterRaw(LivingEntity actor, Object nativeStack) {
        ItemStack foodCopy = ItemCompat.asBukkitCopy(nativeStack);
        Object outcome = handleEnter(actor, foodCopy);
        if (Boolean.FALSE.equals(outcome)) {
            return new Object[] {Boolean.TRUE, null, foodCopy};
        }
        if (outcome instanceof ItemStack replacement) {
            return new Object[] {Boolean.TRUE, ItemCompat.asNMSCopy(replacement), foodCopy};
        }
        return new Object[] {Boolean.FALSE, null, foodCopy};
    }

    public synchronized void installIfNeeded() {
        if (this.nativeHook != null || Bukkit.getServer() == null) {
            return;
        }
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.consumption.compat.NativeConsumptionHook");
            Method install = compat.getMethod("install", BiFunction.class, BiConsumer.class);
            BiFunction<LivingEntity, Object, Object[]> enterFn = this::handleEnterRaw;
            BiConsumer<LivingEntity, ItemStack> exitFn = this::handleExit;
            this.nativeHook = (AutoCloseable) install.invoke(null, enterFn, exitFn);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install NativeConsumptionHook", error);
        }
    }

    public synchronized void uninstallIfUnused() {
        if (this.nativeHook == null || hasActiveHooks()) {
            return;
        }
        AutoCloseable active = this.nativeHook;
        this.nativeHook = null;
        try {
            active.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot uninstall NativeConsumptionHook", error);
        }
    }

    public List<Plugin> registeredOwners() {
        Set<Plugin> owners = new HashSet<>();
        for (GateEntry e : this.gates) {
            if (e.owner() != null) {
                owners.add(e.owner());
            }
        }
        for (ReplacementEntry e : this.replacements) {
            if (e.owner() != null) {
                owners.add(e.owner());
            }
        }
        for (ConsumerEntry e : this.beforeHandlers) {
            if (e.owner() != null) {
                owners.add(e.owner());
            }
        }
        for (ConsumerEntry e : this.consumeHandlers) {
            if (e.owner() != null) {
                owners.add(e.owner());
            }
        }
        for (ConsumerEntry e : this.afterHandlers) {
            if (e.owner() != null) {
                owners.add(e.owner());
            }
        }
        return List.copyOf(owners);
    }

    private static void logError(Plugin owner, String message, Throwable error) {
        if (owner != null) {
            owner.getLogger().log(Level.SEVERE, message, error);
        }
    }
}
