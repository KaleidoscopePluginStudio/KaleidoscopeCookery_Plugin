package net.kaleidoscope.lib.combat;

import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * Unified priority-ordered hook chain for LivingEntity.getDamageAfterArmorAbsorb and
 * LivingEntity.getDamageAfterMagicAbsorb across all Kaleidoscope plugins.
 */
public final class DamageArmorHooks {
    public enum Stage {
        ARMOR,
        MAGIC
    }

    @FunctionalInterface
    public interface DamageModifier {
        /**
         * Return a non-null replacement damage value to override vanilla reduction (short-circuiting
         * lower-priority modifiers), or {@code null} to fall through.
         */
        Float modify(Object nativeLivingEntity, Object nativeDamageSource, float damage);
    }

    private record Entry(Plugin owner, Stage stage, int priority, DamageModifier modifier) { }

    private static final DamageArmorHooks INSTANCE = new DamageArmorHooks();

    private final CopyOnWriteArrayList<Entry> armorEntries = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Entry> magicEntries = new CopyOnWriteArrayList<>();
    private AutoCloseable nativeHook;

    private DamageArmorHooks() { }

    public static DamageArmorHooks instance() {
        return INSTANCE;
    }

    public void register(Plugin owner, Stage stage, int priority, DamageModifier modifier) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(modifier, "modifier");
        CopyOnWriteArrayList<Entry> list = stage == Stage.ARMOR ? this.armorEntries : this.magicEntries;
        list.add(new Entry(owner, stage, priority, modifier));
        list.sort(Comparator.comparingInt(Entry::priority));
        installIfNeeded();
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        this.armorEntries.removeIf(e -> e.owner() == owner);
        this.magicEntries.removeIf(e -> e.owner() == owner);
        uninstallIfUnused();
    }

    /** Clears all entries (for isolated unit tests). */
    public void resetForTest() {
        this.armorEntries.clear();
        this.magicEntries.clear();
    }

    public Float evaluate(Stage stage, Object nativeLivingEntity, Object nativeDamageSource, float damage) {
        CopyOnWriteArrayList<Entry> list = stage == Stage.ARMOR ? this.armorEntries : this.magicEntries;
        for (Entry entry : list) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            Float replacement = entry.modifier().modify(nativeLivingEntity, nativeDamageSource, damage);
            if (replacement != null) {
                return replacement;
            }
        }
        return null;
    }

    private Float dispatchArmor(Object[] args) {
        return evaluate(Stage.ARMOR, args[0], args[1], (Float) args[2]);
    }

    private Float dispatchMagic(Object[] args) {
        return evaluate(Stage.MAGIC, args[0], args[1], (Float) args[2]);
    }

    private synchronized void installIfNeeded() {
        if (this.nativeHook != null || Bukkit.getServer() == null) {
            return;
        }
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.combat.compat.DamageArmorNativeHook");
            Method install = compat.getMethod("install", Function.class, Function.class);
            Function<Object[], Float> armorFn = this::dispatchArmor;
            Function<Object[], Float> magicFn = this::dispatchMagic;
            this.nativeHook = (AutoCloseable) install.invoke(null, armorFn, magicFn);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install DamageArmorNativeHook", error);
        }
    }

    private synchronized void uninstallIfUnused() {
        if (this.nativeHook == null || !this.armorEntries.isEmpty() || !this.magicEntries.isEmpty()) {
            return;
        }
        AutoCloseable active = this.nativeHook;
        this.nativeHook = null;
        try {
            active.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot uninstall DamageArmorNativeHook", error);
        }
    }
}
