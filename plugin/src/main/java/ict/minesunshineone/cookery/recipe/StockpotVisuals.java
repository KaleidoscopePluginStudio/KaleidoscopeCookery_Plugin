package ict.minesunshineone.cookery.recipe;

import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import java.util.Objects;

/** Display item keys are captured with the batch, independently of later recipe reloads. */
public record StockpotVisuals(Key cooking, Key finished) {
    public static final Key DEFAULT_ID = Key.of("kaleidoscopecookery:stockpot/default");
    public static final Key SYRUP_DEFAULT_ID = Key.of("kaleidoscopecookery:stockpot/sugar_syrup");

    public StockpotVisuals {
        Objects.requireNonNull(cooking);
        Objects.requireNonNull(finished);
    }

    public CompoundTag save() {
        CompoundTag data = new CompoundTag();
        data.putString("cooking", cooking.asString());
        data.putString("finished", finished.asString());
        return data;
    }

    public static StockpotVisuals load(CompoundTag data) {
        String cooking = data.getString("cooking", "");
        String finished = data.getString("finished", "");
        if (cooking.isBlank() || finished.isBlank()) throw new IllegalArgumentException("Missing saved stockpot model");
        return new StockpotVisuals(Key.of(cooking), Key.of(finished));
    }
}
