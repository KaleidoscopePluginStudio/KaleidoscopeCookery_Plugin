package net.kaleidoscope.lib.ui.input;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.entity.Player;

/**
 * Multi-choice Paper 1.21.6+ Dialog prompt with automatic fallback to custom input on MC 1.21.1-1.21.5.
 */
public final class DialogChoicePrompt {
    private static volatile Method openChoiceMethod;

    private DialogChoicePrompt() { }

    public record Choice(String label, String translationKey, String value) {
        public Choice(String label, String value) {
            this(label, null, value);
        }

        public static Choice translated(String key, String value) {
            return new Choice(key, key, value);
        }
    }

    public static void open(Player player, String title, String description, List<Choice> choices,
                            Consumer<String> onPick, Runnable onCustom, Runnable onCancel) {
        if (!VersionHelper.isOrAbove1_21_6) {
            onCustom.run();
            return;
        }
        try {
            Method method = openChoiceMethod;
            if (method == null) {
                Class<?> compat = Class.forName("net.kaleidoscope.lib.ui.input.compat.DialogPromptCompat");
                method = compat.getMethod("openChoice", Player.class, String.class, String.class, List.class,
                        Consumer.class, Runnable.class, Runnable.class);
                openChoiceMethod = method;
            }
            method.invoke(null, player, title, description, choices, onPick, onCustom, onCancel);
        } catch (ReflectiveOperationException | LinkageError fallback) {
            onCustom.run();
        }
    }
}
