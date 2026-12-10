package net.kaleidoscope.cookery.ui.input;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

// Paper 的 dialog API 是 1.21.6 才有的，隔离在 compat 源集中按需加载
final class DialogTextPrompt {
    private static volatile Method openTextMethod;

    private DialogTextPrompt() { }

    static void open(Player player, String title, String label, String initial,
                     Consumer<String> onConfirm, Runnable onCancel) {
        try {
            Method method = openTextMethod;
            if (method == null) {
                Class<?> compat = Class.forName("net.kaleidoscope.cookery.ui.input.compat.DialogPromptCompat");
                method = compat.getMethod("openText", Player.class, String.class, String.class, String.class,
                        Consumer.class, Runnable.class);
                openTextMethod = method;
            }
            method.invoke(null, player, title, label, initial, onConfirm, onCancel);
        } catch (ReflectiveOperationException | LinkageError fallback) {
            AnvilTextPrompt.open(player, title, initial, onConfirm, onCancel);
        }
    }
}
