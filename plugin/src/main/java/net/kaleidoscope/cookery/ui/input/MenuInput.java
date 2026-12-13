package net.kaleidoscope.cookery.ui.input;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.bukkit.entity.Player;

// 菜单里一切文本与数字输入的统一入口（委托 kaleidoscope-lib MenuInput）
@Deprecated(forRemoval = true)
public final class MenuInput {
    private MenuInput() { }

    public static void requestText(Player player, String title, String label, String initial,
                                   Consumer<String> onConfirm, Runnable onCancel) {
        net.kaleidoscope.lib.ui.input.MenuInput.requestText(player, title, label, initial, onConfirm, onCancel);
    }

    public static void requestInt(Player player, String title, String label, int initial,
                                  int min, int max, IntConsumer onConfirm, Runnable onCancel) {
        net.kaleidoscope.lib.ui.input.MenuInput.requestInt(player, title, label, initial, min, max, onConfirm, onCancel);
    }
}
