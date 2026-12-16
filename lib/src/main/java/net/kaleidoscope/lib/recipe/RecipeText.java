package net.kaleidoscope.lib.recipe;

import net.kaleidoscope.lib.lang.LibLang;

/** Deferred references in the guide's string-only metadata. Split once so patterns stay literal. */
final class RecipeText {
    private static final String PREFIX = "@lang:";
    private static final String RECIPE_PREFIX = PREFIX + "recipe.";

    private RecipeText() { }

    static String ref(String key) {
        return PREFIX + key;
    }

    static String ref(String key, Object value) {
        return ref(key) + "|" + value;
    }

    static String render(String locale, String line) {
        if (!line.startsWith(RECIPE_PREFIX)) return line;
        int separator = line.indexOf('|');
        if (separator < 0) return LibLang.textFor(locale, line.substring(PREFIX.length()));
        String key = line.substring(PREFIX.length(), separator);
        String value = line.substring(separator + 1);
        return switch (key) {
            case "recipe.cooking.duration", "recipe.processing_time" -> {
                try {
                    int ticks = Integer.parseInt(value);
                    yield LibLang.textFor(locale, key, LibLang.seconds(locale, ticks), ticks);
                } catch (NumberFormatException invalid) {
                    yield line;
                }
            }
            case "recipe.cooking.station" -> {
                String label = value.startsWith(RECIPE_PREFIX) && !value.contains("|")
                        ? LibLang.textFor(locale, value.substring(PREFIX.length())) : value;
                yield LibLang.textFor(locale, key, label);
            }
            default -> LibLang.textFor(locale, key, value);
        };
    }
}
