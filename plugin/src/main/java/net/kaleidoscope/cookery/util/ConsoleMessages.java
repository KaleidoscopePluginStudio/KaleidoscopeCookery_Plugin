package net.kaleidoscope.cookery.util;

import java.util.List;
import net.kaleidoscope.lib.lang.LanguageBundle;
import net.kaleidoscope.lib.lang.LibLang;
import org.bukkit.plugin.java.JavaPlugin;

public final class ConsoleMessages {
    public static final String DEFAULT_LANGUAGE = LanguageBundle.DEFAULT_LOCALE;

    private static final List<String> SUPPORTED_LANGUAGES = List.of(
            "zh_cn", "zh_tw", "zh_hk", "lzh",
            "en_us", "es_es", "ja_jp", "ko_kr",
            "fr_fr", "ru_ru", "it_it", "de_de"
    );
    private static final String SUPPORTED_LANGUAGE_LIST = String.join(", ", SUPPORTED_LANGUAGES);
    private static final LanguageBundle BUNDLE = LanguageBundle.bundled(
            ConsoleMessages.class.getClassLoader(), "console_lang", SUPPORTED_LANGUAGES);

    private ConsoleMessages() {
    }

    public static void load(JavaPlugin plugin) {
        var config = plugin.getConfig();
        String configured = config.getString("console.language", DEFAULT_LANGUAGE);
        String normalized = LanguageBundle.normalize(configured);
        boolean supported = SUPPORTED_LANGUAGES.contains(normalized);
        LanguageBundle.setConsoleLanguage(supported ? normalized : DEFAULT_LANGUAGE);
        if (!supported) {
            plugin.getLogger().warning(t("console.language.unsupported", configured, DEFAULT_LANGUAGE, SUPPORTED_LANGUAGE_LIST));
        }
        LibLang.configure(config.getString("language"), plugin.getDataFolder().toPath(), plugin.getLogger());
    }

    public static String t(String key, Object... args) {
        return BUNDLE.console(key, args);
    }

    public static String language() {
        return LanguageBundle.consoleLocale();
    }
}
