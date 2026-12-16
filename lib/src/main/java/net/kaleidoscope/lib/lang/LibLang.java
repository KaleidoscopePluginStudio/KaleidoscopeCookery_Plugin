package net.kaleidoscope.lib.lang;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;
import net.momirealms.craftengine.core.entity.player.Player;
import org.bukkit.command.CommandSender;

/**
 * Shared language facade for {@code kaleidoscope-lib} messages, UI labels, and console logs.
 * Backed by bundled {@code zh_cn}, {@code en_us}, and {@code zh_tw} YAML files with optional disk overrides.
 */
public final class LibLang {
    private static final LanguageBundle BUNDLE = LanguageBundle.bundled(
            LibLang.class.getClassLoader(), "net/kaleidoscope/lib/lang");

    private LibLang() { }

    public static LanguageBundle bundle() {
        return BUNDLE;
    }

    public static void configure(String playerLanguage, Path dataFolder, Logger log) {
        LanguageBundle.setServerLanguage(playerLanguage);
        BUNDLE.exportDefaults(dataFolder.resolve("lang"), log);
    }

    public static String text(String key, Object... args) {
        return BUNDLE.console(key, args);
    }

    public static String textFor(String locale, String key, Object... args) {
        return BUNDLE.get(locale, key, args);
    }

    public static String text(CommandSender sender, String key, Object... args) {
        return BUNDLE.get(sender, key, args);
    }

    public static String text(Player viewer, String key, Object... args) {
        return BUNDLE.get(viewer, key, args);
    }

    public static List<String> lines(Player viewer, String key, Object... args) {
        return BUNDLE.lines(viewer, key, args);
    }

    public static String seconds(int ticks) {
        return seconds(LanguageBundle.consoleLocale(), ticks);
    }

    public static String seconds(String locale, int ticks) {
        String value = ticks % 20 == 0 ? Integer.toString(ticks / 20) : Double.toString(ticks / 20.0);
        return BUNDLE.get(locale, "time.seconds", value);
    }
}
