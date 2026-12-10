package ict.minesunshineone.cookery.teacup;

/** Source cup/tea accounting. Empty trays retain the kitchen's four-cup capacity. */
public final class TeaTrayRules {
    private TeaTrayRules() { }
    public record Cups(int cups, int tea, int capacity) {
        public Cups {
            if (capacity != 4 && capacity != 6 || cups < 1 || cups > capacity || tea < 0 || tea > cups || tea == 0 && capacity != 4)
                throw new IllegalArgumentException("Invalid tea tray counts");
        }
        public Cups add(boolean filled) { return cups == capacity ? null : new Cups(cups + 1, tea + (filled ? 1 : 0), capacity); }
        public Cups pour() { return tea == cups ? null : new Cups(cups, tea + 1, capacity); }
    }
    public record Take(Cups remaining, int filledItems, int emptyItems) { }
    public static Take take(Cups state) {
        if (state.cups == 1) return new Take(null, state.tea > 0 ? 1 : 0, state.tea == 0 ? 1 : 0);
        if (state.tea <= 1) {
            int empties = state.cups - 1, overflow = Math.max(0, empties - 4);
            return new Take(new Cups(Math.min(4, empties), 0, 4), state.tea, (state.tea == 0 ? 1 : 0) + overflow);
        }
        return new Take(new Cups(state.cups - 1, state.tea - 1, state.capacity), 1, 0);
    }
    public static Cups fillEmpty(Cups empty, int capacity, boolean addCup) {
        if (empty.tea != 0) throw new IllegalArgumentException("Expected an empty tray");
        if (addCup && empty.cups >= capacity) return null;
        return new Cups(Math.min(empty.cups + (addCup ? 1 : 0), capacity), 1, capacity);
    }
}
