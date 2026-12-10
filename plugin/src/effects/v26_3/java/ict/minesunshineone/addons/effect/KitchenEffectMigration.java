package ict.minesunshineone.addons.effect;

import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Split the former ChineseFood clock before either new owner restores it. */
public final class KitchenEffectMigration {
    public static final Set<String> IDS = Set.of("kaleidoscopecookery:tundra_strider", "kaleidoscopecookery:hinder",
            "kaleidoscopecookery:warmth", "kaleidoscopecookery:vigor", "kaleidoscopecookery:preservation",
            "kaleidoscopecookery:projectile_dodge", "kaleidoscopecookery:mustard", "kaleidoscopecookery:sulfur",
            "kaleidoscopecookery:flatulence", "kaleidoscopecookery:satiated_shield");
    public static final NamespacedKey LEGACY = new NamespacedKey("kaleidoscope_chinesefood", "active_effects");
    private static final NamespacedKey TARGET = new NamespacedKey("kaleidoscopecookery", "active_effects");
    private static final NamespacedKey LEGACY_ELAPSED = new NamespacedKey(LEGACY.getNamespace(), "active_effects_elapsed");
    private static final NamespacedKey TARGET_ELAPSED = new NamespacedKey(TARGET.getNamespace(), "active_effects_elapsed");
    private KitchenEffectMigration() { }
    public record Split(String legacy, String kitchen, boolean changed) { }
    public static Split split(String legacy, int legacyElapsed, String kitchen, int kitchenElapsed) {
        EffectClock from = decode(legacy, legacyElapsed);
        if (from.active().keySet().stream().noneMatch(IDS::contains)) return new Split(legacy, kitchen, false);
        EffectClock moved = decode(legacy, legacyElapsed), to = decode(kitchen, kitchenElapsed);
        for (String id : Set.copyOf(moved.active().keySet())) if (!IDS.contains(id)) moved.remove(id);
        to.merge(moved);
        IDS.forEach(from::remove);
        return new Split(from.isEmpty() ? "" : "v2|" + from.encode(), "v2|" + to.encode(), true);
    }
    private static EffectClock decode(String text, int elapsed) {
        if (text == null || text.length() > 32768 || elapsed < 0 || elapsed != 0 && !text.startsWith("v2|"))
            throw new IllegalArgumentException("Invalid effect migration checkpoint; original data retained");
        return EffectClock.decode(text, elapsed);
    }
    public static void migrate(LivingEntity actor) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) throw new IllegalStateException("Effect migration requires the entity region");
        var data = actor.getPersistentDataContainer();
        if (!data.has(LEGACY)) return;
        Split result = split(read(data, LEGACY), elapsed(data, LEGACY_ELAPSED), read(data, TARGET), elapsed(data, TARGET_ELAPSED));
        if (!result.changed) return;
        // All parsing/merging completes first; destination is written before legacy data is removed.
        data.set(TARGET, PersistentDataType.STRING, result.kitchen); data.remove(TARGET_ELAPSED);
        if (result.legacy.isEmpty()) data.remove(LEGACY); else data.set(LEGACY, PersistentDataType.STRING, result.legacy);
        data.remove(LEGACY_ELAPSED);
    }
    private static String read(PersistentDataContainer data, NamespacedKey key) {
        String value = data.get(key, PersistentDataType.STRING);
        if (value == null && data.has(key)) throw new IllegalArgumentException("Invalid saved effect type; original data retained");
        return value == null ? "" : value;
    }
    private static int elapsed(PersistentDataContainer data, NamespacedKey key) {
        Integer value = data.get(key, PersistentDataType.INTEGER);
        if (value == null && data.has(key)) throw new IllegalArgumentException("Invalid effect tick offset type; original data retained");
        return value == null ? 0 : value;
    }
}
