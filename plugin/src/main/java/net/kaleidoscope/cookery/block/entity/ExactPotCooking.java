package net.kaleidoscope.cookery.block.entity;

import net.momirealms.craftengine.libraries.nbt.CompoundTag;

/** A frozen exact batch clock; rendering and recipe reloads never advance it. */
public final class ExactPotCooking {
    public static final int PREPARATION_TICKS = 60 * 20;
    public static final int TAKEOUT_TICKS = 40 * 20;
    public static final int BURNT_TICKS = 20 * 20;
    private int remainingTicks;
    private final int requiredStirs;

    public ExactPotCooking(int remainingTicks, int requiredStirs) {
        if (remainingTicks < 0 || requiredStirs < 0) throw new IllegalArgumentException("Invalid exact pot clock");
        this.remainingTicks = remainingTicks;
        this.requiredStirs = requiredStirs;
    }

    public boolean tick(boolean heated) {
        if (!heated) return false;
        if (remainingTicks > 0) remainingTicks--;
        return remainingTicks == 0;
    }

    public boolean enoughStirs(int stirs) { return stirs >= requiredStirs; }
    public int remainingTicks() { return remainingTicks; }
    public int requiredStirs() { return requiredStirs; }

    public CompoundTag save() {
        CompoundTag data = new CompoundTag();
        data.putInt("version", 1);
        data.putInt("remaining_ticks", remainingTicks);
        data.putInt("required_stirs", requiredStirs);
        return data;
    }

    public static ExactPotCooking load(CompoundTag data) {
        if (data == null || data.getInt("version", -1) != 1) throw new IllegalArgumentException("Invalid exact pot clock version");
        return new ExactPotCooking(data.getInt("remaining_ticks", -1), data.getInt("required_stirs", -1));
    }
}
