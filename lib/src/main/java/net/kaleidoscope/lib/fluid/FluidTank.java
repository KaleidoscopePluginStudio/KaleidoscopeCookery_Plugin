package net.kaleidoscope.lib.fluid;

import net.kaleidoscope.lib.recipe.FluidContainers;

/** Single-fluid storage. No Bukkit, world or registry access; missing providers never erase saved contents. */
public final class FluidTank implements FluidPort {
    private final int capacity;
    private String fluid = "";
    private int amount;
    private long revision;

    public FluidTank(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("Non-positive tank capacity");
        this.capacity = capacity;
    }

    public static boolean validId(String id) {
        if (id == null || id.length() < 3 || id.length() > 256) return false;
        boolean path = false;
        for (int i = 0; i < id.length(); i++) {
            char ch = id.charAt(i);
            if (ch == ':' && !path && i > 0 && i + 1 < id.length()) { path = true; continue; }
            if (ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9' || ch == '_' || ch == '-' || ch == '.' || path && ch == '/') continue;
            return false;
        }
        return path;
    }
    @Override public String fluid() { return fluid; }
    @Override public int amount() { return amount; }
    @Override public int capacity() { return capacity; }
    public void restore(String id, int volume) {
        if (volume < 0 || volume > capacity || !(volume == 0 ? "".equals(id) : validId(id))) {
            throw new IllegalArgumentException("Invalid stored fluid or amount");
        }
        fluid = id;
        amount = volume;
        revision++;
    }

    @Override public boolean insertExact(String id, int volume, boolean simulate) {
        if (volume <= 0 || volume > capacity - amount || !(amount == 0 ? validId(id) : fluid.equals(id))) return false;
        if (!simulate) { fluid = id; amount += volume; revision++; }
        return true;
    }
    @Override public boolean extractExact(String id, int volume, boolean simulate) {
        if (volume <= 0 || volume > amount || !fluid.equals(id)) return false;
        if (!simulate) { amount -= volume; if (amount == 0) fluid = ""; revision++; }
        return true;
    }

    /** A one-shot exchange for exactly one container, invalidated by any tank or registry change. */
    public final class Exchange {
        private final long expected = revision;
        private final FluidContainers<FluidContainers.Mapping> index;
        private final FluidContainers.Mapping mapping;
        private final boolean pouring;
        private Exchange(FluidContainers<FluidContainers.Mapping> index, FluidContainers.Mapping mapping, boolean pouring) {
            this.index = index;
            this.mapping = mapping;
            this.pouring = pouring;
        }
        public String result() { return pouring ? mapping.empty() : mapping.filled(); }
        public boolean pouring() { return pouring; }
        public boolean valid(FluidContainers<FluidContainers.Mapping> current) { return index == current && expected == revision; }
        public boolean commit(FluidContainers<FluidContainers.Mapping> current) {
            return valid(current) && (pouring ? insertExact(mapping.fluid(), mapping.amount(), false)
                    : extractExact(mapping.fluid(), mapping.amount(), false));
        }
    }

    public Exchange plan(String held, FluidContainers<FluidContainers.Mapping> index) {
        var full = index.filled(held);
        if (full != null) return insertExact(full.fluid(), full.amount(), true) ? new Exchange(index, full, true) : null;
        var empty = index.empty(held, fluid, amount);
        return empty == null ? null : new Exchange(index, empty, false);
    }
}
