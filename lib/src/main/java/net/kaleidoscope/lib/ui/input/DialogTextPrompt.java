package net.kaleidoscope.lib.ui.input;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

/**
 * Reflective dispatch to compat Paper 1.21.6+ Dialog API with automatic Anvil fallback.
 */
final class DialogTextPrompt {
    private static volatile Method openTextMethod;

    private DialogTextPrompt() { }

    static void open(Player player, String title, String label, String initial,
                     Consumer<String> onConfirm, Runnable onCancel) {
        open(player, title, label, initial, 128, onConfirm, onCancel);
    }

    static void open(Player player, String title, String label, String initial, int maxLength,
                     Consumer<String> onConfirm, Runnable onCancel) {
        try {
            Method method = openTextMethod;
            if (method == null) {
                Class<?> compat = Class.forName("net.kaleidoscope.lib.ui.input.compat.DialogPromptCompat");
                method = compat.getMethod("openText", Player.class, String.class, String.class, String.class,
                        int.class, Consumer.class, Runnable.class);
                openTextMethod = method;
            }
            method.invoke(null, player, title, label, initial == null ? "" : initial, maxLength, onConfirm, onCancel);
        } catch (ReflectiveOperationException | LinkageError fallback) {
            AnvilTextPrompt.open(player, title, initial, onConfirm, onCancel);
        }
    }
}
