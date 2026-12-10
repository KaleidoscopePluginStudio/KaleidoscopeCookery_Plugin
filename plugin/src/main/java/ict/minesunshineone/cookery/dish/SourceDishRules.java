package ict.minesunshineone.cookery.dish;

public final class SourceDishRules {
    private static final double[] RATIOS = {1.2, .9, .6, .3, 1};
    private SourceDishRules() { }
    public static double ratio(int quality) {
        if (quality < 0 || quality >= RATIOS.length) throw new IllegalArgumentException("Invalid dish quality");
        return RATIOS[quality];
    }
    public static int scaled(int value, int quality) { return (int) Math.round(value * ratio(quality)); }
    public static float saturationGain(int nutrition, double modifier, int quality) {
        // FoodBiteBlock passes FoodProperties.saturation into FoodData.eat(int,float), which treats it as a modifier again.
        float raw = nutrition * (float) modifier * 2;
        return scaled(nutrition, quality) * (float) (raw * ratio(quality)) * 2;
    }
    public static int signal(int bites) { return Math.max(0, Math.min(15, (3 - bites) * 5)); }
}
