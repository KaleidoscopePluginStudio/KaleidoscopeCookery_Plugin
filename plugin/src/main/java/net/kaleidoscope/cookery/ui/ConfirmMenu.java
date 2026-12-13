package net.kaleidoscope.cookery.ui;

import java.util.List;
import net.kaleidoscope.cookery.api.ui.MenuButton;

// 删除这类不可逆操作的二次确认（委托 kaleidoscope-lib ConfirmMenu，并沿用 RecipeMenuStyle 图标配置）
@Deprecated(forRemoval = true)
public final class ConfirmMenu {
    private ConfirmMenu() { }

    public static void open(org.bukkit.entity.Player bukkitPlayer, String title, List<String> detail,
                            Runnable onConfirm, Runnable onCancel) {
        net.kaleidoscope.lib.ui.ConfirmMenu.open(
                bukkitPlayer,
                title,
                detail,
                MenuIcons.iconKey(MenuButton.FILLER),
                MenuIcons.iconKey(MenuButton.DELETE),
                MenuIcons.iconKey(MenuButton.BACK),
                onConfirm,
                onCancel
        );
    }
}
