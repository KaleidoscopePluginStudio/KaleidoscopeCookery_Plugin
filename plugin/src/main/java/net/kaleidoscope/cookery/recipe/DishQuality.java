package net.kaleidoscope.cookery.recipe;

/** New batches scale yield; ratio() remains available for pre-1.8 food metadata. */
public enum DishQuality {
    SUPERB(0.95, 1.2, "gold"),
    EXCELLENT(0.82, 0.9, "green"),
    STANDARD(0.55, 0.6, "white"),
    POOR(0.0, 0.3, "dark_gray");

    // 达到该档所需的最低得分
    private final double minScore;
    // 食物属性倍率
    private final double ratio;
    private final String color;

    DishQuality(double minScore, double ratio, String color) {
        this.minScore = minScore;
        this.ratio = ratio;
        this.color = color;
    }

    public int outputMultiplier() {
        return switch (this) { case SUPERB -> 3; case EXCELLENT -> 2; default -> 1; };
    }

    public int portions(int base, int limit) {
        if (base <= 0 || limit <= 0) throw new IllegalArgumentException("Invalid batch size");
        return (int) Math.min((long) base * outputMultiplier(), limit);
    }

    public double ratio() {
        return ratio;
    }

    public net.momirealms.craftengine.libraries.adventure.text.Component tip(int portions) {
        return net.momirealms.craftengine.libraries.adventure.text.Component.translatable(
                "tip.kaleidoscopecookery.kitchen.flex_result",
                net.momirealms.craftengine.libraries.adventure.text.Component.translatable(translationKey()),
                net.momirealms.craftengine.libraries.adventure.text.Component.text(portions));
    }

    public String color() {
        return color;
    }

    public String translationKey() {
        return "lore.kaleidoscopecookery.quality." + name().toLowerCase(java.util.Locale.ROOT);
    }

    public static DishQuality fromDeviation(int deviation) {
        int index = Math.min(values().length - 1, Math.max(0, deviation));
        return values()[index];
    }

    // 档位按 minScore 降序声明 第一个够得着的就是结果
    public static DishQuality of(double score) {
        for (DishQuality quality : values()) {
            if (score >= quality.minScore) {
                return quality;
            }
        }
        return POOR;
    }
}
