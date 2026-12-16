package net.kaleidoscope.lib.block;

import java.util.Objects;
import net.kaleidoscope.lib.hud.BlockHudSnapshot;
import net.kaleidoscope.lib.lang.LibLang;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.IntegerProperty;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

/** Logical crop IDs survive CE reloads; never retain a property or state from the previous generation. */
public final class CropRegistry {
    private static final ConcurrentHashMap<Key, Crop> CROPS = new ConcurrentHashMap<>();
    private CropRegistry() { }

    public record Crop(Plugin owner, ToIntFunction<ImmutableBlockState> age, int maximum,
                       boolean fieldCrop, boolean bonusLoot, UnaryOperator<ImmutableBlockState> sickleReset,
                       String hudTitle) {
        public Crop {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(age);
            Objects.requireNonNull(hudTitle);
            if (maximum < 1) throw new IllegalArgumentException("Crop maximum must be positive");
        }
        public boolean mature(ImmutableBlockState state) { return age.applyAsInt(state) == maximum; }
    }

    public static void register(Plugin owner, String id, ToIntFunction<ImmutableBlockState> age, int maximum) {
        register(owner, id, age, maximum, null);
    }

    /** Only simple single-block crops should supply a reset; custom harvesting stays with the owner. */
    public static void register(Plugin owner, String id, ToIntFunction<ImmutableBlockState> age, int maximum,
                                UnaryOperator<ImmutableBlockState> sickleReset) {
        register(id, new Crop(owner, age, maximum, true, true, sickleReset, blockTitle(id)));
    }

    private static String blockTitle(String id) {
        Key key = Key.of(id);
        return BlockHudSnapshot.tr("block." + key.namespace() + "." + key.value(), key.value().replace('_', ' '));
    }

    public static void registerAge(Plugin owner, String id, int maximum, boolean fieldCrop, boolean bonusLoot) {
        registerAge(owner, id, maximum, fieldCrop, bonusLoot, blockTitle(id));
    }

    /** Use an existing client translation when the plant only has an item name. */
    public static void registerAge(Plugin owner, String id, int maximum, boolean fieldCrop, boolean bonusLoot,
                                   String hudTitle) {
        register(id, new Crop(owner, state -> {
            var prop = state.<Integer>getProperty("age");
            return prop instanceof IntegerProperty integer ? state.get(integer) : -1;
        }, maximum, fieldCrop, bonusLoot, null, hudTitle));
    }

    private static void register(String id, Crop crop) {
        if (CROPS.putIfAbsent(Key.of(id), crop) != null) throw new IllegalStateException("Duplicate crop: " + id);
    }

    public static Crop find(ImmutableBlockState state) {
        if (state == null || state.isEmpty()) return null;
        Crop crop = CROPS.get(state.owner().value().id());
        return crop != null && crop.owner().isEnabled() ? crop : null;
    }

    public static boolean bonusLoot(String id) {
        Crop crop = CROPS.get(Key.of(id));
        return crop != null && crop.owner().isEnabled() && crop.bonusLoot();
    }

    /** Called only by the operator diagnostic, not by tick or interaction paths. */
    public static String status(Plugin owner) {
        return status(owner, null);
    }

    public static String status(Plugin owner, CommandSender sender) {
        int total = 0, active = 0;
        for (var row : CROPS.entrySet()) {
            if (row.getValue().owner() != owner) continue;
            total++;
            if (CraftEngineBlocks.byId(row.getKey()) != null) active++;
        }
        return total == 0 ? "" : LibLang.text(sender, "cmd.crop_status", active, total);
    }

    public static void unregisterAll(Plugin owner) {
        CROPS.entrySet().removeIf(entry -> entry.getValue().owner() == owner);
    }
}
