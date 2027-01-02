package net.kaleidoscope.lib.ui.input;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.entity.Player;

/**
 * Cross-version text and integer prompt entrypoint.
 * Uses Paper Dialog API on MC 1.21.6+ and falls back to an anvil rename GUI on MC 1.21.1-1.21.5.
 */
public final class MenuInput {
    private MenuInput() { }

    public static void requestText(Player player, String title, String label, String initial,
                                   Consumer<String> onConfirm, Runnable onCancel) {
        if (VersionHelper.isOrAbove1_21_6) {
            DialogTextPrompt.open(player, title, label, initial, onConfirm, onCancel);
            return;
        }
        AnvilTextPrompt.open(player, title, initial, onConfirm, onCancel);
    }

    public static void requestText(Player player, String title, String label, String initial, int maxLength,
                                   Consumer<String> onConfirm, Runnable onCancel) {
        if (VersionHelper.isOrAbove1_21_6) {
            DialogTextPrompt.open(player, title, label, initial, maxLength, onConfirm, onCancel);
            return;
        }
        AnvilTextPrompt.open(player, title, initial, onConfirm, onCancel);
    }

    public static void requestInt(Player player, String title, String label, int initial,
                                  int min, int max, IntConsumer onConfirm, Runnable onCancel) {
        requestText(player, title, label, String.valueOf(initial), raw -> {
            int value;
            try {
                value = Integer.parseInt(raw.trim());
            } catch (NumberFormatException invalid) {
                onCancel.run();
                return;
            }
            if (value < min || value > max) {
                onCancel.run();
                return;
            }
            onConfirm.accept(value);
        }, onCancel);
    }
}
