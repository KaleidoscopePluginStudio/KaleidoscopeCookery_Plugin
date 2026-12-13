package net.kaleidoscope.cookery.ui.input;

import org.bukkit.plugin.Plugin;

// 兼容入口，委托 kaleidoscope-lib AnvilTextPrompt
@Deprecated(forRemoval = true)
public final class AnvilTextPrompt {
    private AnvilTextPrompt() { }

    public static void ensureRegistered(Plugin owner) {
        net.kaleidoscope.lib.ui.input.AnvilTextPrompt.ensureRegistered(owner);
    }

    public static void clearAll() {
        net.kaleidoscope.lib.ui.input.AnvilTextPrompt.clearAll();
    }
}
